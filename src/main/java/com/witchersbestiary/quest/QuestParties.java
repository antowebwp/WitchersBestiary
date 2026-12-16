package com.witchersbestiary.quest;

import com.witchersbestiary.session.ParticipantConsent;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import net.minecraft.nbt.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.WorldSavePath;

/** Server-thread party registry. Each membership change is durable before it becomes visible. */
final class QuestParties {
    static final int MAX_MEMBERS = 4;
    static final long INVITE_MILLIS = 120_000;
    private static final int MAX_INVITES = 16;

    record Membership(UUID player, long at, boolean joined) {}
    record Lobby(UUID id, String quest, String fingerprint, UUID npc, String dimension,
                 String profile, boolean open, long previousResult, boolean temporary) {}

    record Party(UUID id, UUID leader, Set<UUID> members, Map<UUID, Long> invitations,
                 long created, List<Membership> history, Lobby lobby) {
        Party(UUID id, UUID leader, Set<UUID> members, Map<UUID, Long> invitations,
              long created, List<Membership> history) {
            this(id, leader, members, invitations, created, history, null);
        }

        Party withLobby(Lobby value, Map<UUID, Long> invites) {
            return new Party(id, leader, members, invites, created, history, value);
        }

        Party {
            members = Set.copyOf(members);
            invitations = Map.copyOf(invitations);
            history = List.copyOf(history);
        }

        QuestLedger.Owner owner() { return new QuestLedger.Owner(id, true); }
    }

    private final Path file;
    private final QuestLedger ledger;
    private final Map<UUID, Party> parties = new HashMap<>();
    private final Map<UUID, Party> members = new HashMap<>();
    private final Map<UUID, ParticipantConsent> confirmations = new HashMap<>();
    private boolean readable = true;
    private java.util.function.Predicate<Party> canRecruit = party -> false;

    void allowRecruitment(java.util.function.Predicate<Party> gate) { canRecruit = gate; }

    private boolean isEnrolled(Party party, UUID actor) {
        return ledger.active(party.owner()).values().stream().anyMatch(run -> run.participants.contains(actor));
    }

    QuestParties(MinecraftServer server, QuestLedger ledger) {
        this(server.getSavePath(WorldSavePath.ROOT).resolve("witchersbestiary-parties.dat"), ledger);
    }

    QuestParties(Path file, QuestLedger ledger) {
        this.file = file;
        this.ledger = ledger;
        try {
            if (Files.notExists(file)) return;
            var root = NbtIo.readCompressed(file, NbtSizeTracker.of(64 * 1024 * 1024));
            if (root.getInt("Version") != 1 || !root.contains("Parties", NbtElement.LIST_TYPE))
                throw new IllegalArgumentException("Unsupported party save");
            for (var tag : root.getList("Parties", NbtElement.COMPOUND_TYPE)) {
                var row = (NbtCompound) tag;
                var membership = QuestLedger.ids(row, "Members");
                var invitations = new HashMap<UUID, Long>();
                var invite = row.getCompound("Invitations");
                invite.getKeys().forEach(id -> invitations.put(UUID.fromString(id), invite.getLong(id)));
                var history = new ArrayList<Membership>();
                for (var entry : row.getList("History", NbtElement.COMPOUND_TYPE)) {
                    var change = (NbtCompound) entry;
                    history.add(new Membership(change.getUuid("Player"), change.getLong("At"), change.getBoolean("Joined")));
                }
                var party = new Party(row.getUuid("Id"), row.getUuid("Leader"), membership, invitations,
                        row.getLong("Created"), history, readLobby(row));
                if (parties.containsKey(party.id()) || !membership.contains(party.leader())
                        || membership.size() > MAX_MEMBERS || membership.stream().anyMatch(members::containsKey))
                    throw new IllegalArgumentException("Invalid or duplicate party");
                insert(party);
            }
        } catch (IOException | RuntimeException e) {
            readable = false;
            parties.clear();
            members.clear();
            QuestServer.LOG.error("Party data unavailable. Preserving saved contents.", e);
        }
    }

    Party of(UUID player) { return members.get(player); }
    Party byId(UUID id) { return parties.get(id); }
    Collection<Party> all() { return Collections.unmodifiableCollection(parties.values()); }
    boolean writable() { return readable && ledger.writable(); }
    boolean active(Party party) { return !ledger.active(party.owner()).isEmpty(); }

    Lobby lobby(Party party) {
        if (party == null || party.lobby() == null || active(party)) return null;
        var lobby = party.lobby();
        var result = ledger.result(new QuestLedger.Key(party.id(), lobby.quest(), true));
        return result == null || result.sequence() <= lobby.previousResult() ? lobby : null;
    }

