package com.witchersbestiary.quest;

import com.witchersbestiary.WitchersBestiary;
import java.util.*;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.command.argument.IdentifierArgumentType;
import net.minecraft.command.argument.EntityArgumentType;
import net.minecraft.server.command.ServerCommandSource;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.registry.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Identifier;
import org.slf4j.Logger;

import static net.minecraft.server.command.CommandManager.argument;
import static net.minecraft.server.command.CommandManager.literal;

public final class QuestServer {
    static final Logger LOG = WitchersBestiary.LOGGER;
    private static final Map<MinecraftServer, java.util.LinkedHashSet<net.minecraft.util.math.ChunkPos>> STARTING_CHUNKS
            = new java.util.IdentityHashMap<>();
    private static final Map<MinecraftServer, QuestServer> SERVERS = new java.util.concurrent.ConcurrentHashMap<>();

    private final QuestCatalog catalog;
    private final MinecraftServer server;
    private final QuestLedger ledger;
    private final QuestEngine engine;
    final QuestParties parties;
    private final Set<UUID> disconnected = new HashSet<>();
    private final Set<QuestLedger.Key> readyNotices = new HashSet<>();
    private final QuestEncounters encounters;
    private final QuestCombat combat;
    private final QuestInteractions interactions;
    final QuestAdventureLocations adventureLocations;
    final QuestDialogue dialogue;
    private final QuestNpcCatalog npcs;
    private final QuestDirector director;
    private final QuestVillage villages;
    private final List<QuestDefinition> villageQuests;
    private final Map<QuestLedger.Key, String> recentActivation = new LinkedHashMap<>();
    final QuestSites sites;
    final QuestPresentation presentation;

    private QuestServer(MinecraftServer server) {
        this.server = server;
        var config = FabricLoader.getInstance().getConfigDir().resolve("witchersbestiary");
        var local = QuestCatalog.load(config.resolve("quests"));
        var packs = QuestPackCatalog.load(server, local.definitions().keySet());
        var definitions = new LinkedHashMap<>(local.definitions());
        definitions.putAll(packs.quests());
        catalog = new QuestCatalog(Map.copyOf(definitions), local.rejected());
        adventureLocations = new QuestAdventureLocations(server, catalog.definitions().values());
        villages = QuestVillage.get(server);
        villageQuests = catalog.definitions().values().stream().filter(quest -> quest.village() != null)
                .sorted(Comparator.comparing(QuestDefinition::id)).toList();
        ledger = QuestLedger.get(server);
        ledger.openJournal(server);
        parties = new QuestParties(server, ledger);
        engine = new QuestEngine(ledger, catalog.definitions(), parties,
                id -> !disconnected.contains(id) && server.getPlayerManager().getPlayer(id) != null);
        engine.onProgress((key, previous, run) -> {
            if (!previous.node.equals(run.node)) {
                var oldNode = catalog.definitions().get(key.quest()).nodes().get(previous.node);
                if (oldNode.autoAdvanceMessage() != null) {
                    var text = oldNode.autoAdvanceMessage().text();
                    if (key.party()) notifyMembers(server, run, text);
                    else {
                        var owner = server.getPlayerManager().getPlayer(key.player());
                        if (owner != null) owner.sendMessage(text, false);
                    }
                }
            }
            if (key.party()) {
                notifyProgress(server, key, run);
                syncParty(server, run);
            } else {
                var owner = server.getPlayerManager().getPlayer(key.player());
                if (owner != null) QuestInteractions.sync(owner);
            }
        });
        parties.allowRecruitment(engine::safeMembership);
        encounters = new QuestEncounters(ledger);
        combat = new QuestCombat(ledger, engine, encounters);
        npcs = QuestNpcCatalog.load(config.resolve("npcs"), catalog.definitions(), packs.npcs());
        director = new QuestDirector(server, catalog.definitions(), ledger, engine, adventureLocations,
                npcs.byEntity().values().stream().flatMap(List::stream).toList());
        dialogue = new QuestDialogue(npcs.byEntity(), catalog.definitions(), engine, ledger, director);
        sites = new QuestSites(server, catalog.definitions(), storyProfiles());
        presentation = new QuestPresentation(server, catalog.definitions(), sites, adventureLocations, engine, ledger);
        interactions = new QuestInteractions(engine, catalog.definitions(), presentation);
        LOG.info("Quest Engine loaded {} definitions, {} rejected", catalog.definitions().size(), catalog.rejected());
    }

