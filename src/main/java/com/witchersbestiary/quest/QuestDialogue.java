package com.witchersbestiary.quest;

import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import net.minecraft.entity.Entity;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.registry.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;

final class QuestDialogue {
    private static final long LIFE = TimeUnit.SECONDS.toNanos(90);
    private static final int LOBBY_CANCEL = -7, LOBBY_PUBLIC = -8, LOBBY_JOIN = -9,
            LOBBY_READY = -10, LOBBY_UNREADY = -11, LOBBY_INVITE_MENU = -12,
            LOBBY_INVITE = -13, LOBBY_BACK = -14, PERSONAL_CLUE = -15;
    private static final int MAX_OPTIONS = 256;
    private static final net.fabricmc.fabric.api.attachment.v1.AttachmentType<List<String>> VISITS =
            net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry.create(
                    Identifier.of("witchersbestiary", "story_visits"),
                    builder -> builder.persistent(com.mojang.serialization.Codec.STRING.listOf()).copyOnDeath());

    private static final net.fabricmc.fabric.api.attachment.v1.AttachmentType<List<String>> READ =
            net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry.create(
                    Identifier.of("witchersbestiary", "dialogue_read"),
                    builder -> builder.persistent(com.mojang.serialization.Codec.STRING.listOf()).copyOnDeath());

    static void initialize() {}

    private record VoteOption(String decision, String option, boolean tie) {}
    private record Answer(DialoguePackets.Option option, QuestNpc npc, UUID run, String node, int action,
                          QuestLedger.Key offerKey, VoteOption vote, QuestOfferRegistry.Offer ticket,
                          String history, QuestDefinition.PersonalClue clue) {
        Answer(DialoguePackets.Option option, QuestNpc npc, UUID run, String node, int action,
               QuestLedger.Key offerKey, VoteOption vote, QuestOfferRegistry.Offer ticket) {
            this(option, npc, run, node, action, offerKey, vote, ticket, null, null);
        }
        Answer(DialoguePackets.Option option, QuestNpc npc, UUID run, String node, int action,
               QuestLedger.Key offerKey, VoteOption vote) {
            this(option, npc, run, node, action, offerKey, vote, null);
        }
        static Answer personal(DialoguePackets.Option option, QuestNpc npc, QuestLedger.Run run,
                               QuestDefinition.PersonalClue clue) {
            return new Answer(option, npc, run.instance, run.node, PERSONAL_CLUE,
                    null, null, null, null, clue);
        }

        Answer withHistory(String key) {
            return new Answer(option, npc, run, node, action, offerKey, vote, ticket, key, clue);
        }
    }
    private record Session(UUID id, int page, Entity actor, long opened,
                           List<Answer> answers, String pendingRead) {
        Session(UUID id, int page, Entity actor, long opened, List<Answer> answers) {
            this(id, page, actor, opened, answers, null);
        }
        UUID npc() { return actor.getUuid(); }
    }

    private final Map<UUID, Session> sessions = new HashMap<>();
    private final Map<String, List<QuestNpc>> npcs;
    private final Map<String, QuestDefinition> quests;
    private final QuestEngine engine;
    private final boolean earlyPreparation;
    private final QuestLedger ledger;
    private final QuestDirector director;
    private final Set<UUID> preparingLobbies = new HashSet<>();

    QuestDialogue(Map<String, List<QuestNpc>> npcs, Map<String, QuestDefinition> quests, QuestEngine engine, QuestLedger ledger) {
        this(npcs, quests, engine, ledger, null);
    }

    QuestDialogue(Map<String, List<QuestNpc>> npcs, Map<String, QuestDefinition> quests, QuestEngine engine,
                  QuestLedger ledger, QuestDirector director) {
        this.director = director;
        this.npcs = npcs;
        this.quests = quests;
        earlyPreparation = quests.values().stream().anyMatch(quest -> !quest.locations().isEmpty()
                && quest.placement().strategy() != QuestPlacementRules.Strategy.ON_ACCEPT);
        this.engine = engine;
        this.ledger = ledger;
    }

    void prewarm(ServerPlayerEntity player) {
        if (!earlyPreparation || !player.isAlive() || player.isSpectator()) return;
        var world = player.getServerWorld();
        for (var entity : world.getOtherEntities(player, player.getBoundingBox().expand(10),
                actor -> actor instanceof StoryNpcEntity || actor instanceof net.minecraft.entity.passive.VillagerEntity)) {
            for (var npc : npcs.getOrDefault(Registries.ENTITY_TYPE.getId(entity.getType()).toString(), List.of())) {
                var quest = npc.quest() == null ? null : quests.get(npc.quest());
                if (quest == null || quest.director().enabled() || quest.locations().isEmpty()
                        || quest.placement().strategy() == QuestPlacementRules.Strategy.ON_ACCEPT
                        || !npc.matches(entity) || !startsQuest(quest, npc) || !allowed(player, npc)) continue;
                schedule(player, entity, npc, quest);
            }
        }
    }

    private void schedule(ServerPlayerEntity player, Entity entity, QuestNpc npc, QuestDefinition quest) {
        var key = engine.key(player.getUuid(), quest.id());
        var world = player.getServerWorld();
        var context = QuestServer.context(player, ledger.run(key));
        if (engine.offer(player.getUuid(), key, quest, context) != QuestEngine.Offer.AVAILABLE) return;
        QuestServer.adventure(player.getServer()).prewarm(quest, world, entity.getBlockPos(),
                () -> !player.isRemoved() && player.isAlive() && !player.isSpectator() && entity.isAlive()
                        && player.getServerWorld() == world && player.squaredDistanceTo(entity) <= 144
                        && npc.matches(entity) && allowed(player, npc));
    }

    ActionResult interact(ServerPlayerEntity player, Hand hand, Entity entity, Consumer<CustomPayload> send) {
        if (hand != Hand.MAIN_HAND || !near(player, entity)) return ActionResult.PASS;
        var profiles = npcs.getOrDefault(Registries.ENTITY_TYPE.getId(entity.getType()).toString(), List.of())
                .stream().filter(npc -> eligible(player, entity, npc)
                        && (entity instanceof StoryNpcEntity || player.isSneaking() || isVillage(npc)))
                .limit(MAX_OPTIONS - 1).toList();
        if (profiles.isEmpty()) return ActionResult.PASS;
        boolean village = entity instanceof net.minecraft.entity.passive.VillagerEntity
                && profiles.stream().anyMatch(this::isVillage);

        var previous = sessions.get(player.getUuid());
        if (!QuestConversations.begin(entity, player)) return ActionResult.PASS;
        if (previous != null && previous.actor() != entity)
            detach(player.getUuid(), previous);
        var speaker = entity instanceof StoryNpcEntity story
                ? profiles.stream().filter(npc -> npc.id().equals(story.profileId())).findFirst().orElse(profiles.getFirst())
                : profiles.getFirst();
        var session = new Session(UUID.randomUUID(), 0, entity,
                previous != null && previous.actor() == entity ? previous.opened() : System.nanoTime(), List.of());
        if (village) {
            var menu = new ArrayList<Answer>();
            for (var profile : profiles) {
                Text label = profiles.size() == 1 ? QuestServer.message("village_talk")
                        : profile.quest() == null || quests.get(profile.quest()) == null ? profile.speaker(entity) : quests.get(profile.quest()).title().text();
                menu.add(option(label, profile, null, null, -5, true));
            }
            menu.add(option(QuestServer.message("village_trade"), speaker, null, null, -6, true));
            publish(player, session, speaker.speaker(entity), Text.empty(), Text.empty(), menu, send);
            return ActionResult.SUCCESS;
        }
        recordTalk(player, entity, speaker, null);
        var greeting = greet(player, entity, speaker);
        if (profiles.size() == 1) {
            show(player, entity, speaker, session, send, greeting);
        } else {
            var menu = profiles.stream().map(npc -> option(npc.quest() == null ? npc.name().text()
                    : quests.get(npc.quest()).title().text(), npc, null, null, -2, true)).toList();
            publish(player, session, speaker.speaker(entity), Text.empty(),
                    greeting == null ? QuestServer.message("topics") : greeting, menu, send);
        }
        return ActionResult.SUCCESS;
    }

