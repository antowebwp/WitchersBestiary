package com.witchersbestiary.quest;

import java.util.*;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.server.network.ServerPlayerEntity;

/** Damage comes from the health subtraction, once per applied hit, including lethal hits. */
final class QuestCombat {
    private record Batch(UUID instance, String node, Map<UUID, Double> damage) {}

    private final Map<QuestLedger.Key, Batch> pending = new HashMap<>();
    private final QuestLedger ledger;
    private final QuestEngine engine;
    private final QuestEncounters encounters;

    QuestCombat(QuestLedger ledger, QuestEngine engine, QuestEncounters encounters) {
        this.ledger = ledger;
        this.engine = engine;
        this.encounters = encounters;
    }

    void damage(LivingEntity target, DamageSource source, float applied) {
        if (!(applied > 0) || !Float.isFinite(applied)
                || !(source.getAttacker() instanceof ServerPlayerEntity actor)) return;
        var binding = QuestEncounters.binding(target);
        if (binding == null || !binding.party() || !encounters.canFight(actor.getUuid(), target, binding, engine)) return;
        var key = binding.key();
        var batch = pending.get(key);
        if (batch == null || !batch.instance().equals(binding.instance()) || !batch.node().equals(binding.node())) {
            batch = new Batch(binding.instance(), binding.node(), new HashMap<>());
            pending.put(key, batch);
        }
        batch.damage().merge(actor.getUuid(), (double) applied, Double::sum);
    }

    boolean flush(QuestLedger.Key key) {
        var batch = pending.get(key);
        if (batch == null) return true;
        var run = ledger.run(key);
        if (run != null && run.instance.equals(batch.instance()) && run.node.equals(batch.node())) {
            var updated = run.participation;
            for (var entry : batch.damage().entrySet())
                if (run.participants.contains(entry.getKey()))
                    updated = updated.record(entry.getKey(), entry.getValue(), 0, run.node, "combat");
            if (!ledger.update(key, run.cooperative(run.participants, run.ballot, updated))) return false;
        }
        pending.remove(key);
        return true;
    }

    void flush() {
        for (var key : List.copyOf(pending.keySet())) flush(key);
    }
}