    ParticipantConsent consent(Lobby lobby) {
        return confirmations.computeIfAbsent(lobby.id(), id -> new ParticipantConsent());
    }

    void resetConsent(UUID actor) {
        var lobby = lobby(of(actor));
        if (lobby != null && confirmations.containsKey(lobby.id())) consent(lobby).set(actor, false);
    }

    String openLobby(UUID actor, QuestDefinition quest, UUID npc, String dimension, String profile, long now) {
        var old = of(actor);
        if (old != null && (!old.leader().equals(actor) || active(old) || lobby(old) != null
                || old.members().size() > quest.party().maxPlayers())) return "unavailable";
        var party = old == null ? new Party(UUID.randomUUID(), actor, Set.of(actor), Map.of(), now,
                List.of(new Membership(actor, now, true))) : old;
        var result = ledger.result(new QuestLedger.Key(party.id(), quest.id(), true));
        if (result != null && (!quest.repeatable() || !result.delivered())) return "unavailable";
        var lobby = new Lobby(UUID.randomUUID(), quest.id(), quest.fingerprint(), npc, dimension, profile, false,
                result == null ? 0 : result.sequence(), old == null);
        return save(old, party.withLobby(lobby, Map.of()), "created");
    }

    String cancelLobby(Party party) {
        var lobby = lobby(party);
        if (lobby == null) return "unavailable";
        return lobby.temporary() ? save(party, null, "closed") : closeLobby(party);
    }

    String closeLobby(Party party) {
        return save(party, party.withLobby(null, Map.of()), "closed");
    }

    String toggleLobby(Party party) {
        var lobby = lobby(party);
        return save(party, party.withLobby(new Lobby(lobby.id(), lobby.quest(), lobby.fingerprint(), lobby.npc(),
                lobby.dimension(), lobby.profile(), !lobby.open(), lobby.previousResult(), lobby.temporary()), party.invitations()), "updated");
    }

    String inviteToLobby(Party party, QuestDefinition quest, UUID target, long now) {
        if (lobby(party) == null || party.members().size() >= quest.party().maxPlayers()) return "unavailable";
        if (of(target) != null) return "invalid_invitee";
        var invitations = new HashMap<>(party.invitations());
        invitations.values().removeIf(expiry -> expiry <= now);
        if (invitations.containsKey(target)) return "duplicate_invite";
        if (invitations.size() >= MAX_INVITES) return "invite_limit";
        invitations.put(target, now + INVITE_MILLIS);
        return save(party, party.withLobby(party.lobby(), invitations), "invited");
    }

    String respondToLobby(Party party, QuestDefinition quest, UUID actor, boolean join, long now) {
        if (lobby(party) == null || join && party.members().size() >= quest.party().maxPlayers()) return "unavailable";
        var invites = new HashMap<>(party.invitations());
        invites.remove(actor);
        if (!join) return save(party, party.withLobby(party.lobby(), invites), "declined");
        if (of(actor) != null) return "already_member";
        var roster = new HashSet<>(party.members());
        roster.add(actor);
        return save(party, new Party(party.id(), party.leader(), roster, invites, party.created(),
                history(party, actor, now, true), party.lobby()), "joined");
    }

    String create(UUID player, long now) {
        if (of(player) != null) return "already_member";
        return save(null, new Party(UUID.randomUUID(), player, Set.of(player), Map.of(), now,
                List.of(new Membership(player, now, true))), "created");
    }

    String invite(UUID actor, UUID target, long now) {
        var party = of(actor);
        if (party == null || !party.leader().equals(actor)) return "leader_only";
        if (lobby(party) != null || active(party) && !canRecruit.test(party)) return "fixed_roster";
        if (actor.equals(target) || of(target) != null) return "invalid_invitee";
        if (party.members().size() >= MAX_MEMBERS) return "full";
        var invitations = new HashMap<>(party.invitations());
        invitations.values().removeIf(expiry -> expiry <= now);
        if (!invitations.containsKey(target) && invitations.size() >= MAX_INVITES) return "invite_limit";
        invitations.put(target, now + INVITE_MILLIS);
        return save(party, new Party(party.id(), party.leader(), party.members(), invitations,
                party.created(), party.history()), "invited");
    }

    String respond(UUID actor, UUID inviter, boolean accept, long now) {
        var party = of(inviter);
        if (party == null || !party.leader().equals(inviter)
                || party.invitations().getOrDefault(actor, 0L) <= now) return "no_invite";
        var invitations = new HashMap<>(party.invitations());
        invitations.remove(actor);
        if (lobby(party) != null) return "fixed_roster";
        if (!accept) return save(party, new Party(party.id(), party.leader(), party.members(), invitations,
                party.created(), party.history()), "declined");
        if (of(actor) != null) return "already_member";
        if (lobby(party) != null || active(party) && !canRecruit.test(party)) return "fixed_roster";
        if (party.members().size() >= MAX_MEMBERS) return "full";
        var updated = new HashSet<>(party.members());
        updated.add(actor);
        return save(party, new Party(party.id(), party.leader(), updated, invitations,
                party.created(), history(party, actor, now, true)), "joined");
    }