    private Text greet(ServerPlayerEntity player, Entity entity, QuestNpc profile) {
        if (profile.greetings().equals(QuestGreeting.Script.EMPTY)) return null;
        var seen = player.getAttached(VISITS);
        boolean visited = seen != null && seen.contains(profile.id());
        var key = profile.quest() == null ? null : engine.key(player.getUuid(), profile.quest());
        var greeting = profile.greetings().select(visited, key == null ? null : ledger.run(key),
                key == null ? null : ledger.result(key));
        if (!visited && (seen == null || seen.size() < 512)) {
            var updated = seen == null ? new ArrayList<String>() : new ArrayList<>(seen);
            updated.add(profile.id());
            player.setAttached(VISITS, List.copyOf(updated));
        }
        if (greeting == null) return null;
        react(entity, greeting.emotion());
        return greeting.text().text();
    }

    private static void react(Entity entity, String emotion) {
        if (emotion != null && entity instanceof StoryNpcEntity npc) npc.gesture(emotion);
    }

    private void recordTalk(ServerPlayerEntity player, Entity entity, QuestNpc npc, String reply) {
        engine.dispatch(player.getUuid(), talk(entity, npc, reply));
    }

    private static QuestTypes.Event talk(Entity entity, QuestNpc npc, String reply) {
        String identity = entity instanceof StoryNpcEntity story ? story.profileId() : npc.id();
        return new QuestTypes.Event("talk_to_npc", identity, null, entity.getUuid(), reply, null);
    }

    private boolean isVillage(QuestNpc npc) {
        var definition = npc.quest() == null ? null : quests.get(npc.quest());
        return definition != null && definition.village() != null;
    }

    boolean hasVillageProfiles(QuestDefinition quest) {
        return quest.village().roles().stream().allMatch(id -> npcs.getOrDefault(quest.entity(), List.of()).stream()
                .anyMatch(profile -> profile.id().equals(id) && quest.id().equals(profile.quest())));
    }

    private boolean eligible(ServerPlayerEntity player, Entity entity, QuestNpc npc) {
        if (!allowed(player, npc)) return false;
        if (!isVillage(npc)) return npc.matches(entity);
        var quest = quests.get(npc.quest());
        var village = QuestServer.villages(player.getServer());
        if (village == null || !village.matches(quest, npc, entity)) return false;
        var key = engine.key(player.getUuid(), quest.id());
        var run = ledger.run(key);
        if (run != null) return QuestEngine.compatible(run, quest) && run.origin != null
                && Objects.equals(run.origin.provider(), village.context(quest, entity));
        var result = ledger.result(key);
        if (result != null) {
            var completion = result.history().get(player.getUuid());
            if (completion != null && completion.origin() != null
                    && Objects.equals(completion.origin().provider(), village.context(quest, entity))) return true;
        }
        return startsQuest(quest, npc)
                && engine.offer(player.getUuid(), key, quest, QuestServer.context(player, null), false) == QuestEngine.Offer.AVAILABLE;
    }

    void villageMarkers(ServerPlayerEntity player) {
        if (!net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking.canSend(player, DialoguePackets.VillageMarkers.ID))
            return;
        var markers = new ArrayList<DialoguePackets.VillageMarker>();
        if (!player.isSpectator() && player.isAlive()) {
            var profiles = npcs.getOrDefault("minecraft:villager", List.of());
            for (var actor : player.getServerWorld().getEntitiesByClass(net.minecraft.entity.passive.VillagerEntity.class,
                    player.getBoundingBox().expand(30), entity -> entity.isAlive() && player.squaredDistanceTo(entity) <= 900)) {
                Boolean active = null;
                for (var npc : profiles) {
                    if (!isVillage(npc) || !eligible(player, actor, npc)) continue;
                    var quest = quests.get(npc.quest());
                    var key = engine.key(player.getUuid(), quest.id());
                    var run = ledger.run(key);
                    if (run == null && ledger.result(key) == null) active = false;
                    if (run != null) {
                        var node = quest.nodes().get(run.node);
                        if (!node.autoAdvance() && (speaksAt(quest, node, npc, actor) || node.dialogueEntries().containsKey(npc.id()))) {
                            active = true;
                            break;
                        }
                    }
                }
                if (active != null) {
                    markers.add(new DialoguePackets.VillageMarker(actor.getId(), active));
                    if (markers.size() == DialoguePackets.VillageMarkers.LIMIT) break;
                }
            }
        }
        net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking.send(player, new DialoguePackets.VillageMarkers(markers));
    }

    private boolean allowed(ServerPlayerEntity player, QuestNpc npc) {
        var run = npc.quest() == null ? null : ledger.run(engine.key(player.getUuid(), npc.quest()));
        return QuestEngine.meets(npc.requirements(), QuestServer.context(player, run));
    }

