package com.witchersbestiary.quest;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.*;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.ActionResult;
import net.minecraft.util.math.BlockPos;

final class QuestInteractions {
    record Available(QuestLedger.Run run, QuestScene.Interaction entry, QuestScene.Site site, UUID receipt, QuestText label, boolean read,
                     QuestPresentation.Action action, boolean opensDoor) {
        QuestText name() { return action == null ? label : action.name(); }
    }
    private final QuestEngine engine;
    private final Map<UUID, String> tracking = new HashMap<>();
    private final Map<String, QuestDefinition> definitions;

    private final QuestPresentation presentation;

    QuestInteractions(QuestEngine engine, Map<String, QuestDefinition> definitions) {
        this(engine, definitions, null);
    }

    QuestInteractions(QuestEngine engine, Map<String, QuestDefinition> definitions, QuestPresentation presentation) {
        this.engine = engine;
        this.definitions = definitions;
        this.presentation = presentation;
    }

    private List<Available> available(ServerPlayerEntity player) {
        var candidates = new ArrayList<Available>();
        for (var entry : engine.active(player.getUuid()).entrySet().stream()
                .sorted(Comparator.comparing(e -> e.getKey().quest())).toList()) {
            var run = entry.getValue();
            var definition = definitions.get(entry.getKey().quest());
            if (!engine.running(entry.getKey(), run) || !QuestEngine.compatible(run, definition)) continue;
            var node = definition.nodes().get(run.node);
            for (int i = 0; i < node.objectives().size(); i++) {
                var objective = node.objectives().get(i);
                var interaction = objective.interaction();
                boolean read = QuestEngine.progress(run, node, i) >= objective.count();
                if (interaction != null && (!read || objective.remember() != null)
                        && QuestEngine.unlocked(run, node, interaction)) {
                    var site = interaction.site().resolve(player.getServer(), run);
                    if (site == null) continue;
                    UUID id = QuestScene.unique(run.instance, run.node, interaction.type(), interaction.id());
                    var action = presentation == null ? null : presentation.action(interaction.site(), interaction.id());
                    boolean opensDoor = presentation != null && presentation.opensDoor(interaction.site(), interaction.id());
                    candidates.add(new Available(run, interaction, site, id, objective.label(), read, action, opensDoor));
                }
            }
        }
        return candidates;
    }

    ActionResult use(ServerPlayerEntity player, BlockPos pos) {
        for (var target : available(player)) {
            var entry = target.entry();
            if (entry.type().equals("investigate_clue") || !target.site().acceptsHit(player.getServerWorld(), pos)
                    || !target.site().aimed(player)) continue;
            if (target.action() != null && target.action().sneak() && !player.isSneaking()) {
                player.sendMessage(QuestServer.message("context_sneak", target.name().text(),
                        QuestServer.message("action." + target.action().verb())), true);
                return ActionResult.FAIL;
            }
            if (entry.document() == null || QuestScene.openDocument(player, entry.document().forPlayer(player))) {
                if (target.read()) {
                    if (entry.repeatFeedback() != null) player.sendMessage(entry.repeatFeedback().text(), false);
                } else if (!apply(player, target) && target.opensDoor()) {
                    return ActionResult.FAIL;
                }
            }
            return target.opensDoor() ? ActionResult.PASS : ActionResult.SUCCESS;
        }
        return ActionResult.PASS;
    }

    boolean inspect(ServerPlayerEntity player, UUID clue) {
        for (var target : available(player)) {
            if (target.receipt().equals(clue) && target.entry().type().equals("investigate_clue")
                    && target.site().aimed(player)) {
                if (!target.read()) return apply(player, target);
                if (target.entry().repeatFeedback() != null) player.sendMessage(target.entry().repeatFeedback().text(), false);
                return true;
            }
        }
        return false;
    }

    static final String CONTRACT = "contract";

    boolean track(ServerPlayerEntity player, String id) {
        if (id == null) tracking.remove(player.getUuid());
        else {
            if (!id.equals(CONTRACT) && !engine.active(player.getUuid()).containsKey(engine.key(player.getUuid(), id)))
                return false;
            tracking.put(player.getUuid(), id);
        }
        sync(player);
        return true;
    }

    void disconnect(UUID player) { tracking.remove(player); }