    String leave(UUID actor, long now) {
        var party = of(actor);
        if (party == null) return "no_party";
        if (isEnrolled(party, actor)) return "fixed_roster";
        if (party.members().size() == 1) return save(party, null, "left");
        if (party.leader().equals(actor)) return "transfer_first";
        var updated = new HashSet<>(party.members());
        updated.remove(actor);
        return save(party, new Party(party.id(), party.leader(), updated, party.invitations(),
                party.created(), history(party, actor, now, false), lobby(party)), "left");
    }

    String transfer(UUID actor, UUID target) {
        var party = of(actor);
        if (party == null || !party.leader().equals(actor)) return "leader_only";
        return transfer(party, target);
    }

    String transfer(Party party, UUID target) {
        if (lobby(party) != null || !party.members().contains(target) || target.equals(party.leader())
                || active(party) && !isEnrolled(party, target)) return "invalid_leader";
        return save(party, new Party(party.id(), target, party.members(), Map.of(), party.created(), party.history()),
                "transferred");
    }

    String disband(UUID actor) {
        var party = of(actor);
        if (party == null || !party.leader().equals(actor)) return "leader_only";
        if (active(party)) return "fixed_roster";
        return save(party, null, "disbanded");
    }

    private static List<Membership> history(Party party, UUID actor, long now, boolean joined) {
        var entries = new ArrayList<>(party.history());
        entries.add(new Membership(actor, now, joined));
        return entries;
    }

    private void insert(Party party) {
        parties.put(party.id(), party);
        party.members().forEach(member -> members.put(member, party));
    }

    private String save(Party old, Party updated, String success) {
        if (!writable() || old != null && parties.get(old.id()) != old) return "unavailable";
        var root = new NbtCompound();
        root.putInt("Version", 1);
        var rows = new NbtList();
        for (var party : parties.values())
            if (party != old) rows.add(write(party));
        if (updated != null) rows.add(write(updated));
        root.put("Parties", rows);
        try {
            QuestJournal.writeAtomic(file, root);
        } catch (IOException e) {
            QuestServer.LOG.error("Party change could not be committed", e);
            return "unavailable";
        }
        if (old != null) {
            if (old.lobby() != null && (updated == null || updated.lobby() == null
                    || !old.lobby().id().equals(updated.lobby().id()) || !old.members().equals(updated.members())))
                confirmations.remove(old.lobby().id());
            parties.remove(old.id());
            old.members().forEach(members::remove);
        }
        if (updated != null) insert(updated);
        return success;
    }

    private static NbtCompound write(Party party) {
        var row = new NbtCompound();
        row.putUuid("Id", party.id());
        row.putUuid("Leader", party.leader());
        row.putLong("Created", party.created());
        row.put("Members", QuestLedger.ids(party.members()));
        var invitations = new NbtCompound();
        party.invitations().forEach((id, expiry) -> invitations.putLong(id.toString(), expiry));
        row.put("Invitations", invitations);
        var history = new NbtList();
        for (var change : party.history()) {
            var entry = new NbtCompound();
            entry.putUuid("Player", change.player());
            entry.putLong("At", change.at());
            entry.putBoolean("Joined", change.joined());
            history.add(entry);
        }
        row.put("History", history);
        if (party.lobby() != null) {
            var lobby = party.lobby();
            var data = new NbtCompound();
            data.putUuid("Id", lobby.id());
            data.putString("Quest", lobby.quest());
            data.putString("Fingerprint", lobby.fingerprint());
            data.putUuid("Npc", lobby.npc());
            data.putString("Dimension", lobby.dimension());
            data.putString("Profile", lobby.profile());
            data.putBoolean("Open", lobby.open());
            data.putLong("PreviousResult", lobby.previousResult());
            data.putBoolean("Temporary", lobby.temporary());
            row.put("Lobby", data);
        }
        return row;
    }

    private static Lobby readLobby(NbtCompound row) {
        if (!row.contains("Lobby", NbtElement.COMPOUND_TYPE)) return null;
        var data = row.getCompound("Lobby");
        return new Lobby(data.getUuid("Id"), data.getString("Quest"), data.getString("Fingerprint"),
                data.getUuid("Npc"), data.getString("Dimension"), data.getString("Profile"),
                data.getBoolean("Open"), data.getLong("PreviousResult"), data.getBoolean("Temporary"));
    }
}