    void choose(ServerPlayerEntity player, DialoguePackets.Reply reply, Consumer<CustomPayload> send) {
        var session = sessions.get(player.getUuid());
        if (session == null || !session.id().equals(reply.session())) return;
        if (session.page() != reply.page()) return;
        var entity = live(player, session);
        if (entity == null) {
            close(player, send);
            return;
        }
        if (reply.index() < 0 || reply.index() >= session.answers().size()) return;
        var answer = session.answers().get(reply.index());
        if (!answer.option().enabled()) return;
        var npc = answer.npc();
        if (answer.action() == -6 && entity instanceof net.minecraft.entity.passive.VillagerEntity villager) {
            close(player, send);
            villager.interactMob(player, Hand.MAIN_HAND);
            return;
        }
        if (!eligible(player, entity, npc)) {
            close(player, send);
            return;
        }
        if (answer.action() == -5) {
            if (isVillage(npc)) {
                var definition = quests.get(npc.quest());
                var key = engine.key(player.getUuid(), definition.id());
                var old = ledger.run(key);
                if (engine.enterDialogue(key, definition, npc.id())) QuestServer.changed(player, key, old);
            }
            recordTalk(player, entity, npc, null);
            show(player, entity, npc, session, send, greet(player, entity, npc));
            return;
        }
        if (answer.action() == -2) {
            show(player, entity, npc, session, send, null, answer.ticket());
            return;
        }

        var quest = quests.get(npc.quest());
        if (answer.action() == -4) {
            var result = ledger.result(engine.key(player.getUuid(), quest.id()));
            var ending = result == null ? null : quest.journalEnding(result.ending());
            if (ending != null && ending.document() != null) {
                close(player, send);
                QuestScene.openDocument(player, ending.document().forPlayer(player));
            }
            return;
        }
        if (answer.action() <= LOBBY_CANCEL && answer.action() >= LOBBY_BACK) {
            chooseLobby(player, entity, npc, quest, session, answer, send);
            return;
        }
        if (answer.action() == PERSONAL_CLUE) {
            var key = engine.key(player.getUuid(), quest.id());
            var run = ledger.run(key);
            if (!QuestEngine.compatible(run, quest) || !run.node.equals(answer.node())) return;
            var node = quest.nodes().get(run.node);
            if (!speaksAt(quest, node, npc, entity)) return;
            var clue = answer.clue();
            if (engine.readClue(player.getUuid(), key, quest, answer.run(), answer.node(), clue)) {
                show(player, entity, npc, session, send, clue.line().text());
                refreshParticipants(player.getServer(), run.participants, player.getUuid(), quest.id(), null);
            }
            return;
        }
        if (answer.action() == -3) {
            if (!canAccept(player, entity, npc, quest, answer.ticket())
                    || (hasLobby(quest) ? !canOpenLobby(player, npc, quest)
                    : engine.offer(player.getUuid(), engine.key(player.getUuid(), quest.id()), quest,
                            QuestServer.context(player, null)) != QuestEngine.Offer.AVAILABLE)) {
                show(player, entity, npc, session, send, null);
            } else if (answer.node().equals("decline")) close(player, send);
            else {
                showPrologue(player, entity, npc, quest, session, send, answer.ticket(), answer.node(), null);
                awaitPresentation(player, session, answer.history());
            }
            return;
        }
        if (answer.action() == -1 && hasLobby(quest)) {
            if (startsQuest(quest, npc) && canOpenLobby(player, npc, quest)) {
                var parties = engine.parties();
                var result = parties.openLobby(player.getUuid(), quest, entity.getUuid(), entity.getWorld().getRegistryKey().getValue().toString(),
                        npc.id(), System.currentTimeMillis());
                if (result.equals("created")) {
                    var party = parties.of(player.getUuid());
                    lobbyChanged(player.getServer(), party, player.getUuid(), quest.id());
                    if (tryStartLobby(player, entity, npc, quest, party)) {
                        if (sessions.get(player.getUuid()) == session) show(player, entity, npc, session, send, null);
                        return;
                    }
                } else player.sendMessage(QuestServer.message("coop_" + result), true);
            }
            show(player, entity, npc, session, send, null);
            return;
        }
        if (quest.location() != null && QuestServer.location(player.getServer(), quest.id()) == null) {
            close(player, send);
            return;
        }
        var key = engine.key(player.getUuid(), quest.id());
        var old = ledger.run(key);
        if (answer.action() == -1 ? !startsQuest(quest, npc) || !key.equals(answer.offerKey())
                : old == null || !QuestEngine.compatible(old, quest)
                || !speaksAt(quest, quest.nodes().get(old.node), npc, entity)) {
            close(player, send);
            return;
        }
        var context = QuestServer.context(player, old);
        String reaction = null;
        String reading = null;
        if (answer.action() == -1) {
            if (!canAccept(player, entity, npc, quest, answer.ticket())) {
                QuestServer.activation(player, quest.id(), "Director rejected offer at confirmation");
                show(player, entity, npc.pool() == null ? npc : npc.topic(null), session, send, null);
                return;
            }
            var origin = QuestDirector.origin(entity);
            if (quest.village() != null) {
                var village = QuestServer.villages(player.getServer());
                var contextId = village == null ? null : village.context(quest, entity);
                if (contextId == null) {
                    close(player, send);
                    return;
                }
                origin = new QuestHistory.Origin(QuestDirectorRules.Source.VILLAGE, contextId);
                player.getServer().getOverworld().getPersistentStateManager().save();
            }
            var acceptedOrigin = origin;
            if (QuestAdventureLocations.existingOnly(quest)) {
                var adventure = QuestServer.adventure(player.getServer());
                var offer = engine.offer(player.getUuid(), key, quest, context);
                if (offer != QuestEngine.Offer.AVAILABLE) {
                    QuestServer.activation(player, quest.id(), "Confirmation rejected: " + offer);
                    show(player, entity, npc, session, send, null);
                } else if (!adventure.bindExisting(quest, player.getServerWorld(), entity.getBlockPos())) {
                    QuestServer.activation(player, quest.id(), "Existing location validation failed");
                    retryAcceptance(player, entity, npc, quest, session, send, answer, "activation_site");
                } else if (!engine.start(player.getUuid(), key, quest, context, origin)) {
                    QuestServer.activation(player, quest.id(), "Ledger refused to commit the quest instance");
                    retryAcceptance(player, entity, npc, quest, session, send, answer, "activation_save");
                } else {
                    if (entity instanceof StoryNpcEntity guide) adventure.bindGiver(quest, guide);
                    QuestServer.activation(player, quest.id(), "Committed start node " + quest.start());
                    close(player, send);
                    QuestServer.changed(player, key, null);
                    if (quest.prologue() != null) QuestServer.focus(player, quest.id());
                    else player.sendMessage(QuestServer.message("location_ready"), false);
                }
                return;
            }
            if (!quest.locations().isEmpty()) {
                var server = player.getServer();
                var adventure = QuestServer.adventure(server);
                var world = player.getServerWorld();
                close(player, send);
                player.sendMessage(QuestServer.message("location_survey"), false);
                adventure.accept(quest, world, entity.getBlockPos(),
                        () -> !player.isRemoved() && player.isAlive() && !player.isSpectator()
                                && player.getServerWorld() == world && entity.isAlive() && npc.matches(entity) && allowed(player, npc)
                                && player.squaredDistanceTo(entity) <= 64 && key.equals(engine.key(player.getUuid(), quest.id()))
                                && engine.offer(player.getUuid(), key, quest, QuestServer.context(player, null))
                                == QuestEngine.Offer.AVAILABLE,
                        installed -> {
                            if (player.isRemoved()) return;
                            if (installed && canAccept(player, entity, npc, quest, answer.ticket())
                                    && engine.start(player.getUuid(), key, quest, QuestServer.context(player, null), acceptedOrigin)) {
                                if (entity instanceof StoryNpcEntity guide) adventure.bindGiver(quest, guide);
                                QuestServer.changed(player, key, null);
                                QuestServer.activation(player, quest.id(), "Committed start node " + quest.start());
                                if (quest.prologue() != null) QuestServer.focus(player, quest.id());
                                player.sendMessage(QuestServer.message("location_ready"), false);
                            } else {
                                QuestServer.activation(player, quest.id(), "Prepared route or acceptance no longer valid");
                                player.sendMessage(QuestServer.message("location_failed"), false);
                            }
                        });
                return;
            }
            if (engine.start(player.getUuid(), key, quest, context, origin)) {
                QuestServer.activation(player, quest.id(), "Committed start node " + quest.start());
                QuestServer.changed(player, key, old);
                if (quest.village() != null) QuestServer.focus(player, quest.id());
                if (quest.prologue() != null) {
                    QuestServer.focus(player, quest.id());
                    close(player, send);
                    return;
                }
            } else QuestServer.activation(player, quest.id(), "Ledger did not commit the quest instance");
        } else if (QuestServer.flushContribution(player, key)) {
            old = ledger.run(key);
            int committed = -1;
            var vote = answer.vote();
            if (vote != null) {
                var result = engine.vote(player.getUuid(), key, quest, answer.run(), answer.node(),
                        vote.decision(), vote.option(), vote.tie(), QuestServer.context(player, old));
                committed = result.committedChoice();
                if (result.accepted() && committed < 0) {
                    var ballot = ledger.run(key).ballot;
                    boolean tie = !quest.nodes().get(old.node).unanimous() && ballot.finalists().size() > 1;
                    QuestServer.notifyMembers(player.getServer(), old, result.disagreement() ? QuestServer.message("coop_disagreement")
                            : tie ? QuestServer.message("vote_tie")
                            : QuestServer.message("vote_wait", ballot.votes().size(), ballot.electorate().size()));
                    if (tie || result.disagreement() || quest.nodes().get(old.node).unanimous())
                        refreshOtherVoters(player, old, quest.id());
                }
            } else if (engine.chooseDialogue(player, key, quest, answer.run(), answer.node(), answer.action())) {
                committed = answer.action();
            }
            if (committed < 0) {
                show(player, entity, npc, session, send, null);
                return;
            }
            var choice = quest.nodes().get(answer.node()).choices().get(committed);
            if (vote == null) reading = answer.history();
            if (vote != null) QuestServer.notifyMembers(player.getServer(), old,
                    QuestServer.message("vote_result", choice.label().text()));
            QuestServer.changed(player, key, old);
            if (vote != null) refreshOtherVoters(player, old, quest.id());
            if (choice.id() != null) recordTalk(player, entity, npc, choice.id());
            reaction = choice.emotion();
            var ending = choice.ending();
            if (ending != null) {
                react(entity, reaction == null && ending.failed() ? "disagree" : reaction);
                var body = ending.text().text();
                var result = ledger.result(key);
                if (result != null && (key.party() ? result.pending(player.getUuid()) : !result.delivered()))
                    body.append("\n\n").append(QuestServer.message("pending"));
                else if (ending.hasReward() && result != null && (!key.party() || result.payout().paid().contains(player.getUuid())))
                    body.append("\n\n").append(QuestRewards.message(result));
                var documents = new ArrayList<Answer>();
                endingDocument(player, npc, ending, documents);
                publish(player, session, npc.speaker(entity), quest.title().text(), body, documents, send);
                awaitPresentation(player, session, reading);
                return;
            }
            if (choice.close()) {
                close(player, send);
                return;
            }
        }
        show(player, entity, npc, session, send, null);
        react(entity, reaction);
        awaitPresentation(player, session, reading);
    }

