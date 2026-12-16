package com.witchersbestiary.world;

import com.witchersbestiary.entity.ModEntities;
import com.witchersbestiary.config.ModConfig;
import net.minecraft.entity.SpawnReason;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.LightType;
import net.minecraft.world.ServerWorldAccess;

/** Ghoul packs use the vanilla monster spawner and its population accounting. */
public final class GhoulSpawns {
    private GhoulSpawns() { }
    public static void initialize() {
        NaturalSpawns.register(ModEntities.GHOUL, 4, 3, 5);
    }

    static boolean acceptsDarkness(ServerWorldAccess world, SpawnReason reason, BlockPos pos, Random random) {
        if (reason != SpawnReason.NATURAL && reason != SpawnReason.CHUNK_GENERATION) {
            return HostileEntity.canSpawnInDark(ModEntities.GHOUL, world, reason, pos, random);
        }
        // Vanilla rolls both sky and effective light separately for each attempted member.
        // Apply the dimension's upper light limits deterministically and budget encounters by biome weight.
        var dimension = world.getDimension();
        return world.getLightLevel(LightType.BLOCK, pos) <= dimension.monsterSpawnBlockLightLimit()
                && world.getLightLevel(pos) <= dimension.monsterSpawnLightTest().getMax()
                && HostileEntity.canSpawnIgnoreLightLevel(ModEntities.GHOUL, world, reason, pos, random);
    }

    public static int packLimit() {
        return ModConfig.groupSize("ghoul", 3, 5).max();
    }
}
