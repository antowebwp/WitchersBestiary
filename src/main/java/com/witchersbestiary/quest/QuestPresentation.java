package com.witchersbestiary.quest;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.network.packet.s2c.play.BlockUpdateS2CPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.math.BlockPos;

/** Optional visual and input metadata, independent of the saved quest definition. */
final class QuestPresentation {
    private static final String FOLDER = "witcher_quest_ux";

    record Action(QuestText name, String verb, boolean sneak, boolean outline) {}
    private record Prop(QuestScene.Site site, String model) {}
    private record Lock(QuestScene.Site site, String flag, String interaction, QuestText message) {}
    private record Ambient(BlockPos offset, String block, String model, QuestText text) {}
    private record Entry(Map<String, Action> actions, Map<String, QuestText> goals, List<Prop> props, Lock lock, List<Ambient> ambient) {}
    private record Placed(QuestScene.Site site, BlockRotation rotation) {}

    private final Map<String, Entry> entries = new LinkedHashMap<>();
    private final QuestSites sites;
    private final QuestAdventureLocations locations;
    private final QuestEngine engine;
    private final QuestLedger ledger;

    QuestPresentation(MinecraftServer server, Map<String, QuestDefinition> quests, QuestSites sites,
                      QuestAdventureLocations locations, QuestEngine engine, QuestLedger ledger) {
        this.sites = sites;
        this.locations = locations;
        this.engine = engine;
        this.ledger = ledger;
        server.getResourceManager().findResources(FOLDER, id -> id.getPath().endsWith(".json")).entrySet().stream()
                .sorted(Map.Entry.comparingByKey()).limit(16).forEach(resource -> {
                    try (var input = resource.getValue().getInputStream()) {
                        var data = QuestJson.document(QuestCatalog.readSource(input));
                        var definition = quests.get(QuestJson.id(data, "quest"));
                        if (definition == null) return;
                        if (entries.putIfAbsent(definition.id(), read(data, definition)) != null)
                            throw QuestJson.invalid("Duplicate presentation for " + definition.id());
                    } catch (IOException | RuntimeException error) {
                        QuestServer.LOG.warn("Invalid quest presentation {}: {}", resource.getKey(), error.getMessage());
                    }
                });
    }

    private static Entry read(JsonObject data, QuestDefinition definition) {
        QuestJson.fields(data, "quest", "actions", "goals", "props", "lock", "ambient");
        var interactions = new LinkedHashMap<String, QuestScene.Site>();
        definition.nodes().values().forEach(node -> node.objectives().forEach(objective -> {
            var entry = objective.interaction();
            if (entry != null) interactions.putIfAbsent(entry.id(), entry.site());
        }));
        var actions = new LinkedHashMap<String, Action>();
        var rows = data.getAsJsonObject("actions");
        if (rows != null) rows.entrySet().forEach(row -> {
            requiredSite(interactions, row.getKey());
            var action = QuestJson.object(row.getValue());
            QuestJson.fields(action, "name", "verb", "sneak", "outline");
            var verb = QuestJson.string(action, "verb", 16);
            if (!List.of("inspect", "read", "interact", "untie", "open", "farewell").contains(verb))
                throw QuestJson.invalid("Unknown interaction verb " + verb);
            actions.put(row.getKey(), new Action(readText(action.getAsJsonObject("name")), verb,
                    action.has("sneak") && action.get("sneak").getAsBoolean(),
                    action.has("outline") && action.get("outline").getAsBoolean()));
        });
        var goals = new LinkedHashMap<String, QuestText>();
        var goalRows = data.getAsJsonObject("goals");
        if (goalRows != null) goalRows.entrySet().forEach(row -> goals.put(row.getKey(), readText(QuestJson.object(row.getValue()))));
        var props = new ArrayList<Prop>();
        var propRows = data.getAsJsonArray("props");
        if (propRows != null) {
            if (propRows.size() > 12) throw QuestJson.invalid("Too many quest props");
            for (var element : propRows) {
                var row = QuestJson.object(element);
                QuestJson.fields(row, "interaction", "model");
                props.add(new Prop(requiredSite(interactions, QuestJson.id(row, "interaction")),
                        QuestJson.string(row, "model", 32)));
            }
        }
        var lockRow = data.getAsJsonObject("lock");
        Lock lock = null;
        if (lockRow != null) {
            QuestJson.fields(lockRow, "interaction", "flag", "message");
            String interaction = QuestJson.id(lockRow, "interaction");
            lock = new Lock(requiredSite(interactions, interaction), QuestJson.string(lockRow, "flag", 64),
                    interaction, readText(lockRow.getAsJsonObject("message")));
        }
        var ambient = QuestJson.list(data, "ambient", 0, 4, row -> {
            QuestJson.fields(row, "x", "y", "z", "block", "model", "text");
            return new Ambient(new BlockPos(QuestJson.number(row, "x", -64, 64),
                    QuestJson.number(row, "y", -32, 32), QuestJson.number(row, "z", -64, 64)),
                    QuestJson.id(row, "block"), row.has("model") ? QuestJson.string(row, "model", 32) : null,
                    readText(row.getAsJsonObject("text")));
        });
        return new Entry(Map.copyOf(actions), Map.copyOf(goals), List.copyOf(props), lock, ambient);
    }

    private static QuestScene.Site requiredSite(Map<String, QuestScene.Site> sites, String id) {
        var site = sites.get(id);
        if (site == null || site.location() == null) throw QuestJson.invalid("Missing location for " + id);
        return site;
    }