    private void retryAcceptance(ServerPlayerEntity player, Entity entity, QuestNpc npc, QuestDefinition quest,
                                 Session session, Consumer<CustomPayload> send, Answer answer, String notice) {
        if (quest.prologue() != null && quest.prologue().pages().containsKey(answer.node()))
            showPrologue(player, entity, npc, quest, session, send, answer.ticket(), answer.node(), QuestServer.message(notice));
        else publish(player, session, npc.speaker(entity), quest.title().text(), QuestServer.message(notice), List.of(answer), send);
    }

    private void show(ServerPlayerEntity player, Entity entity, QuestNpc npc, Session session, Consumer<CustomPayload> send, Text greeting) {
        show(player, entity, npc, session, send, greeting, null);
    }

    private static void endingDocument(ServerPlayerEntity player, QuestNpc npc, QuestDefinition.Ending ending,
                                       List<Answer> answers) {
        if (ending.document() != null)
            answers.add(option(Text.literal(ending.document().forPlayer(player).title()), npc, null, null, -4, true));
    }

    private void showPrologue(ServerPlayerEntity player, Entity entity, QuestNpc npc, QuestDefinition quest,
                              Session session, Consumer<CustomPayload> send, QuestOfferRegistry.Offer ticket,
                              String pageId, Text greeting) {
        var page = quest.prologue().pages().get(pageId);
        var key = engine.key(player.getUuid(), quest.id());
        var answers = new ArrayList<Answer>();
        for (int index = 0; index < page.replies().size(); index++) {
            var reply = page.replies().get(index);
            boolean accept = reply.next().equals("accept");
            var answer = new Answer(new DialoguePackets.Option(reply.label().text(), true, false, reply.style()), npc, null,
                    accept ? pageId : reply.next(), accept ? -1 : -3, key, null, ticket);
            if (accept && hasLobby(quest)) answer = option(QuestServer.message("coop_begin"), npc, null, pageId, -1, true);
            answers.add(answer.withHistory(historyKey(quest.id(), null, "prologue/" + pageId, reply.id(), index)));
        }
        react(entity, page.emotion());
        publish(player, session, npc.speaker(entity), quest.title().text(), withGreeting(greeting, page.line().text()), answers, send);
    }

    private boolean canAccept(ServerPlayerEntity player, Entity entity, QuestNpc npc, QuestDefinition quest,
                              QuestOfferRegistry.Offer ticket) {
        if (!quest.director().enabled()) return true;
        if (director == null) return false;
        return npc.pool() != null ? director.accepts(player, entity, quest, npc, ticket)
                : director.fixed(player, entity, npc, quest, false).equals("READY");
    }

