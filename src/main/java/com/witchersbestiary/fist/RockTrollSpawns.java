package com.witchersbestiary.fist;

import com.witchersbestiary.combat.mixin.SpawnRestrictionAccessor;
import com.witchersbestiary.config.ModConfig;
import net.fabricmc.fabric.api.biome.v1.BiomeModifications;
import net.fabricmc.fabric.api.biome.v1.BiomeSelectors;
import net.minecraft.entity.SpawnGroup;
import net.minecraft.entity.SpawnLocationTypes;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.tag.BlockTags;
import net.minecraft.registry.tag.TagKey;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.world.Heightmap;
import net.minecraft.world.World;
import net.minecraft.world.biome.Biome;

public final class RockTrollSpawns {
    private static final int WEIGHT = 10;
    public static final TagKey<Biome> HABITATS = TagKey.of(RegistryKeys.BIOME,
            Identifier.of("witchersbestiary", "rock_troll_habitats"));

    public static void initialize() {
        SpawnRestrictionAccessor.witchersbestiary$register(FistRegistry.ROCK_TROLL, SpawnLocationTypes.ON_GROUND,
                Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, (type, access, reason, pos, random) -> {
                    var world = access.toServerWorld();
                    var room = type.getDimensions().getBoxAt(pos.toBottomCenterPos());
                    if (world.getRegistryKey() != World.OVERWORLD || !access.getBiome(pos).isIn(HABITATS)
                            || !ModConfig.spawnAllowed("rock_troll", WEIGHT, false, random)
                            || !access.isSkyVisible(pos) || !world.getWorldBorder().contains(room)
                            || !access.isSpaceEmpty(room) || access.containsFluid(room)
                            || world.isNearOccupiedPointOfInterest(pos)) return false;
                    // Support the center and the majority of a 3x3 footprint, allowing a ledge or slope.
                    var feet = pos.down();
                    if (!supports(access, feet)) return false;
                    int supported = 0;
                    for (BlockPos foot : BlockPos.iterate(feet.add(-1, 0, -1), feet.add(1, 0, 1))) {
                        if (supports(access, foot) || supports(access, foot.down())) supported++;
                    }
                    return supported >= 6 && world.getEntitiesByClass(RockTrollEntity.class,
                            new Box(pos).expand(64), troll -> troll.isAlive() && troll.getOwnerUuid() == null).isEmpty();
                });
        int weight = ModConfig.spawnWeight("rock_troll", WEIGHT, false);
        if (weight > 0) BiomeModifications.addSpawn(BiomeSelectors.tag(HABITATS),
                SpawnGroup.CREATURE, FistRegistry.ROCK_TROLL, weight, 1, 1);
    }

    private static boolean supports(net.minecraft.world.BlockView view, BlockPos pos) {
        var block = view.getBlockState(pos);
        return block.isSolidBlock(view, pos) && block.getFluidState().isEmpty()
                && !block.isIn(BlockTags.LEAVES) && !block.isIn(BlockTags.LOGS);
    }
}