    private static QuestText readText(JsonObject data) {
        QuestJson.fields(data, "key", "fallback");
        return new QuestText(QuestJson.string(data, "key", 128), QuestJson.string(data, "fallback", 210));
    }

    Action action(QuestScene.Site site, String id) {
        var entry = site.quest() == null ? null : entries.get(site.quest());
        return entry == null ? null : entry.actions().get(id);
    }

    QuestText goal(String quest, String node, int done, int total, QuestText fallback) {
        var entry = entries.get(quest);
        if (entry == null) return fallback;
        var goals = entry.goals();
        var ready = done == total ? goals.get(node + ".ready") : goals.get(node + "." + done);
        return ready != null ? ready : goals.getOrDefault(node, fallback);
    }

    private Placed place(QuestScene.Site reference) {
        var location = locations.installedLocation(reference);
        if (location != null) {
            var pos = location.points().get(reference.point());
            return pos == null ? null : new Placed(
                    new QuestScene.Site(location.dimension(), pos, reference.block(), null), location.rotation());
        }
        var anchor = sites.installedPointOrigin(reference.quest(), reference.location());
        return anchor == null ? null : new Placed(new QuestScene.Site(anchor.dimension(), anchor.pos().add(reference.pos()),
                reference.block(), null), BlockRotation.NONE);
    }

    private boolean matches(Lock lock, ServerWorld world, BlockPos pos) {
        var placed = place(lock.site());
        return placed != null && placed.site().dimension().equals(QuestAdventureLocations.dimension(world))
                && (placed.site().pos().equals(pos) || placed.site().pos().up().equals(pos))
                && world.isChunkLoaded(net.minecraft.util.math.ChunkPos.toLong(pos))
                && net.minecraft.registry.Registries.BLOCK.getId(world.getBlockState(placed.site().pos()).getBlock())
                        .toString().equals(placed.site().block())
                && placed.site().tallDoor(world);
    }

    boolean protectedDoor(ServerWorld world, BlockPos pos) {
        return entries.values().stream().anyMatch(entry -> entry.lock() != null && matches(entry.lock(), world, pos));
    }

    boolean allowDoor(ServerPlayerEntity player, BlockPos pos) {
        for (var item : entries.entrySet()) {
            var lock = item.getValue().lock();
            if (lock == null || !matches(lock, player.getServerWorld(), pos)) continue;
            if (hasDoorPermission(engine, ledger, player.getUuid(), item.getKey(), lock.flag())) continue;
            var door = place(lock.site()).site().pos();
            player.networkHandler.sendPacket(new BlockUpdateS2CPacket(player.getServerWorld(), door));
            player.networkHandler.sendPacket(new BlockUpdateS2CPacket(player.getServerWorld(), door.up()));
            player.sendMessage(lock.message().text(), true);
            return false;
        }
        return true;
    }

    static boolean hasDoorPermission(QuestEngine engine, QuestLedger ledger, java.util.UUID player,
                                     String quest, String flag) {
        var key = engine.key(player, quest);
        var run = engine.active(player).get(key);
        if (run != null) return "true".equals(run.flags.get(flag));
        var result = ledger.result(key);
        return result != null && !result.failed() && "true".equals(result.flags().get(flag));
    }

    boolean opensDoor(QuestScene.Site site, String interaction) {
        var entry = site.quest() == null ? null : entries.get(site.quest());
        return entry != null && entry.lock() != null && entry.lock().interaction().equals(interaction);
    }

    private QuestScene.Site ambientSite(String quest, Ambient prop) {
        var actor = sites.installedActor(quest);
        if (actor == null || actor.revision() < 1) return null;
        return new QuestScene.Site(actor.dimension(), actor.pos().add(prop.offset()), prop.block(), null);
    }

    boolean examineAmbient(ServerPlayerEntity player, BlockPos pos) {
        for (var entry : entries.entrySet()) for (var prop : entry.getValue().ambient()) {
            var site = ambientSite(entry.getKey(), prop);
            if (site == null || !pos.equals(site.pos()) || !site.aimed(player)) continue;
            player.sendMessage(prop.text().text(), false);
            return true;
        }
        return false;
    }

    void addProps(ServerPlayerEntity player, JsonObject snapshot) {
        var rows = new JsonArray();
        for (var entry : entries.values()) for (var prop : entry.props()) {
            if (rows.size() >= 20) break;
            var placed = place(prop.site());
            if (placed == null || !placed.site().nearby(player, 20)) continue;
            var row = new JsonObject();
            writePos(row, placed.site().pos());
            row.addProperty("model", prop.model());
            row.addProperty("rotation", placed.rotation().ordinal());
            rows.add(row);
        }
        for (var entry : entries.entrySet()) for (var prop : entry.getValue().ambient()) {
            if (prop.model() == null || rows.size() >= 20) continue;
            var site = ambientSite(entry.getKey(), prop);
            if (site == null || !site.nearby(player, 20)) continue;
            var row = new JsonObject();
            writePos(row, site.pos());
            row.addProperty("model", prop.model());
            row.addProperty("rotation", 0);
            rows.add(row);
        }
        if (!rows.isEmpty()) snapshot.add("questProps", rows);
    }

    static void writePos(JsonObject object, BlockPos pos) {
        object.addProperty("x", pos.getX());
        object.addProperty("y", pos.getY());
        object.addProperty("z", pos.getZ());
    }
}