    private void show(ServerPlayerEntity player, Entity entity, QuestNpc npc, Session session,
                      Consumer<CustomPayload> send, Text greeting, QuestOfferRegistry.Offer ticket) {
        if (npc.quest() == null && npc.pool() != null && director != null) {
            var topics = director.topics(player, entity, npc, quest -> allowed(player, npc.topic(quest.id())));
            var menu = topics.stories().stream().map(topic -> {
                Text label = topic.quest().title().text();
                if (topic.offer() != null && topic.offer().manual()) label = QuestServer.message("director_repeat", label);
                return new Answer(new DialoguePackets.Option(label, true), npc.topic(topic.quest().id()),
                        null, null, -2, null, null, topic.offer());
            }).toList();
            var body = topics.preparing() ? QuestServer.message("location_survey") : menu.isEmpty()
                    ? npc.line() == null ? QuestServer.message("unavailable") : npc.line().text()
                    : QuestServer.message("topics");
            publish(player, session, npc.speaker(entity), Text.empty(), withGreeting(greeting, body), menu, send);
            return;
        }
        if (npc.quest() == null) {
            publish(player, session, npc.speaker(entity), Text.empty(), withGreeting(greeting, npc.line() == null ? QuestServer.message("unavailable") : npc.line().text()), List.of(), send);
            return;
        }

        var quest = quests.get(npc.quest());
        var key = engine.key(player.getUuid(), quest.id());
        var run = ledger.run(key);
        var adventure = QuestServer.adventure(player.getServer());
        if (run == null && hasLobby(quest) && startsQuest(quest, npc)
                && showLobby(player, entity, npc, quest, session, send, greeting)) return;
        if (QuestEngine.compatible(run, quest) && startsQuest(quest, npc) && QuestAdventureLocations.existingOnly(quest)
                && !adventure.hasScene(quest.id())) {
            if (!adventure.bindExisting(quest, player.getServerWorld(), entity.getBlockPos())) {
                publish(player, session, npc.speaker(entity), quest.title().text(), QuestServer.message("activation_site"), List.of(), send);
                return;
            }
            if (entity instanceof StoryNpcEntity guide) adventure.bindGiver(quest, guide);
            QuestInteractions.sync(player);
        }
        if (run == null && !startsQuest(quest, npc) && quest.village() == null) {
            var line = npc.line() == null ? QuestServer.message("unavailable") : npc.line().text();
            publish(player, session, npc.speaker(entity), Text.empty(), withGreeting(greeting, line), List.of(), send);
            return;
        }
        var context = QuestServer.context(player, run);
        var answers = new ArrayList<Answer>();
        var offer = (!QuestServer.adventure(player.getServer()).available(quest)
                || quest.location() != null && QuestServer.location(player.getServer(), quest.id()) == null)
                ? QuestEngine.Offer.UNAVAILABLE : engine.offer(player.getUuid(), key, quest, context);
        Text body = switch (offer) {
            case AVAILABLE -> {
                if (quest.director().enabled()) {
                    if (npc.pool() == null && director != null) {
                        var state = director.fixed(player, entity, npc, quest, true);
                        if (state.equals("PREPARING")) yield QuestServer.message("location_survey");
                        if (!state.equals("READY")) yield QuestServer.message("unavailable");
                    } else if (!canAccept(player, entity, npc, quest, ticket)) {
                        yield QuestServer.message("unavailable");
                    }
                }
                var status = QuestServer.adventure(player.getServer()).status(quest, player.getServerWorld(), entity.getBlockPos());
                if (status == QuestAdventureLocations.Status.PREPARING) {
                    schedule(player, entity, npc, quest);
                    yield QuestServer.message("location_survey");
                }
                if (status == QuestAdventureLocations.Status.TEMPORARILY_UNAVAILABLE
                        || status == QuestAdventureLocations.Status.BLOCKED_REQUIRES_OPERATOR)
                    yield QuestServer.message("unavailable");
                if (quest.prologue() != null) {
                    showPrologue(player, entity, npc, quest, session, send, ticket, quest.prologue().start(), greeting);
                    yield null;
                }
                answers.add(new Answer(new DialoguePackets.Option(QuestServer.message("accept"), true),
                        npc, null, null, -1, key, null, ticket));
                yield quest.description().text();
            }
            case ACTIVE -> {
                var node = quest.nodes().get(run.node);
                boolean speaker = speaksAt(quest, node, npc, entity);
                if (speaker && greeting == null) react(entity, node.emotion());
                var witness = talk(entity, npc, null);
                var account = node.objectives().stream()
                        .filter(objective -> objective.line() != null && objective.matches().test(witness))
                        .map(QuestDefinition.Objective::line).findFirst().orElse(null);
                var line = account != null ? account.text() : speaker ? node.line().text()
                        : QuestServer.message("continue_with", speakerName(quest, node)).copy();
                if (speaker && quest.prologue() != null && node.hud() != null)
                    line = line.copy().append("\n\n").append(QuestObjective.of(node, run, context).text());
                if (node.hud() == null && node.hint() != null) line.append("\n\n").append(node.hint().text());
                for (int i = 0; node.hud() == null && i < run.progress.length; i++) {
                    var objective = node.objectives().get(i);
                    line.append("\n\n").append(QuestServer.message("objective", objective.label().text(), QuestEngine.progress(run, node, i), objective.count()));
                }
                if (speaker) {
                    for (var clue : node.personalClues()) {
                        if (!QuestEngine.hasActivity(run, player.getUuid(), "slot/" + clue.slot())) continue;
                        boolean known = QuestEngine.hasActivity(run, player.getUuid(), QuestEngine.clueKey(run.node, clue));
                        var label = known ? QuestServer.message("coop_reread", clue.label().text()) : clue.label().text();
                        answers.add(Answer.personal(new DialoguePackets.Option(label, true, known, DialoguePackets.Style.OPTIONAL),
                                npc, run, clue));
                    }
                    if (!node.personalClues().isEmpty()) {
                        line.append("\n\n").append(QuestServer.message("coop_clues",
                                QuestEngine.cluesRead(run, node), node.personalClues().size()));
                    }
                }
                if (speaker && node.voteId() != null) {
                    if (QuestEngine.ready(run, node))
                        showBallot(player, key, quest, run, node, npc, context, line, answers);
                    yield line;
                }
                var itemPlan = QuestItems.plan(player, node.items());
                if (speaker && !node.items().isEmpty()) appendItems(line, node, itemPlan);
                boolean canChoose = engine.leader(player.getUuid(), key);
                if (speaker && !canChoose) line.append("\n\n").append(QuestServer.message("party_leader_only"));
                boolean ready = canChoose && QuestEngine.ready(run, node);
                for (int i = 0; speaker && !node.autoAdvance() && i < node.choices().size(); i++) {
                    var choice = node.choices().get(i);
                    boolean enabled = ready && QuestEngine.choiceEnabled(run, i, choice, context, itemPlan);
                    if (choice.itemStatus() != null && choice.itemStatus() != itemPlan.status()) continue;
                    if (enabled || !canChoose || node.showUnavailable() || npc.showUnavailable())
                        answers.add(new Answer(new DialoguePackets.Option(choice.label().text(), enabled, false, choice.style()),
                                npc, run.instance, run.node, i, null, null)
                                .withHistory(historyKey(quest.id(), run.instance, run.node, choice.id(), i)));
                }
                yield line;
            }
            case FINISHED, PENDING_REWARD -> {
                var result = ledger.result(key);
                var ending = startsQuest(quest, npc) || quest.village() != null ? quest.journalEnding(result.ending()) : null;
                if (ending == null) yield offer == QuestEngine.Offer.FINISHED
                        ? QuestServer.message("finished", result.ending()) : QuestServer.message("pending");
                endingDocument(player, npc, ending, answers);
                var epilogue = ending.text().text();
                if (offer == QuestEngine.Offer.PENDING_REWARD)
                    epilogue.append("\n\n").append(QuestServer.message("pending"));
                yield epilogue;
            }
            case PAUSED -> QuestServer.message(run.quorumPause || !run.paused ? "party_quorum_paused" : "paused_hint", quest.id());
            case NO_PARTY -> QuestServer.message("party_no_party");
            case LEADER_ONLY -> QuestServer.message("party_leader_only");
            case PARTY_SIZE -> QuestServer.message("party_size", quest.party().minPlayers(), quest.party().maxPlayers());
            case PARTY_OFFLINE -> QuestServer.message("party_offline");
            case PARTY_ACTIVE -> QuestServer.message("party_active");
            case PARTY_NOT_ENROLLED -> QuestServer.message("party_not_enrolled");
            case BUSY -> QuestServer.message("busy");
            case REQUIREMENTS -> QuestServer.message("requirements");
            case CHANGED -> QuestServer.message("changed");
            case LIMIT -> QuestServer.message("limit");
            case UNAVAILABLE -> QuestServer.message("unavailable");
        };
        if (body != null) publish(player, session, npc.speaker(entity), quest.title().text(), withGreeting(greeting, body), answers, send);
    }

    private static boolean hasLobby(QuestDefinition quest) {
        return quest != null && quest.party() != null && quest.party().lobby() != null;
    }

    private boolean canEnroll(ServerPlayerEntity player, QuestDefinition quest) {
        return player.isAlive() && !player.isRemoved() && !player.isSpectator()
                && !com.witchersbestiary.fist.DuelSessions.occupied(player)
                && engine.canEnroll(player.getUuid(), quest, QuestServer.context(player, null));
    }

    private boolean canOpenLobby(ServerPlayerEntity player, QuestNpc npc, QuestDefinition quest) {
        var parties = engine.parties();
        if (parties == null || !parties.writable() || !allowed(player, npc) || !canEnroll(player, quest)) return false;
        var party = parties.of(player.getUuid());
        if (party == null) return true;
        var key = engine.key(player.getUuid(), quest.id());
        var result = ledger.result(key);
        return party.leader().equals(player.getUuid()) && !parties.active(party)
                && parties.lobby(party) == null && party.members().size() <= quest.party().maxPlayers()
                && (result == null || quest.repeatable() && result.delivered());
    }

    private static boolean atLobby(QuestParties.Lobby lobby, QuestDefinition quest, QuestNpc npc, Entity entity) {
        return lobby != null && lobby.quest().equals(quest.id()) && lobby.fingerprint().equals(quest.fingerprint())
                && lobby.npc().equals(entity.getUuid()) && lobby.profile().equals(npc.id())
                && lobby.dimension().equals(entity.getWorld().getRegistryKey().getValue().toString());
    }

