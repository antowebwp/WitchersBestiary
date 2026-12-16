package com.witchersbestiary.quest;

import java.util.*;
import net.minecraft.nbt.*;
import net.minecraft.registry.RegistryWrapper;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.PersistentState;

final class QuestOfferRegistry extends PersistentState {
    private static final int MAX_BATCHES = 2048;
    private static final Type<QuestOfferRegistry> TYPE = new Type<>(QuestOfferRegistry::new, QuestOfferRegistry::read, null);

    record Key(QuestLedger.Owner target, QuestHistory.Origin origin, String profile) {}
    record Offer(UUID id, String quest, String fingerprint, boolean manual, String layout) {}
    record Batch(long expires, Set<UUID> roster, List<Offer> offers, String pending, String fallback, List<String> recent) {
        Batch {
            roster = Set.copyOf(roster);
            offers = List.copyOf(offers);
            recent = List.copyOf(recent);
        }
    }

    private final Map<Key, Batch> batches = new LinkedHashMap<>();

    static QuestOfferRegistry get(MinecraftServer server) {
        return server.getOverworld().getPersistentStateManager().getOrCreate(TYPE, "witchersbestiary_quest_offers");
    }

    Batch get(Key key) { return batches.get(key); }

    void put(Key key, Batch batch) {
        var old = batches.get(key);
        if (batch.equals(old)) return;
        batches.remove(key);
        batches.put(key, batch);
        while (batches.size() > MAX_BATCHES) batches.remove(batches.keySet().iterator().next());
        markDirty();
    }

    List<Key> keys(QuestLedger.Owner owner, QuestHistory.Origin origin) {
        return batches.keySet().stream().filter(key -> key.target().equals(owner) && key.origin().equals(origin)).toList();
    }

    void refresh(Key key) {
        var old = get(key);
        if (old != null) put(key, new Batch(0, old.roster(), old.offers(), null, null, old.recent()));
    }

    List<String> recent(Key key) {
        var batch = get(key);
        return batch == null ? List.of() : batch.recent();
    }

    @Override public NbtCompound writeNbt(NbtCompound nbt, RegistryWrapper.WrapperLookup lookup) {
        var rows = new NbtList();
        batches.forEach((key, batch) -> {
            var row = new NbtCompound();
            row.putUuid("Target", key.target().id());
            row.putBoolean("Party", key.target().party());
            key.origin().write(row);
            row.putString("Profile", key.profile());
            row.putLong("Expires", batch.expires());
            row.put("Roster", QuestLedger.ids(batch.roster()));
            if (batch.pending() != null) row.putString("Pending", batch.pending());
            if (batch.fallback() != null) row.putString("Fallback", batch.fallback());
            var offers = new NbtList();
            for (var offer : batch.offers()) {
                var data = new NbtCompound();
                data.putUuid("Offer", offer.id());
                data.putString("Quest", offer.quest());
                data.putString("Fingerprint", offer.fingerprint());
                data.putString("Layout", offer.layout());
                data.putBoolean("Manual", offer.manual());
                offers.add(data);
            }
            row.put("Offers", offers);
            var recent = new NbtList();
            batch.recent().forEach(id -> recent.add(NbtString.of(id)));
            row.put("Recent", recent);
            rows.add(row);
        });
        nbt.putInt("Version", 1);
        nbt.put("Batches", rows);
        return nbt;
    }

    static QuestOfferRegistry read(NbtCompound nbt, RegistryWrapper.WrapperLookup lookup) {
        var registry = new QuestOfferRegistry();
        for (var element : nbt.getList("Batches", NbtElement.COMPOUND_TYPE)) {
            if (registry.batches.size() >= MAX_BATCHES) break;
            try {
                var row = (NbtCompound) element;
                var key = new Key(new QuestLedger.Owner(row.getUuid("Target"), row.getBoolean("Party")),
                        Objects.requireNonNull(QuestHistory.Origin.read(row)), row.getString("Profile"));
                var offers = new ArrayList<Offer>();
                var ids = new HashSet<String>();
                for (var item : row.getList("Offers", NbtElement.COMPOUND_TYPE)) {
                    var data = (NbtCompound) item;
                    if (offers.size() >= 8 || !ids.add(data.getString("Quest"))) break;
                    offers.add(new Offer(data.getUuid("Offer"), data.getString("Quest"), data.getString("Fingerprint"),
                            data.getBoolean("Manual"), data.getString("Layout")));
                }
                var recent = row.getList("Recent", NbtElement.STRING_TYPE).stream().limit(16).map(NbtElement::asString).toList();
                var roster = QuestLedger.ids(row, "Roster");
                if (roster.isEmpty() || roster.size() > QuestParties.MAX_MEMBERS) continue;
                registry.batches.put(key, new Batch(row.getLong("Expires"), roster, offers,
                        row.contains("Pending") ? row.getString("Pending") : null,
                        row.contains("Fallback") ? row.getString("Fallback") : null, recent));
            } catch (RuntimeException error) {
                QuestServer.LOG.warn("Ignoring invalid Director offer batch: {}", error.getMessage());
            }
        }
        return registry;
    }
}