    void addClue(ServerPlayerEntity player, JsonObject snapshot) {
        if (!player.isAlive() || player.isSpectator()) return;
        if (presentation != null) presentation.addProps(player, snapshot);
        String mode = tracking.get(player.getUuid());
        if (CONTRACT.equals(mode)) return;
        var active = engine.active(player.getUuid());
        var selected = mode == null ? active.keySet().stream().filter(key -> {
            var definition = definitions.get(key.quest());
            return QuestEngine.compatible(active.get(key), definition) && (!snapshot.has("contract") || definition.prologue() != null);
        }).min(Comparator.<QuestLedger.Key, Boolean>comparing(key -> definitions.get(key.quest()).prologue() == null)
                .thenComparing(QuestLedger.Key::quest)).orElse(null) : engine.key(player.getUuid(), mode);
        if (selected == null) return;
        var run = active.get(selected);
        if (run == null) return;
        var definition = definitions.get(selected.quest());
        if (!QuestEngine.compatible(run, definition)) return;
        var node = definition.nodes().get(run.node);
        var hud = new JsonObject();
        text(hud, "title", definition.title());
        boolean running = engine.running(selected, run);
        hud.addProperty("paused", !running);
        if (node.hint() != null) text(hud, "hint", node.hint());
        var objective = QuestObjective.of(node, run, QuestServer.context(player, run));
        var label = presentation == null ? objective.label()
                : presentation.goal(selected.quest(), run.node, objective.done(), objective.total(), objective.label());
        if (label != null) text(hud, "objective", label);
        hud.addProperty("done", objective.done());
        hud.addProperty("total", objective.total());
        hud.addProperty("showProgress", objective.countVisible());
        if (running && !node.items().isEmpty()) {
            var rows = new JsonArray();
            for (var row : QuestItems.plan(player, node.items()).lines(node.items()))
                rows.add(net.minecraft.text.TextCodecs.CODEC.encodeStart(com.mojang.serialization.JsonOps.INSTANCE, row).getOrThrow());
            hud.add("items", rows);
        }
        snapshot.add("questHud", hud);
        snapshot.remove("point");
        if (!running) return;
        if (node.navigation() != null) {
            var navigation = node.navigation();
            if (definition.village() != null)
                navigation = available(player).stream()
                        .filter(item -> item.run().instance.equals(run.instance) && !item.read())
                        .map(item -> new QuestLocationSpec.Navigation(item.entry().site(), true))
                        .findFirst().orElse(navigation);
            navigation(player, definition, navigation, hud, run);
        }
        var targets = new JsonArray();
        boolean sensing = snapshot.get("enabled").getAsBoolean();
        for (var target : available(player).stream()
                .filter(item -> item.run().instance.equals(run.instance) && item.site().nearby(player, 12))
                .sorted(Comparator.comparingDouble(item -> player.getEyePos().squaredDistanceTo(item.site().pos().toCenterPos())))
                .toList()) {
            boolean inspect = target.entry().type().equals("investigate_clue");
            if (inspect && !sensing || target.read() && !target.site().aimed(player)) continue;
            var marker = new JsonObject();
            QuestPresentation.writePos(marker, target.site().pos());
            marker.addProperty("id", target.receipt().toString());
            if (target.site().tallDoor(player.getServerWorld())) marker.addProperty("tallDoor", true);
            marker.addProperty("inspectable", inspect);
            marker.addProperty("outline", sensing && !target.read() && (target.entry().highlight()
                    || target.action() != null && target.action().outline()));
            var action = target.action();
            marker.addProperty("verb", action != null ? action.verb()
                    : inspect ? "inspect" : target.entry().document() == null ? "interact" : "read");
            if (action != null && action.sneak()) marker.addProperty("sneak", true);
            text(marker, "name", target.name());
            targets.add(marker);
            if (!snapshot.has("point") && marker.get("outline").getAsBoolean()) {
                var point = marker.deepCopy();
                point.addProperty("type", "CLAW_MARKS");
                point.addProperty("lair", false);
                snapshot.add("point", point);
            }
            if (targets.size() == 8) break;
        }
        if (!targets.isEmpty()) snapshot.add("questTargets", targets);
    }

    private static void navigation(ServerPlayerEntity player, QuestDefinition quest, QuestLocationSpec.Navigation target,
                                   JsonObject hud, QuestLedger.Run run) {
        var site = target.site().resolve(player.getServer(), run);
        if (site == null) return;
        var data = new JsonObject();
        text(data, "area", target.site().village() ? quest.village().points().get(target.site().point()).name()
                : quest.locations().get(target.site().location()).name());
        data.addProperty("dimension", site.dimension());
        if (site.dimension().equals(QuestAdventureLocations.dimension(player.getServerWorld()))) {
            var pos = player.getBlockPos();
            int dx = site.pos().getX() - pos.getX();
            int dz = site.pos().getZ() - pos.getZ();
            double distance = Math.hypot(dx, dz);
            data.addProperty("direction", direction(dx, dz));
            if (target.distance() && distance >= 24)
                data.addProperty("distance", Math.max(25, Math.round(distance / 25) * 25));
        }
        hud.add("navigation", data);
    }

    static String direction(int dx, int dz) {
        if (Math.hypot(dx, dz) < 24) return "near";
        var sectors = List.of("east", "southeast", "south", "southwest", "west", "northwest", "north", "northeast");
        return sectors.get(Math.floorMod(Math.round(Math.atan2(dz, dx) / (Math.PI / 4)), sectors.size()));
    }

    private static void text(JsonObject owner, String field, QuestText value) {
        var text = new JsonObject();
        text.addProperty("key", value.key());
        text.addProperty("fallback", value.fallback());
        owner.add(field, text);
    }

    static void sync(ServerPlayerEntity player) {
        com.witchersbestiary.contracts.tracking.Investigations.sync(player);
    }

    private boolean apply(ServerPlayerEntity player, Available target) {
        var entry = target.entry();
        boolean credited = engine.dispatch(player.getUuid(), new QuestTypes.Event(entry.type(), entry.id(),
                target.run().instance, null, null, target.receipt()));
        if (credited) {
            if (entry.effect() != null) player.sendMessage(entry.effect().text(), false);
            player.sendMessage(QuestServer.message("objective_recorded", target.name().text()), true);
            if (entry.feedback() != null && target.run().participants.isEmpty()) player.sendMessage(entry.feedback().text(), false);
            else if (entry.feedback() != null) QuestServer.notifyMembers(player.getServer(), target.run(), entry.feedback().text());
        }
        return credited;
    }
}