    private boolean showLobby(ServerPlayerEntity player, Entity entity, QuestNpc npc, QuestDefinition quest,
                              Session session, Consumer<CustomPayload> send, Text greeting) {
        var parties = engine.parties();
        if (parties == null) return false;
        var actor = player.getUuid();
        var party = parties.of(actor);
        var lobby = parties.lobby(party);
        var policy = quest.party().lobby();
        var answers = new ArrayList<Answer>();
        Text body;
        if (atLobby(lobby, quest, npc, entity)) {
            int size = party.members().size();
            var consent = parties.consent(lobby);
            boolean fullEnough = size >= quest.party().minPlayers();
            boolean leader = party.leader().equals(actor);
            body = (fullEnough ? QuestServer.message("coop_members", size, quest.party().maxPlayers())
                    : QuestServer.message("coop_waiting", size, quest.party().minPlayers())).copy()
                    .append("\n").append(QuestServer.message("coop_ready_count", consent.count(), size));
            if (!party.members().stream().allMatch(engine::actorOnline))
                body = body.copy().append("\n").append(QuestServer.message("party_offline"));
            if (fullEnough) {
                if (consent.has(actor) && policy.requireReady())
                    answers.add(lobbyOption("coop_unready", npc, party, LOBBY_UNREADY, true));
                else answers.add(lobbyOption(policy.requireReady() ? "coop_ready" : "coop_start",
                        npc, party, LOBBY_READY, canEnroll(player, quest)));
                if (policy.requireReady() && consent.all(party.members(), quest.party().minPlayers()))
                    answers.add(lobbyOption("coop_retry", npc, party, LOBBY_READY, !preparingLobbies.contains(lobby.id())));
            }
            if (leader && size < quest.party().maxPlayers()) {
                if (policy.allowInvites()) answers.add(lobbyOption("coop_invite", npc, party, LOBBY_INVITE_MENU, true));
                if (policy.allowNpcJoin()) answers.add(lobbyOption(lobby.open() ? "coop_private" : "coop_public",
                        npc, party, LOBBY_PUBLIC, true));
            }
            if (leader) answers.add(lobbyOption("coop_cancel", npc, party, LOBBY_CANCEL, true));
        } else {
            if (party == null && policy.allowNpcJoin() && canEnroll(player, quest)) {
                for (var candidate : parties.all().stream().sorted(Comparator.comparingLong(QuestParties.Party::created)).toList()) {
                    var waiting = parties.lobby(candidate);
                    if (!atLobby(waiting, quest, npc, entity) || !waiting.open()
                            || candidate.members().size() >= quest.party().maxPlayers()) continue;
                    var host = player.getServer().getPlayerManager().getPlayer(candidate.leader());
                    var name = host == null ? Text.literal(candidate.leader().toString().substring(0, 8)) : host.getName();
                    answers.add(option(QuestServer.message("coop_join", name), npc, waiting.id(),
                            candidate.id().toString(), LOBBY_JOIN, true));
                    if (answers.size() >= MAX_OPTIONS - 1) break;
                }
            }
            if (canOpenLobby(player, npc, quest)) {
                if (quest.prologue() != null) {
                    if (answers.isEmpty()) {
                        showPrologue(player, entity, npc, quest, session, send, null, quest.prologue().start(), greeting);
                        return true;
                    }
                    answers.add(option(QuestServer.message("coop_read_offer"), npc, null,
                            quest.prologue().start(), -3, true));
                } else answers.add(option(QuestServer.message("coop_begin"), npc, null, null, -1, true));
            }
            if (answers.isEmpty()) return false;
            body = quest.description().text();
        }
        publish(player, session, npc.speaker(entity), quest.title().text(), withGreeting(greeting, body), answers, send);
        return true;
    }

    private static Answer lobbyOption(String key, QuestNpc npc, QuestParties.Party party, int action, boolean enabled) {
        return option(QuestServer.message(key), npc, party.lobby().id(), party.id().toString(), action, enabled);
    }

    private void chooseLobby(ServerPlayerEntity player, Entity entity, QuestNpc npc, QuestDefinition quest,
                             Session session, Answer answer, Consumer<CustomPayload> send) {
        var parties = engine.parties();
        var actor = player.getUuid();
        var party = answer.action() == LOBBY_JOIN ? parties.byId(UUID.fromString(answer.node())) : parties.of(actor);
        var lobby = parties.lobby(party);
        if (!atLobby(lobby, quest, npc, entity) || !lobby.id().equals(answer.run())) {
            show(player, entity, npc, session, send, null);
            return;
        }
        var policy = quest.party().lobby();
        String result = null;
        switch (answer.action()) {
            case LOBBY_JOIN -> {
                if (policy.allowNpcJoin() && lobby.open() && canEnroll(player, quest)
                        && party.members().size() < quest.party().maxPlayers()) {
                    result = parties.respondToLobby(party, quest, actor, true, System.currentTimeMillis());
                    party = parties.byId(party.id());
                }
            }
            case LOBBY_READY -> {
                if (canEnroll(player, quest) && party.members().size() >= quest.party().minPlayers()) {
                    parties.consent(lobby).set(actor, true);
                    if (tryStartLobby(player, entity, npc, quest, party)) {
                        if (sessions.get(player.getUuid()) == session) show(player, entity, npc, session, send, null);
                        return;
                    }
                }
            }
            case LOBBY_UNREADY -> parties.consent(lobby).set(actor, false);
            case LOBBY_PUBLIC, LOBBY_CANCEL, LOBBY_INVITE_MENU, LOBBY_INVITE -> {
                if (!party.leader().equals(actor)) return;
                if (answer.action() == LOBBY_CANCEL) result = parties.cancelLobby(party);
                else if (answer.action() == LOBBY_PUBLIC && policy.allowNpcJoin()) result = parties.toggleLobby(party);
                else if (policy.allowInvites() && party.members().size() < quest.party().maxPlayers()) {
                    if (answer.action() == LOBBY_INVITE_MENU) {
                        showInviteTargets(player, entity, npc, quest, session, party, send);
                        return;
                    }
                    if (answer.action() == LOBBY_INVITE) {
                        var target = player.getServer().getPlayerManager().getPlayer(UUID.fromString(answer.node()));
                        if (target != null && canEnroll(target, quest) && allowed(target, npc)) {
                            result = parties.inviteToLobby(party, quest, target.getUuid(), System.currentTimeMillis());
                            if (result.equals("invited")) sendInvite(player, target, quest, lobby);
                        }
                    }
                }
            }
            default -> { }
        }
        if (result != null) player.sendMessage(QuestServer.message("coop_" + result), true);
        if (answer.action() == LOBBY_JOIN && "joined".equals(result) && !policy.requireReady()
                && tryStartLobby(player, entity, npc, quest, party)) {
            if (sessions.get(actor) == session) show(player, entity, npc, session, send, null);
            return;
        }
        lobbyChanged(player.getServer(), party, actor, quest.id());
        show(player, entity, npc, session, send, null);
    }

    private void showInviteTargets(ServerPlayerEntity player, Entity entity, QuestNpc npc, QuestDefinition quest,
                                   Session session, QuestParties.Party party, Consumer<CustomPayload> send) {
        long now = System.currentTimeMillis();
        var answers = new ArrayList<Answer>();
        for (var target : player.getServer().getPlayerManager().getPlayerList()) {
            var id = target.getUuid();
            if (engine.parties().of(id) == null && canEnroll(target, quest) && allowed(target, npc)
                    && party.invitations().getOrDefault(id, 0L) <= now)
                answers.add(option(target.getName(), npc, party.lobby().id(), id.toString(), LOBBY_INVITE, true));
            if (answers.size() >= MAX_OPTIONS - 1) break;
        }
        answers.add(lobbyOption("coop_back", npc, party, LOBBY_BACK, true));
        publish(player, session, npc.speaker(entity), quest.title().text(), QuestServer.message("coop_pick_player"), answers, send);
    }

