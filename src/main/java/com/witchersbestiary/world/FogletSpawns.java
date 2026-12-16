package com.witchersbestiary.world;

import com.witchersbestiary.config.ModConfig;
import com.witchersbestiary.entity.ModEntities;
import net.fabricmc.fabric.api.biome.v1.BiomeModifications;
import net.fabricmc.fabric.api.biome.v1.BiomeSelectors;
import net.minecraft.entity.SpawnGroup;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.tag.BiomeTags;
import net.minecraft.registry.tag.TagKey;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.Heightmap;
import net.minecraft.world.LightType;
import net.minecraft.world.ServerWorldAccess;

public final class FogletSpawns {
    static final int SWAMP_WEIGHT = 16;
    static final int NIGHT_WEIGHT = 2;
    public static final TagKey<net.minecraft.world.biome.Biome> SWAMPS =
            TagKey.of(RegistryKeys.BIOME, Identifier.of("witchersbestiary", "foglet_swamps"));

    private FogletSpawns() {}

    public static void initialize() {
        NaturalSpawns.register(ModEntities.FOGLET, SWAMP_WEIGHT, 1, 2);
        FogletSpawnProbe.register();
        int swampWeight = ModConfig.spawnWeight("foglet", SWAMP_WEIGHT, false);
        if (swampWeight == 0) return;
        var swamps = BiomeSelectors.tag(SWAMPS);
        // Share one configuration setting with the wetland entry while retaining its weight ratio.
        int nightWeight = Math.ceilDiv(swampWeight * NIGHT_WEIGHT, SWAMP_WEIGHT);
        BiomeModifications.addSpawn(BiomeSelectors.tag(BiomeTags.IS_OVERWORLD)
                .and(swamps.negate()).and(BiomeSelectors.tag(BiomeTags.IS_OCEAN).negate()),
                SpawnGroup.MONSTER, ModEntities.FOGLET, nightWeight, 1, 1);
    }

    static boolean acceptsSurface(ServerWorldAccess access, net.minecraft.entity.SpawnReason reason,
                                  BlockPos pos, Random random, boolean swamp) {
        var world = access.toServerWorld();
        // A canopy does not turn the surface into a cave. The full entity box still has to fit.
        if (pos.getY() < access.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, pos.getX(), pos.getZ()))
            return FogletSpawnProbe.reject(world, pos, "below-surface");
        if (world.isNearOccupiedPointOfInterest(pos)) return FogletSpawnProbe.reject(world, pos, "occupied-poi");
        long time = Math.floorMod(world.getTimeOfDay(), 24000L);
        boolean night = time >= 13000 && time < 23000;
        if (!swamp) {
            if (!night) return FogletSpawnProbe.reject(world, pos, "outside-swamp-day");
            return HostileEntity.canSpawnInDark(ModEntities.FOGLET, access, reason, pos, random)
                    || FogletSpawnProbe.reject(world, pos, "vanilla-dark-or-support");
        }
        if (!night && random.nextInt(4) == 0) return FogletSpawnProbe.reject(world, pos, "swamp-day-throttle");
        if (access.getLightLevel(LightType.BLOCK, pos) > 7)
            return FogletSpawnProbe.reject(world, pos, "swamp-block-light");
        return HostileEntity.canSpawnIgnoreLightLevel(ModEntities.FOGLET, access, reason, pos, random)
                || FogletSpawnProbe.reject(world, pos, "vanilla-support");
    }
}