    public static void initialize() {
        StoryNpcSpawns.initialize();
        CommandRegistrationCallback.EVENT.register((dispatcher, access, environment) -> dispatcher.register(StoryNpcSpawns.command()));
        CommandRegistrationCallback.EVENT.register((dispatcher, access, environment) -> dispatcher.register(QuestSites.command()));
        QuestRewards.initialize();
        QuestEncounters.initialize();
        QuestDialogue.initialize();
        DialoguePackets.register();
        ServerLifecycleEvents.SERVER_STARTING.register(server -> STARTING_CHUNKS.put(server, new java.util.LinkedHashSet<>()));
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            var service = new QuestServer(server);
            SERVERS.put(server, service);
            var startup = STARTING_CHUNKS.remove(server);
            if (startup != null) startup.forEach(chunk -> service.sites.loaded(server.getOverworld(), chunk, true));
            service.reconcileParties(server, null);
            for (var world : server.getWorlds())
                for (var entity : world.iterateEntities()) service.encounters.loaded(entity);
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            var service = SERVERS.get(server);
            if (service != null) {
                service.sites.awaitReservationOnShutdown();
                service.combat.flush();
            }
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            SERVERS.remove(server);
            STARTING_CHUNKS.remove(server);
        });
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            var service = SERVERS.get(server);
            if (service != null) {
                service.disconnected.remove(handler.player.getUuid());
                service.dialogue.lobbyPresenceChanged(server, handler.player.getUuid());
                service.engine.recoverPrologueFlag(handler.player.getUuid());
                service.recoverRewards(handler.player);
            }
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> server.execute(() -> {
            // Minecraft can execute queued work inline once shutdown begins.
            // Startup and the next tick reconcile quorum from the persisted roster.
            if (!server.isOnThread()) return;
            var service = SERVERS.get(server);
            if (service == null) return;
            var id = handler.player.getUuid();
            var connected = server.getPlayerManager().getPlayer(id);
            if (connected != null && connected != handler.player) return;
            service.parties.resetConsent(id);
            service.dialogue.disconnect(id, server);
            service.interactions.disconnect(id);
            if (service.parties.of(id) != null) {
                service.disconnected.add(id);
                service.dialogue.lobbyPresenceChanged(server, id);
                service.reconcileParties(server, id);
            }
        }));
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            var service = SERVERS.get(server);
            if (service == null) return;
            service.adventureLocations.tick();
            service.sites.tick();
            service.encounters.flush();
            if (server.getTicks() % 100 == 0) service.combat.flush();
            if (server.getTicks() % 10 == 0) {
                service.dialogue.prune(server);
                if (!service.villageQuests.isEmpty())
                    for (var player : server.getPlayerManager().getPlayerList()) service.dialogue.villageMarkers(player);
            }
            if (server.getTicks() % 20 == 0) {
                service.reconcileParties(server, null);
                service.disconnected.removeIf(id -> server.getPlayerManager().getPlayer(id) == null);
                for (var player : server.getPlayerManager().getPlayerList()) {
                    if (Math.floorMod(server.getTicks() / 20 + player.getId(), 5) == 0)
                        service.recoverRewards(player);
                    else QuestRewards.showOverflow(player);
                    service.activate(player);
                    service.dialogue.prewarm(player);
                    if (Math.floorMod(server.getTicks() / 20 + player.getId(), 5) == 0)
                        service.discoverVillages(player);
                }
            }
        });
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents.CHUNK_GENERATE.register((world, chunk) -> {
            var service = SERVERS.get(world.getServer());
            if (service != null) {
                service.adventureLocations.generated(world, chunk.getPos());
                service.sites.loaded(world, chunk.getPos(), true);
            } else if (world.getRegistryKey().equals(net.minecraft.world.World.OVERWORLD)) {
                var startup = STARTING_CHUNKS.get(world.getServer());
                if (startup != null && startup.size() < 4096) startup.add(chunk.getPos());
            }
        });
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents.CHUNK_LOAD.register((world, chunk) -> {
            var service = SERVERS.get(world.getServer());
            if (service != null) service.sites.loaded(world, chunk.getPos(), false);
        });
        net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents.BEFORE.register((world, player, pos, state, entity) -> {
            if (!(world instanceof net.minecraft.server.world.ServerWorld target)) return true;
            var service = SERVERS.get(target.getServer());
            return service == null || !service.sites.protects(target, pos)
                    && !service.presentation.protectedDoor(target, pos);
        });
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents.ENTITY_LOAD.register((entity, world) -> {
            var service = SERVERS.get(world.getServer());
            if (service != null) service.encounters.loaded(entity);
        });
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents.ENTITY_UNLOAD.register((entity, world) -> {
            var service = SERVERS.get(world.getServer());
            if (service != null) {
                var binding = QuestEncounters.binding(entity);
                if (binding != null) {
                    var definition = service.catalog.definitions().get(binding.quest());
                    var node = definition == null ? null : definition.nodes().get(binding.node());
                    boolean managed = node != null && node.encounters().stream()
                            .anyMatch(spawn -> spawn.tag().equals(binding.tag()) && spawn.defeatAll());
                    service.encounters.removed(entity, managed);
                }
                if (entity instanceof net.minecraft.entity.passive.VillagerEntity villager
                        && entity.getRemovalReason() != null && entity.getRemovalReason().shouldDestroy())
                    service.villages.retired(villager);
            }
        });
        net.fabricmc.fabric.api.event.player.UseBlockCallback.EVENT.register((player, world, hand, hit) -> {
            if (!(player instanceof ServerPlayerEntity serverPlayer)) return ActionResult.PASS;
            var service = SERVERS.get(serverPlayer.getServer());
            if (service == null) return ActionResult.PASS;
            if (!service.presentation.allowDoor(serverPlayer, hit.getBlockPos())) return ActionResult.FAIL;
            var result = hand == net.minecraft.util.Hand.MAIN_HAND
                    ? service.interactions.use(serverPlayer, hit.getBlockPos()) : ActionResult.PASS;
            if (result != ActionResult.PASS) return result;
            if (hand == net.minecraft.util.Hand.MAIN_HAND
                    && service.presentation.examineAmbient(serverPlayer, hit.getBlockPos())) return ActionResult.SUCCESS;
            var item = player.getStackInHand(hand).getItem();
            if ((item instanceof net.minecraft.item.BlockItem || item instanceof net.minecraft.item.BucketItem
                    || item instanceof net.minecraft.item.FlintAndSteelItem || item instanceof net.minecraft.item.FireChargeItem)
                    && (service.sites.protects(serverPlayer.getServerWorld(), hit.getBlockPos())
                        || service.sites.protects(serverPlayer.getServerWorld(), hit.getBlockPos().offset(hit.getSide()))))
                return ActionResult.FAIL;
            return ActionResult.PASS;
        });
        UseEntityCallback.EVENT.register((player, world, hand, npc, hit) -> {
            if (!(player instanceof ServerPlayerEntity serverPlayer) ||
                    !ServerPlayNetworking.canSend(serverPlayer, DialoguePackets.View.ID)) return ActionResult.PASS;
            var service = SERVERS.get(serverPlayer.getServer());
            if (service != null && hand == net.minecraft.util.Hand.MAIN_HAND
                    && npc instanceof StoryNpcEntity actor && serverPlayer.squaredDistanceTo(npc) <= 36)
                service.sites.repair(actor);
            return service == null ? ActionResult.PASS
                    : service.dialogue.interact(serverPlayer, hand, npc, payload -> send(serverPlayer, payload));
        });
        ServerPlayNetworking.registerGlobalReceiver(DialoguePackets.Reply.ID, (packet, context) -> {
            var player = context.player();
            var service = SERVERS.get(context.server());
            if (service != null) service.dialogue.choose(player, packet, payload -> send(player, payload));
        });
        ServerPlayNetworking.registerGlobalReceiver(DialoguePackets.Presented.ID, (packet, context) -> {
            var service = SERVERS.get(context.server());
            if (service != null) service.dialogue.presented(context.player(), packet);
        });
        ServerPlayNetworking.registerGlobalReceiver(DialoguePackets.Close.ID, (packet, context) -> {
            var service = SERVERS.get(context.server());
            if (service != null) service.dialogue.cancel(context.player().getUuid(), packet.session(), context.server());
        });
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((target, source, amount) -> QuestEncounters.allowDamage(target, source));
        ServerLivingEntityEvents.AFTER_DEATH.register((target, source) -> {
            if (!(target.getWorld() instanceof net.minecraft.server.world.ServerWorld world)) return;
            var service = SERVERS.get(world.getServer());
            if (service == null) return;
            var bind = QuestEncounters.binding(target);
            var event = new QuestTypes.Event("kill", Registries.ENTITY_TYPE.getId(target.getType()).toString(),
                    bind == null ? null : bind.instance(), target.getUuid(), bind == null ? null : bind.tag(), target.getUuid());
            if (bind != null) {
                if (!service.encounters.valid(target, bind)) return;
                var definition = service.catalog.definitions().get(bind.quest());
                var node = definition == null ? null : definition.nodes().get(bind.node());
                if (!bind.party() && node != null && node.encounters().stream()
                        .anyMatch(spawn -> spawn.defeatAll() && spawn.tag().equals(bind.tag()))) {
                    service.engine.dispatch(bind.owner(), event);
                    return;
                }
            }
            var player = com.witchersbestiary.contracts.Contracts.killer(target, source);
            if (player == null || bind != null && !canTargetEncounter(player, target)) return;
            if (bind != null && bind.party()) service.combat.flush(bind.key());
            dispatch(player, event);
        });
        registerCommands();
        CommandRegistrationCallback.EVENT.register((dispatcher, access, environment) ->
                dispatcher.register(QuestPartyCommands.command()));
    }

    private void discoverVillages(ServerPlayerEntity player) {
        if (!player.isAlive() || player.isSpectator() || villageQuests.isEmpty()) return;
        // A single survey per player interval, even when many external packs are installed.
        int index = Math.floorMod(server.getTicks() / 100 + player.getId(), villageQuests.size());
        var quest = villageQuests.get(index);
        if (dialogue.hasVillageProfiles(quest)) villages.discover(player.getServerWorld(), player.getBlockPos(), quest);
    }

    static QuestVillage villages(MinecraftServer server) {
        var service = SERVERS.get(server);
        return service == null ? null : service.villages;
    }

    static QuestScene.Site villagePoint(MinecraftServer server, QuestScene.Site site, QuestLedger.Run run) {
        var villages = villages(server);
        return villages == null ? null : villages.point(site, run);
    }

    static net.minecraft.util.math.BlockPos nativeSiteOrigin(MinecraftServer server, String quest, String location,
            net.minecraft.server.world.ServerWorld world, net.minecraft.util.math.BlockPos giver) {
        var service = SERVERS.get(server);
        return service == null ? null : service.sites.nativeOrigin(quest, location, world, giver);
    }

    static QuestAdventureLocations adventure(MinecraftServer server) {
        var service = SERVERS.get(server);
        return service == null ? null : service.adventureLocations;
    }

    public static boolean protectsSite(net.minecraft.server.world.ServerWorld world, net.minecraft.util.math.BlockPos pos) {
        var service = SERVERS.get(world.getServer());
        return service != null && service.sites.protects(world, pos);
    }

    Map<String, QuestNpc> storyProfiles() { return npcs.storyProfiles(); }
    QuestDefinition definition(String id) { return catalog.definitions().get(id); }

    static QuestLocations.Anchor location(MinecraftServer server, String id) {
        var service = SERVERS.get(server);
        var definition = service == null ? null : service.definition(id);
        if (definition == null || definition.location() == null) return null;
        var at = QuestLocations.get(server).bound(id);
        return at != null && at.fingerprint().equals(definition.fingerprint()) ? at : null;
    }

    public static boolean saveEncounterEntity(net.minecraft.entity.Entity entity) {
        var bind = QuestEncounters.binding(entity);
        if (bind == null || !(entity.getWorld() instanceof net.minecraft.server.world.ServerWorld world)) return true;
        var service = SERVERS.get(world.getServer());
        if (service == null) return true;
        var definition = service.catalog.definitions().get(bind.quest());
        var run = service.ledger.run(bind.key());
        if (run == null) return !service.ledger.writable();
        if (!QuestEngine.compatible(run, definition)) return true;
        var origin = definition.nodes().get(run.node).encounters().stream()
                .filter(spawn -> spawn.tag().equals(bind.tag())).findFirst()
                .map(spawn -> spawn.site().resolve(entity.getServer(), run)).orElse(null);
        return service.encounters.beforeSave(entity, bind, origin);
    }

    public static boolean isBoundEncounter(net.minecraft.entity.Entity entity) {
        return QuestEncounters.binding(entity) != null;
    }

    public static boolean canTargetEncounter(ServerPlayerEntity player, net.minecraft.entity.Entity target) {
        var binding = QuestEncounters.binding(target);
        if (binding == null) return true;
        if (!binding.party()) return binding.owner().equals(player.getUuid());
        var service = SERVERS.get(player.getServer());
        if (service == null || !player.isAlive() || player.isSpectator()) return false;
        return service.encounters.canFight(player.getUuid(), target, binding, service.engine);
    }

    public static void recordEncounterDamage(net.minecraft.entity.LivingEntity target,
                                             net.minecraft.entity.damage.DamageSource source, float damage) {
        if (damage <= 0 || QuestEncounters.binding(target) == null) return;
        var service = SERVERS.get(target.getServer());
        if (service != null) service.combat.damage(target, source, damage);
    }

    static boolean flushContribution(ServerPlayerEntity player, QuestLedger.Key key) {
        var service = SERVERS.get(player.getServer());
        return !key.party() || service == null || service.combat.flush(key);
    }

    /** Publish a trusted gameplay event from the server thread. */
    public static void dispatch(ServerPlayerEntity player, QuestTypes.Event event) {
        var service = SERVERS.get(player.getServer());
        if (service != null && player.getServer().isOnThread()) service.engine.dispatch(player.getUuid(), event);
    }

    public static void addSenseClue(ServerPlayerEntity player, com.google.gson.JsonObject snapshot) {
        var service = SERVERS.get(player.getServer());
        if (service != null) service.interactions.addClue(player, snapshot);
    }

    public static boolean inspectSenseClue(ServerPlayerEntity player, UUID id) {
        var service = SERVERS.get(player.getServer());
        return service != null && com.witchersbestiary.contracts.tracking.Investigations.enabled(player.getUuid())
                && service.interactions.inspect(player, id);
    }

    private void activate(ServerPlayerEntity player) {
        engine.active(player.getUuid()).forEach((key, run) -> {
            var definition = catalog.definitions().get(key.quest());
            if (engine.running(key, run) && QuestEngine.compatible(run, definition))
                encounters.activate(player, key, run, definition.nodes().get(run.node));
        });
    }

    static void changed(ServerPlayerEntity player, QuestLedger.Key key, QuestLedger.Run old) {
        var service = SERVERS.get(player.getServer());
        if (service == null) return;
        var definition = service.catalog.definitions().get(key.quest());
        if (old != null && definition != null)
            service.encounters.cleanup(player.getServer(), key, old, definition.nodes().get(old.node));
        if (key.party()) {
            service.readyNotices.remove(key);
            service.engine.forget(key);
            var run = service.ledger.run(key);
            if (run != null) service.notifyProgress(player.getServer(), key, run);
            else if (old != null) {
                var result = service.ledger.result(key);
                if (result != null) {
                    notifyMembers(player.getServer(), old,
                            resultMessage(definition, key.quest(), result));
                    for (var id : result.participants()) {
                        var member = player.getServer().getPlayerManager().getPlayer(id);
                        if (member != null && !service.disconnected.contains(id)) service.claimParty(member, key.quest(), true);
                    }
                }
            }
        }
        if (!key.party() && old != null && service.ledger.run(key) == null)
            service.payPersonal(player, key);
        if (old != null && definition != null && definition.village() != null && service.ledger.run(key) == null) {
            var result = service.ledger.result(key);
            var completion = result == null ? null : result.history().get(player.getUuid());
            if (completion != null && Objects.equals(completion.origin(), old.origin))
                service.villages.consequence(old, result.ending());
        }
        service.activate(player);
        QuestInteractions.sync(player);
        if (key.party()) {
            var participants = old == null ? service.ledger.run(key) : old;
            if (participants != null) syncParty(player.getServer(), participants);
        }
    }

    static void focus(ServerPlayerEntity player, String quest) {
        var service = SERVERS.get(player.getServer());
        if (service != null) service.interactions.track(player, quest);
    }

    static void activation(ServerPlayerEntity player, String quest, String note) {
        var service = SERVERS.get(player.getServer());
        if (service == null) return;
        var key = service.engine.key(player.getUuid(), quest);
        service.recentActivation.remove(key);
        service.recentActivation.put(key, note);
        while (service.recentActivation.size() > 128) service.recentActivation.remove(service.recentActivation.keySet().iterator().next());
        if (!note.startsWith("Committed")) LOG.warn("Quest activation [{} / {}]: {}", quest, player.getUuid(), note);
    }

    private static void syncParty(MinecraftServer server, QuestLedger.Run run) {
        for (var id : run.participants) {
            var player = server.getPlayerManager().getPlayer(id);
            if (player != null) QuestInteractions.sync(player);
        }
    }

    private void notifyProgress(MinecraftServer server, QuestLedger.Key key, QuestLedger.Run run) {
        var quest = catalog.definitions().get(key.quest());
        if (quest != null && quest.nodes().get(run.node).hud() == null)
            notifyMembers(server, run, progress(key, run));
    }

    private static Text progress(QuestLedger.Key key, QuestLedger.Run run) {
        return message("party_progress", key.quest(), run.node, Arrays.toString(run.progress));
    }

    static void notifyMembers(MinecraftServer server, QuestLedger.Run run, Text text) {
        for (var id : run.participants) {
            var member = server.getPlayerManager().getPlayer(id);
            if (member != null) member.sendMessage(text);
        }
    }

    private void reconcileParties(MinecraftServer server, UUID disconnecting) {
        for (var party : parties.all()) {
            for (var entry : Map.copyOf(ledger.active(party.owner())).entrySet()) {
                var key = new QuestLedger.Key(party.id(), entry.getKey(), true);
                var run = entry.getValue();
                if (engine.reconcile(key, run, disconnecting)) {
                    notifyMembers(server, run, message("party_quorum_paused", key.quest()));
                    run = ledger.run(key);
                    syncParty(server, run);
                }
                if (!engine.quorum(key, run, disconnecting)) readyNotices.remove(key);
                else if (run.quorumPause && definition(key.quest()).party().lobby() != null
                        && engine.resume(key)) {
                    notifyMembers(server, run, message("coop_resumed"));
                    syncParty(server, ledger.run(key));
                } else if (run.quorumPause && readyNotices.add(key))
                    notifyMembers(server, run, message("party_ready", key.quest()));
            }
        }
    }

    Text partyStatus(QuestParties.Party party, MinecraftServer server) {
        var online = party.members().stream().filter(id -> !disconnected.contains(id)
                && server.getPlayerManager().getPlayer(id) != null).count();
        var text = message("party_status_detail", party.id().toString(), party.leader().toString(), online, party.members().size()).copy();
        var enrolled = ledger.active(party.owner()).values().stream().findFirst().map(run -> run.participants).orElse(Set.of());
        for (var id : new TreeSet<>(party.members())) {
            var player = server.getPlayerManager().getPlayer(id);
            if (player == null || disconnected.contains(id)) {
                text.append("\n").append(message("party_member_offline", id.toString()));
            } else text.append("\n").append(message("party_member_online", player.getName(), id.toString()));
            if (!enrolled.isEmpty() && !enrolled.contains(id)) text.append(" ").append(message("party_reserve"));
        }
        ledger.active(party.owner()).forEach((quest, run) -> {
            var key = new QuestLedger.Key(party.id(), quest, true);
            text.append("\n").append(progress(key, run)).append(" / ").append(run.instance.toString());
            if (!QuestEngine.compatible(run, definition(quest))) text.append("\n").append(message("changed"));
            run.participation.stats().forEach((id, stats) -> text.append("\n").append(message("party_contribution", id.toString(),
                    String.format(Locale.ROOT, "%.1f", stats.damage()), stats.kills(), stats.encounters().size(),
                    stats.activities().size())));
            if (run.quorumPause || (!run.paused && !engine.running(key, run)))
                text.append("\n").append(message("party_quorum_paused", quest));
            else if (run.paused) text.append("\n").append(message("paused_hint", quest));
        });
        if (!parties.active(party)) text.append("\n").append(message("inactive"));
        return text;
    }

    String membership(ServerPlayerEntity player, boolean join) {
        var party = parties.of(player.getUuid());
        if (party == null) return "no_party";
        var quest = ledger.active(party.owner()).keySet().stream().findFirst().orElse(null);
        if (quest == null) return "no_run";
        var key = new QuestLedger.Key(party.id(), quest, true);
        if (!player.isAlive() || player.isSpectator() || !combat.flush(key)) return "unavailable";
        var result = engine.membership(player.getUuid(), key, join);
        if (result.equals("run_left") || result.equals("run_joined")) {
            dialogue.close(player, payload -> send(player, payload));
            reconcileParties(player.getServer(), null);
            var run = ledger.run(key);
            QuestInteractions.sync(player);
            syncParty(player.getServer(), run);
            notifyMembers(player.getServer(), run, message(join ? "party_run_join_notice" : "party_run_leave_notice", player.getName()));
            if (run.quorumPause && !engine.quorum(key, run, null))
                notifyMembers(player.getServer(), run, message("party_quorum_paused", quest));
        }
        return result;
    }

    Text partyOffer(ServerPlayerEntity actor, String id) {
        var definition = definition(id);
        if (definition == null || definition.party() == null) return message("unavailable");
        var key = engine.key(actor.getUuid(), id);
        var offer = !adventureLocations.available(definition)
                || definition.location() != null && location(actor.getServer(), id) == null ? QuestEngine.Offer.UNAVAILABLE
                : engine.offer(actor.getUuid(), key, definition, context(actor, ledger.run(key)));
        return switch (offer) {
            case NO_PARTY -> message("party_no_party");
            case LEADER_ONLY -> message("party_leader_only");
            case PARTY_SIZE -> message("party_size", definition.party().minPlayers(), definition.party().maxPlayers());
            case PARTY_OFFLINE -> message("party_offline");
            case PARTY_ACTIVE -> message("party_active");
            case PARTY_NOT_ENROLLED -> message("party_not_enrolled");
            default -> Text.literal(offer.name());
        };
    }

    boolean recoverPartyEnemy(MinecraftServer server, UUID id, String quest, String tag) {
        return encounters.retry(server, new QuestLedger.Key(id, quest, true), definition(quest), tag);
    }

    boolean abandonParty(MinecraftServer server, UUID id, String quest) {
        var key = new QuestLedger.Key(id, quest, true);
        var old = ledger.run(key);
        if (!ledger.abandon(key)) return false;
        engine.forget(key);
        readyNotices.remove(key);
        var definition = definition(quest);
        if (definition != null) encounters.cleanup(server, key, old, definition.nodes().get(old.node));
        notifyMembers(server, old, message("abandoned"));
        return true;
    }

    private int pause(ServerPlayerEntity player, String id, boolean resume) {
        var key = engine.key(player.getUuid(), id);
        var run = ledger.run(key);
        boolean danger = recentCombat(player);
        if (!engine.leader(player.getUuid(), key)) {
            player.sendMessage(message("party_leader_only"));
            return 0;
        }
        if (key.party() && run != null && !resume)
            danger |= run.participants.stream().map(player.getServer().getPlayerManager()::getPlayer)
                    .filter(Objects::nonNull).anyMatch(QuestServer::recentCombat);
        boolean success = player.isAlive() && !player.isSpectator()
                && (resume ? engine.resume(key) : engine.pause(key, danger));
        if (success) {
            dialogue.close(player, payload -> send(player, payload));
            if (resume) activate(player);
        }
        var feedback = message(success ? (resume ? "resumed" : "paused") : (resume ? "cannot_resume" : "cannot_pause"));
        if (success && key.party()) {
            readyNotices.remove(key);
            notifyMembers(player.getServer(), run, feedback);
        } else player.sendMessage(feedback);
        if (success && key.party()) syncParty(player.getServer(), run);
        else if (success) QuestInteractions.sync(player);
        return success ? 1 : 0;
    }

    private static boolean recentCombat(ServerPlayerEntity player) {
        return (player.getLastAttacker() != null && player.age - player.getLastAttackedTime() < 100)
                || (player.getLastAttackTime() > 0 && player.age - player.getLastAttackTime() < 100);
    }

    private static void registerCommands() {
        CommandRegistrationCallback.EVENT.register((dispatcher, access, environment) -> dispatcher.register(literal("wbquest")
                .then(QuestLocations.command())
                .then(directorCommand())
                .then(literal("track")
                        .then(literal("auto").executes(ctx -> track(ctx.getSource().getPlayerOrThrow(), null)))
                        .then(literal("contract").executes(ctx -> track(ctx.getSource().getPlayerOrThrow(), QuestInteractions.CONTRACT)))
                        .then(argument("quest", IdentifierArgumentType.identifier()).executes(ctx ->
                                track(ctx.getSource().getPlayerOrThrow(), IdentifierArgumentType.getIdentifier(ctx, "quest").toString()))))
                .then(literal("status").executes(ctx -> {
                    var player = ctx.getSource().getPlayerOrThrow();
                    return service(ctx.getSource().getServer()).status(player.getUuid(), player::sendMessage);
                }))
                .then(literal("abandon").then(argument("quest", IdentifierArgumentType.identifier()).executes(ctx -> {
                    var player = ctx.getSource().getPlayerOrThrow();
                    var service = service(ctx.getSource().getServer());
                    var key = key(player, IdentifierArgumentType.getIdentifier(ctx, "quest").toString());
                    var old = service.ledger.run(key);
                    boolean removed = service.ledger.abandon(key);
                    if (removed) changed(player, key, old);
                    service.dialogue.close(player, payload -> send(player, payload));
                    player.sendMessage(message(removed ? "abandoned" : "inactive"));
                    return removed ? 1 : 0;
                })))
                .then(literal("pause").then(argument("quest", IdentifierArgumentType.identifier()).executes(ctx ->
                        service(ctx.getSource().getServer()).pause(ctx.getSource().getPlayerOrThrow(),
                                IdentifierArgumentType.getIdentifier(ctx, "quest").toString(), false))))
                .then(literal("resume").then(argument("quest", IdentifierArgumentType.identifier()).executes(ctx ->
                        service(ctx.getSource().getServer()).pause(ctx.getSource().getPlayerOrThrow(),
                                IdentifierArgumentType.getIdentifier(ctx, "quest").toString(), true))))
                .then(literal("claim").then(argument("quest", IdentifierArgumentType.identifier()).executes(ctx -> {
                    var player = ctx.getSource().getPlayerOrThrow();
                    return service(ctx.getSource().getServer()).claim(player, IdentifierArgumentType.getIdentifier(ctx, "quest").toString()) ? 1 : 0;
                })))
                .then(literal("debug").requires(source -> source.hasPermissionLevel(2))
                        .executes(ctx -> {
                            var service = service(ctx.getSource().getServer());
                            ctx.getSource().sendFeedback(() -> Text.literal("Quest definitions: " + service.catalog.definitions().keySet()
                                    + "; rejected: " + service.catalog.rejected() + "; writable: " + service.ledger.writable()), false);
                            service.ledger.locks().forEach((lock, owner) -> ctx.getSource().sendFeedback(
                                    () -> Text.literal(lock + " held by " + owner.player() + " for " + owner.quest()), false));
                            return 1;
                        })
                        .then(literal("recover").then(argument("player", net.minecraft.command.argument.UuidArgumentType.uuid())
                                .then(argument("quest", IdentifierArgumentType.identifier())
                                .then(argument("tag", com.mojang.brigadier.arguments.StringArgumentType.word()).executes(ctx -> {
                                    var service = service(ctx.getSource().getServer());
                                    var id = IdentifierArgumentType.getIdentifier(ctx, "quest").toString();
                                    var key = new QuestLedger.Key(net.minecraft.command.argument.UuidArgumentType.getUuid(ctx, "player"), id);
                                    boolean queued = service.encounters.retry(ctx.getSource().getServer(), key,
                                            service.catalog.definitions().get(id), com.mojang.brigadier.arguments.StringArgumentType.getString(ctx, "tag"));
                                    ctx.getSource().sendFeedback(() -> Text.literal(queued ? "Enemy recovery queued" : "Enemy cannot be safely rearmed"), false);
                                    return queued ? 1 : 0;
                                })))))
                        .then(literal("activation").then(argument("player", EntityArgumentType.player())
                                .then(argument("quest", IdentifierArgumentType.identifier()).executes(ctx -> {
                                    var player = EntityArgumentType.getPlayer(ctx, "player");
                                    var id = IdentifierArgumentType.getIdentifier(ctx, "quest").toString();
                                    var quest = service(ctx.getSource().getServer());
                                    return directorFeedback(ctx.getSource(), quest.activationDetails(player, id));
                                }))))
                        .then(argument("uuid", net.minecraft.command.argument.UuidArgumentType.uuid()).executes(ctx ->
                                service(ctx.getSource().getServer()).status(net.minecraft.command.argument.UuidArgumentType.getUuid(ctx, "uuid"),
                                        line -> ctx.getSource().sendFeedback(() -> line, false)))))));
    }

    private static LiteralArgumentBuilder<ServerCommandSource> directorCommand() {
        return literal("director").requires(source -> source.hasPermissionLevel(2))
                .then(literal("metrics").executes(ctx -> directorFeedback(ctx.getSource(),
                        List.of(service(ctx.getSource().getServer()).director.metrics()))))
                .then(literal("history").then(argument("player", EntityArgumentType.player()).executes(ctx -> {
                    var player = EntityArgumentType.getPlayer(ctx, "player");
                    var ledger = service(ctx.getSource().getServer()).ledger;
                    return directorFeedback(ctx.getSource(), new TreeMap<>(ledger.history(player.getUuid())).entrySet()
                            .stream().map(Object::toString).toList());
                })))
                .then(literal("inspect").then(argument("player", EntityArgumentType.player())
                        .then(argument("npc", EntityArgumentType.entity()).executes(ctx -> {
                            var director = service(ctx.getSource().getServer()).director;
                            return directorFeedback(ctx.getSource(), director.inspect(EntityArgumentType.getPlayer(ctx, "player"),
                                    EntityArgumentType.getEntity(ctx, "npc"), false));
                        }))))
                .then(literal("refresh").then(argument("player", EntityArgumentType.player())
                        .then(argument("npc", EntityArgumentType.entity()).executes(ctx -> {
                            var director = service(ctx.getSource().getServer()).director;
                            director.inspect(EntityArgumentType.getPlayer(ctx, "player"), EntityArgumentType.getEntity(ctx, "npc"), true);
                            return directorFeedback(ctx.getSource(), List.of("Offers will refresh at the next conversation."));
                        }))))
                .then(literal("eligible").then(argument("player", EntityArgumentType.player())
                        .then(argument("npc", EntityArgumentType.entity()).executes(ctx -> {
                            var service = service(ctx.getSource().getServer());
                            var player = EntityArgumentType.getPlayer(ctx, "player");
                            var npc = EntityArgumentType.getEntity(ctx, "npc");
                            return directorFeedback(ctx.getSource(), service.npcs.byEntity()
                                    .getOrDefault(Registries.ENTITY_TYPE.getId(npc.getType()).toString(), List.of()).stream()
                                    .filter(profile -> profile.pool() != null && profile.matches(npc))
                                    .flatMap(profile -> service.director.eligibility(player, npc, profile).stream()).toList());
                        }))))
                .then(literal("explain").then(argument("player", EntityArgumentType.player())
                        .then(argument("npc", EntityArgumentType.entity())
                                .then(argument("quest", IdentifierArgumentType.identifier()).executes(ctx -> {
                                    var service = service(ctx.getSource().getServer());
                                    var id = IdentifierArgumentType.getIdentifier(ctx, "quest").toString();
                                    var quest = service.catalog.definitions().get(id);
                                    if (quest == null || !quest.director().enabled())
                                        return directorFeedback(ctx.getSource(), List.of("Unknown Director quest " + id));
                                    var player = EntityArgumentType.getPlayer(ctx, "player");
                                    var npc = EntityArgumentType.getEntity(ctx, "npc");
                                    return directorFeedback(ctx.getSource(), List.of(id + " automatic "
                                            + service.director.explain(player, npc, quest, false) + ", manual "
                                            + service.director.explain(player, npc, quest, true)));
                                })))));
    }

    private static int directorFeedback(ServerCommandSource source, List<String> lines) {
        if (lines.isEmpty()) source.sendFeedback(() -> Text.literal("No entries."), false);
        lines.forEach(line -> source.sendFeedback(() -> Text.literal(line), false));
        return lines.size();
    }

    private static int track(ServerPlayerEntity player, String id) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        boolean changed = service(player.getServer()).interactions.track(player, id);
        player.sendMessage(message(changed ? "tracking_changed" : "inactive"), true);
        return changed ? 1 : 0;
    }

    static QuestServer service(MinecraftServer server) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        var service = SERVERS.get(server);
        if (service == null) throw new com.mojang.brigadier.exceptions.SimpleCommandExceptionType(message("unavailable")).create();
        return service;
    }

    static void send(ServerPlayerEntity player, CustomPayload payload) {
        if (ServerPlayNetworking.canSend(player, payload.getId())) ServerPlayNetworking.send(player, payload);
    }

    private boolean claim(ServerPlayerEntity player, String id) {
        var key = key(player, id);
        var result = ledger.result(key);
        if (result == null || result.delivered()) {
            boolean paid = claimParty(player, id, true);
            if (!paid && ledger.partyResults(player.getUuid()).entrySet().stream()
                    .noneMatch(entry -> entry.getKey().quest().equals(id) && entry.getValue().pending(player.getUuid())))
                player.sendMessage(message("no_reward"));
            return paid;
        }
        boolean delivered = payPersonal(player, key);
        if (!delivered) player.sendMessage(message("pending"));
        return delivered;
    }

    private void recoverRewards(ServerPlayerEntity player) {
        if (disconnected.contains(player.getUuid())) return;
        for (var entry : Map.copyOf(ledger.active(player.getUuid())).entrySet()) {
            if (!entry.getValue().itemPending()) continue;
            var key = new QuestLedger.Key(player.getUuid(), entry.getKey());
            if (engine.recoverItems(player, key, catalog.definitions().get(entry.getKey())))
                changed(player, key, entry.getValue());
        }
        var pendingPersonal = ledger.results(player.getUuid()).entrySet().stream()
                .filter(entry -> !entry.getValue().delivered()).map(Map.Entry::getKey).toList();
        for (var id : pendingPersonal) payPersonal(player, new QuestLedger.Key(player.getUuid(), id));
        claimParty(player, null, false);
        QuestRewards.showOverflow(player);
    }

    private boolean payPersonal(ServerPlayerEntity player, QuestLedger.Key key) {
        var result = ledger.result(key);
        if (result == null || result.delivered()) return false;
        boolean delivered = engine.claim(key,
                (sequence, crowns) -> QuestRewards.deliver(player, key.quest(), sequence, crowns, result.items()));
        if (delivered) notifyReward(player, result);
        return delivered;
    }

    private void notifyReward(ServerPlayerEntity player, QuestLedger.Result result) {
        player.sendMessage(QuestRewards.message(result));
        if (!QuestRewards.overflow(player).isEmpty()) player.sendMessage(message("reward_overflow"));
    }

    private boolean claimParty(ServerPlayerEntity player, String quest, boolean notifyPending) {
        boolean paid = false;
        var actor = player.getUuid();
        for (var entry : ledger.partyResults(actor).entrySet()) {
            var id = entry.getKey().quest();
            var result = entry.getValue();
            if ((quest != null && !quest.equals(id)) || !result.pending(actor)) continue;
            boolean delivered = engine.claimParty(entry.getKey(), actor,
                    (receipt, crowns) -> QuestRewards.deliver(player, receipt, 1, crowns, result.items()));
            if (delivered) notifyReward(player, result);
            else if (notifyPending) player.sendMessage(message("pending"));
            paid |= delivered;
        }
        return paid;
    }

    private int status(UUID player, java.util.function.Consumer<Text> output) {
        if (!ledger.writable()) {
            output.accept(message("unavailable"));
            return 0;
        }
        var runs = engine.active(player);
        var results = ledger.results(player);
        runs.forEach((key, run) -> {
            String id = key.quest();
            var definition = catalog.definitions().get(id);
            var actor = definition == null ? null : onlinePlayer(player);
            if (actor != null && QuestEngine.compatible(run, definition))
                output.accept(definition.title().text().copy().append("\n")
                        .append(QuestObjective.journal(definition.nodes().get(run.node), run, context(actor, run))));
            else output.accept(Text.literal(id + " r" + run.revision + " / " + run.node));
            if (!QuestEngine.compatible(run, definition)) output.accept(message("changed"));
            else if (run.quorumPause || (!run.paused && !engine.running(key, run)))
                output.accept(message("party_quorum_paused", id));
            else if (run.paused) output.accept(message("paused_hint", id));
            if (!run.enemies.isEmpty()) output.accept(Text.literal("Encounter: " + new TreeMap<>(run.enemies)));
        });
        results.forEach((id, result) -> {
            output.accept(resultMessage(catalog.definitions().get(id), id, result));
            if (!result.delivered()) output.accept(message("pending"));
        });
        var cooperative = ledger.partyResults(player);
        cooperative.forEach((key, result) -> {
            output.accept(resultMessage(catalog.definitions().get(key.quest()), key.quest(), result));
            if (result.pending(player)) output.accept(message("pending"));
        });
        if (runs.isEmpty() && results.isEmpty() && cooperative.isEmpty()) output.accept(message("inactive"));
        return 1;
    }

    private ServerPlayerEntity onlinePlayer(UUID player) {
        return server.getPlayerManager().getPlayer(player);
    }

    private List<String> activationDetails(ServerPlayerEntity player, String id) {
        var definition = catalog.definitions().get(id);
        if (definition == null) return List.of("Unknown quest " + id);
        var key = engine.key(player.getUuid(), id);
        var run = ledger.run(key);
        var result = ledger.result(key);
        var context = context(player, run);
        var lines = new ArrayList<String>();
        lines.add(id + " / " + engine.offer(player.getUuid(), key, definition, context)
                + " / site bound=" + adventureLocations.hasScene(id));
        lines.add(recentActivation.getOrDefault(key, "No acceptance attempt recorded this server session"));
        if (run != null) {
            lines.add("Instance=" + run.instance + " stage=" + run.node + " flags=" + new TreeMap<>(run.flags));
            if (QuestEngine.compatible(run, definition))
                lines.add("Objective: " + QuestObjective.journal(definition.nodes().get(run.node), run, context).getString());
        }
        if (result != null) lines.add("Ending=" + result.ending() + " delivered=" + result.delivered());
        lines.addAll(adventureLocations.inspect(id));
        return lines;
    }

    private static Text resultMessage(QuestDefinition definition, String id, QuestLedger.Result result) {
        var ending = definition == null ? null : definition.journalEnding(result.ending());
        return ending == null ? message(result.failed() ? "status_failed" : "status_finished", id, result.ending())
                : message(result.failed() ? "status_failed" : "status_finished", definition.title().text(), ending.summary().text());
    }

    static QuestLedger.Key key(ServerPlayerEntity player, String quest) {
        return new QuestLedger.Key(player.getUuid(), quest);
    }

    static QuestTypes.Context context(ServerPlayerEntity player, QuestLedger.Run run) {
        return new QuestTypes.Context(run == null ? Map.of() : Collections.unmodifiableMap(run.flags),
                id -> player.getInventory().count(Registries.ITEM.get(Identifier.of(id))), player);
    }

    static Text message(String key, Object... args) {
        return Text.translatable("quest.witchersbestiary." + key, args);
    }
}