    private static void sendInvite(ServerPlayerEntity host, ServerPlayerEntity target, QuestDefinition quest,
                                   QuestParties.Lobby lobby) {
        String command = "/wbparty invitation " + lobby.id();
        var accept = QuestServer.message("coop_invite_accept").copy().styled(style -> style.withColor(net.minecraft.util.Formatting.GREEN)
                .withClickEvent(new net.minecraft.text.ClickEvent(net.minecraft.text.ClickEvent.Action.RUN_COMMAND, command + " accept")));
        var decline = QuestServer.message("coop_invite_decline").copy().styled(style -> style.withColor(net.minecraft.util.Formatting.GRAY)
                .withClickEvent(new net.minecraft.text.ClickEvent(net.minecraft.text.ClickEvent.Action.RUN_COMMAND, command + " decline")));
        target.sendMessage(QuestServer.message("coop_invitation", host.getName(), quest.title().text())
                .copy().append(" ").append(accept).append("  ").append(decline));
    }

    String answerInvitation(ServerPlayerEntity player, UUID invitation, boolean accept) {
        var parties = engine.parties();
        long now = System.currentTimeMillis();
        var actor = player.getUuid();
        for (var party : parties.all()) {
            var lobby = parties.lobby(party);
            if (lobby == null || !lobby.id().equals(invitation)
                    || party.invitations().getOrDefault(actor, 0L) <= now) continue;
            var quest = quests.get(lobby.quest());
            var npc = quest == null ? null : npcs.getOrDefault(quest.entity(), List.of()).stream()
                    .filter(profile -> profile.id().equals(lobby.profile()) && profile.offers(quest)).findFirst().orElse(null);
            if (accept && (!hasLobby(quest) || !quest.fingerprint().equals(lobby.fingerprint())
                    || !quest.party().lobby().allowInvites() || party.members().size() >= quest.party().maxPlayers()
                    || npc == null || !allowed(player, npc) || !canEnroll(player, quest))) return "unavailable";
            var result = parties.respondToLobby(party, quest, actor, accept, now);
            if (result.equals("joined")) lobbyChanged(player.getServer(), parties.byId(party.id()), actor, lobby.quest());
            return result;
        }
        return "invite_expired";
    }

    void lobbyPresenceChanged(MinecraftServer server, UUID actor) {
        var parties = engine.parties();
        var party = parties.of(actor);
        var lobby = parties.lobby(party);
        if (lobby != null) lobbyChanged(server, party, actor, lobby.quest());
    }

    private void lobbyChanged(MinecraftServer server, QuestParties.Party party, UUID actor, String quest) {
        for (var id : party.members()) {
            if (id.equals(actor)) continue;
            var player = server.getPlayerManager().getPlayer(id);
            if (player != null) player.sendMessage(QuestServer.message("coop_updated"), true);
        }
        refreshParticipants(server, party.members(), actor, quest, party.lobby() == null ? null : party.lobby().id());
    }

    private void refreshParticipants(MinecraftServer server, Set<UUID> members, UUID actor, String quest, UUID lobby) {
        for (var id : members) {
            if (id.equals(actor)) continue;
            var current = sessions.get(id);
            if (current == null) continue;
            var answer = current.answers().stream().filter(item -> quest.equals(item.npc().quest())
                    && (lobby == null ? item.action() == PERSONAL_CLUE || item.vote() != null
                            : lobby.equals(item.run()))).findFirst().orElse(null);
            var player = server.getPlayerManager().getPlayer(id);
            var entity = player == null ? null : live(player, current);
            if (answer != null && entity != null)
                show(player, entity, answer.npc(), current, payload -> QuestServer.send(player, payload), null);
        }
    }

    private boolean tryStartLobby(ServerPlayerEntity trigger, Entity entity, QuestNpc npc, QuestDefinition quest,
                                  QuestParties.Party party) {
        var parties = engine.parties();
        var lobby = parties.lobby(party);
        if (lobby == null || preparingLobbies.contains(lobby.id())) return false;
        var server = trigger.getServer();
        var key = new QuestLedger.Key(party.id(), quest.id(), true);
        var manager = server.getPlayerManager();
        var leader = manager.getPlayer(party.leader());
        if (leader == null) return false;
        java.util.function.BooleanSupplier valid = () -> {
            var current = parties.byId(party.id());
            var waiting = parties.lobby(current);
            if (!atLobby(waiting, quest, npc, entity) || !waiting.id().equals(lobby.id())
                    || !current.members().equals(party.members()) || !near(trigger, entity)
                    || !trigger.equals(manager.getPlayer(trigger.getUuid()))) return false;
            if (quest.party().lobby().requireReady()
                    && !parties.consent(waiting).all(current.members(), quest.party().minPlayers())) return false;
            for (var id : current.members()) {
                var player = manager.getPlayer(id);
                if (player == null || !allowed(player, npc) || !canEnroll(player, quest)) return false;
            }
            return leader.equals(manager.getPlayer(leader.getUuid()))
                    && engine.offer(leader.getUuid(), key, quest, QuestServer.context(leader, null)) == QuestEngine.Offer.AVAILABLE;
        };
        if (!valid.getAsBoolean()) return false;
        var adventure = QuestServer.adventure(server);
        if (!adventure.available(quest) || quest.location() != null && QuestServer.location(server, quest.id()) == null) {
            trigger.sendMessage(QuestServer.message("activation_site"), true);
            return false;
        }
        java.util.function.BooleanSupplier commit = () -> {
            if (!valid.getAsBoolean() || !engine.start(leader.getUuid(), key, quest,
                    QuestServer.context(leader, null), QuestDirector.origin(entity))) return false;
            if (entity instanceof StoryNpcEntity guide && !quest.locations().isEmpty()) adventure.bindGiver(quest, guide);
            parties.closeLobby(parties.byId(party.id()));
            QuestServer.changed(leader, key, null);
            for (var id : party.members()) {
                var member = manager.getPlayer(id);
                if (member != null) {
                    QuestServer.focus(member, quest.id());
                    member.sendMessage(QuestServer.message("coop_started"), true);
                }
            }
            refreshParticipants(server, party.members(), null, quest.id(), lobby.id());
            return true;
        };
        if (QuestAdventureLocations.existingOnly(quest)) {
            if (!adventure.bindExisting(quest, trigger.getServerWorld(), entity.getBlockPos())) {
                trigger.sendMessage(QuestServer.message("activation_site"), true);
                return false;
            }
        } else if (!quest.locations().isEmpty()) {
            preparingLobbies.add(lobby.id());
            adventure.accept(quest, trigger.getServerWorld(), entity.getBlockPos(), valid, installed -> {
                preparingLobbies.remove(lobby.id());
                if (!(installed && commit.getAsBoolean()) && !trigger.isRemoved())
                    trigger.sendMessage(QuestServer.message("location_failed"), true);
            });
            return false;
        }
        return commit.getAsBoolean();
    }

