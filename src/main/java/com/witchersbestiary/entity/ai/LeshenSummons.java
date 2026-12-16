package com.witchersbestiary.entity.ai;

import com.witchersbestiary.entity.ModEntities;
import com.witchersbestiary.entity.monster.LeshenEntity;
import com.witchersbestiary.entity.monster.LeshenWolfEntity;
import net.minecraft.entity.Entity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtList;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public final class LeshenSummons {
    public static final int MAX_WOLVES = 4;
    private final Map<UUID, Long> leases = new HashMap<>();
    private static final int[] HEIGHT_OFFSETS = {0, 1, -1, 2, -2};

    public void tick(ServerWorld world) {
        leases.entrySet().removeIf(entry -> {
            Entity entity = world.getEntity(entry.getKey());
            if (world.getTime() >= entry.getValue()) {
                if (entity instanceof LeshenWolfEntity wolf) wolf.discard();
                return true;
            }
            return entity != null && !entity.isAlive();
        });
    }
    public boolean forget(UUID wolf) { return leases.remove(wolf) != null; }
    public boolean hasLease(UUID wolf, long time) { return leases.getOrDefault(wolf, Long.MIN_VALUE) > time; }
    public int size() { return leases.size(); }

    public void summon(ServerWorld world, LeshenEntity owner, int requested) {
        tick(world);
        int remaining = Math.min(requested, MAX_WOLVES - size());
        if (remaining <= 0) return;
        double rotation = owner.getRandom().nextDouble() * Math.PI * 2;
        var origin = owner.getBlockPos();
        for (int attempt = 0; attempt < 24 && remaining > 0; attempt++) {
            // Alternate opposite sectors before filling the gaps.
            double angle = rotation + (attempt % 8) * Math.PI * .75 + (attempt / 8) * .19;
            double radius = 5 + (attempt / 8) * 1.5;
            var column = origin.add((int)Math.round(Math.cos(angle)*radius), 0,
                    (int)Math.round(Math.sin(angle)*radius));
            if (!world.isChunkLoaded(column)) continue;
            for (int height : HEIGHT_OFFSETS) {
                var pos = column.up(height);
                if (!world.isInBuildLimit(pos) || !world.getBlockState(pos.down()).isSolidBlock(world, pos.down())
                        || !world.getFluidState(pos.down()).isEmpty()) continue;
                var wolf = ModEntities.LESHEN_WOLF.create(world);
                if (wolf == null) return;
                wolf.refreshPositionAndAngles(pos.getX()+.5, pos.getY(), pos.getZ()+.5, owner.getYaw(), 0);
                var box = wolf.getBoundingBox();
                if (!world.getWorldBorder().contains(box) || !world.isSpaceEmpty(wolf)
                        || world.containsFluid(box) || !world.getOtherEntities(wolf, box).isEmpty()
                        || !world.getEntitiesByClass(LeshenWolfEntity.class, box.expand(2.5, 2, 2.5),
                                other -> leases.containsKey(other.getUuid())).isEmpty()) continue;
                wolf.bindTo(owner);
                wolf.followTarget(owner.getTarget());
                if (world.spawnEntity(wolf)) {
                    leases.put(wolf.getUuid(), world.getTime() + LeshenWolfEntity.LIFETIME);
                    remaining--;
                    break;
                }
            }
        }
    }

    public void clear(ServerWorld world) {
        for (UUID id : leases.keySet()) if (world.getEntity(id) instanceof LeshenWolfEntity wolf) wolf.discard();
        leases.clear();
    }

    public void writeNbt(NbtCompound nbt) {
        NbtList entries = new NbtList();
        leases.forEach((id, expiry) -> {
            NbtCompound entry = new NbtCompound();
            entry.putUuid("Id", id);
            entry.putLong("Expiry", expiry);
            entries.add(entry);
        });
        nbt.put("LeshenSummons", entries);
    }
    public void readNbt(NbtCompound nbt) {
        leases.clear();
        NbtList entries = nbt.getList("LeshenSummons", 10);
        for (int i = 0; i < Math.min(entries.size(), MAX_WOLVES); i++) {
            NbtCompound entry = entries.getCompound(i);
            if (entry.containsUuid("Id")) leases.put(entry.getUuid("Id"), entry.getLong("Expiry"));
        }
    }
}