    private void showBallot(ServerPlayerEntity player, QuestLedger.Key key, QuestDefinition quest, QuestLedger.Run run,
                            QuestDefinition.Node node, QuestNpc npc, QuestTypes.Context context,
                            net.minecraft.text.MutableText line, List<Answer> answers) {
        var manager = player.getServer().getPlayerManager();
        var ballot = engine.openBallot(player.getUuid(), key, quest, id -> {
            var member = manager.getPlayer(id);
            return member == null ? null : QuestServer.context(member, run);
        });
        if (ballot == null) {
            line.append("\n\n").append(QuestServer.message("vote_unavailable"));
            return;
        }
        var actor = player.getUuid();
        var finalists = node.unanimous() ? Set.<String>of() : ballot.finalists();
        boolean tie = finalists.size() > 1;
        var voted = ballot.votes().get(actor);
        line.append("\n\n").append(QuestServer.message("vote_wait", ballot.votes().size(), ballot.electorate().size()));
        if (tie) line.append("\n").append(QuestServer.message("vote_tie"));
        for (int i = 0; i < node.choices().size(); i++) {
            var choice = node.choices().get(i);
            var label = choice.label().text();
            if (choice.id().equals(voted)) line.append("\n").append(QuestServer.message("vote_own", label));
            boolean enabled = tie ? engine.leader(actor, key) && finalists.contains(choice.id())
                    : voted == null && ballot.options().contains(choice.id()) && QuestEngine.meets(choice.conditions(), context);
            if (tie && enabled) label = QuestServer.message("vote_break", label).copy();
            answers.add(new Answer(new DialoguePackets.Option(label, enabled, false, choice.style()), npc, run.instance, run.node, i,
                    null, new VoteOption(ballot.id(), choice.id(), tie)));
        }
    }

    private void refreshOtherVoters(ServerPlayerEntity actor, QuestLedger.Run run, String quest) {
        for (var id : run.participants) {
            if (id.equals(actor.getUuid())) continue;
            var current = sessions.get(id);
            if (current == null || current.answers().isEmpty()) continue;
            var answer = current.answers().stream().filter(item -> item.vote() != null
                    && quest.equals(item.npc().quest()) && run.instance.equals(item.run())).findFirst().orElse(null);
            if (answer == null) continue;
            var player = actor.getServer().getPlayerManager().getPlayer(id);
            var entity = player == null ? null : live(player, current);
            if (entity != null) show(player, entity, answer.npc(), current, payload -> QuestServer.send(player, payload), null);
        }
    }

    private static boolean startsQuest(QuestDefinition quest, QuestNpc npc) {
        // Quests authored before speaker routing may be offered by several profiles.
        return quest.nodes().values().stream().noneMatch(node -> node.speaker() != null)
                || quest.entity().equals(npc.entity()) && quest.tag().equals(npc.tag());
    }

    private static boolean speaksAt(QuestDefinition quest, QuestDefinition.Node node, QuestNpc npc, Entity entity) {
        if (!(node.speaker() == null ? startsQuest(quest, npc) : node.speaker().equals(npc.id()))) return false;
        if (node.speakerSite() == null) return true;
        var site = node.speakerSite().resolve(entity.getServer());
        return site != null && site.dimension().equals(QuestAdventureLocations.dimension(entity.getWorld()))
                && site.pos().isWithinDistance(entity.getBlockPos(), 8);
    }

    private Text speakerName(QuestDefinition quest, QuestDefinition.Node node) {
        return npcs.values().stream().flatMap(List::stream)
                .filter(profile -> profile.offers(quest) && (node.speaker() == null
                        ? startsQuest(quest, profile) : node.speaker().equals(profile.id())))
                .map(QuestNpc::name).filter(Objects::nonNull).findFirst().map(QuestText::text)
                .orElseGet(() -> Text.literal(node.speaker() == null ? quest.tag() : node.speaker()));
    }

    private static void appendItems(net.minecraft.text.MutableText line, QuestDefinition.Node node, QuestItems.Plan plan) {
        line.append("\n\n").append(QuestServer.message("item_status_" + plan.status().name().toLowerCase(Locale.ROOT)));
        for (var row : plan.lines(node.items())) line.append("\n").append(row);
    }

    private static Text withGreeting(Text greeting, Text body) {
        return greeting == null ? body : Text.empty().append(greeting).append("\n\n").append(body);
    }

    private static Answer option(Text text, QuestNpc npc, UUID run, String node, int action, boolean enabled) {
        return new Answer(new DialoguePackets.Option(text, enabled), npc, run, node, action, null, null);
    }

    private void publish(ServerPlayerEntity player, Session session, Text speaker, Text title, Text body,
                         List<Answer> answers, Consumer<CustomPayload> send) {
        var saved = player.getAttached(READ);
        var seen = saved == null ? Set.<String>of() : new HashSet<>(saved);
        var view = new DialoguePackets.View(session.id(), session.page() + 1, speaker, title, body,
                answers.stream().map(answer -> new DialoguePackets.Option(answer.option().text(),
                        answer.option().enabled(), answer.option().read() || answer.history() != null && seen.contains(answer.history()), answer.option().style())).toList(), session.actor().getId(), session.npc());
        sessions.put(player.getUuid(), new Session(session.id(), view.page(), session.actor(),
                session.opened(), List.copyOf(answers)));
        send.accept(view);
    }

    static String historyKey(String quest, UUID run, String node, String option, int index) {
        String key = quest + "\n" + run + "\n" + node + "\n" + (option == null ? "#" + index : option);
        return UUID.nameUUIDFromBytes(key.getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
    }

    private void awaitPresentation(ServerPlayerEntity player, Session previous, String reading) {
        if (reading == null) return;
        var current = sessions.get(player.getUuid());
        if (current == null || !current.id().equals(previous.id()) || current.page() != previous.page() + 1) return;
        sessions.put(player.getUuid(), new Session(current.id(), current.page(), current.actor(),
                current.opened(), current.answers(), reading));
    }

    void presented(ServerPlayerEntity player, DialoguePackets.Presented presented) {
        var session = sessions.get(player.getUuid());
        if (session == null || session.pendingRead() == null || session.page() != presented.page()
                || !session.id().equals(presented.session()) || live(player, session) == null) return;
        sessions.put(player.getUuid(), new Session(session.id(), session.page(), session.actor(),
                session.opened(), session.answers()));
        var saved = player.getAttached(READ);
        var next = saved == null ? new ArrayList<String>() : new ArrayList<>(saved);
        if (next.remove(session.pendingRead()) && saved.getLast().equals(session.pendingRead())) return;
        if (next.size() >= 4096) next.removeFirst();
        next.add(session.pendingRead());
        player.setAttached(READ, List.copyOf(next));
    }

    void cancel(UUID player, UUID session, MinecraftServer server) {
        var active = sessions.get(player);
        if (active != null && active.id().equals(session)) disconnect(player, server);
    }

    void disconnect(UUID player, MinecraftServer server) {
        var session = sessions.remove(player);
        if (session != null) detach(player, session);
    }

    private static void detach(UUID player, Session session) {
        QuestConversations.end(session.actor(), player);
    }

    void close(ServerPlayerEntity player, Consumer<CustomPayload> send) {
        var session = sessions.get(player.getUuid());
        disconnect(player.getUuid(), player.getServer());
        if (session != null) send.accept(new DialoguePackets.Close(session.id()));
    }

    void prune(MinecraftServer server) {
        var iterator = sessions.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            var player = server.getPlayerManager().getPlayer(entry.getKey());
            if (player == null || live(player, entry.getValue()) == null) {
                if (player != null) QuestServer.send(player, new DialoguePackets.Close(entry.getValue().id()));
                detach(entry.getKey(), entry.getValue());
                iterator.remove();
            }
        }
    }

    private static Entity live(ServerPlayerEntity player, Session session) {
        var actor = session.actor();
        return System.nanoTime() - session.opened() <= LIFE && near(player, actor)
                && player.getServerWorld().getEntity(session.npc()) == actor
                && QuestConversations.active(actor, player) ? actor : null;
    }

    static boolean near(ServerPlayerEntity player, Entity entity) {
        return player.isAlive() && !player.isSpectator() && entity.isAlive()
                && player.getWorld() == entity.getWorld() && player.squaredDistanceTo(entity) <= 36 && player.canSee(entity);
    }
}
