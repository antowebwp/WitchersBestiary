package com.witchersbestiary.test;

import com.witchersbestiary.entity.ModEntities;
import com.witchersbestiary.signs.*;
import com.witchersbestiary.ward.SpiritWardBlock;
import com.witchersbestiary.world.NaturalSpawns;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.block.Blocks;
import net.minecraft.entity.SpawnGroup;
import net.minecraft.entity.SpawnReason;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.test.*;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;

public final class WraithReforgedTests implements FabricGameTest {
    private static final String ARENA="witchersbestiary:village_board_arena";

    @GameTest(templateName=ARENA,tickLimit=65)
    public void yrdenMakesOnlyTheExposedWraithPhysicallyVulnerable(TestContext c){
        var world=c.getWorld();
        var p=LegendaryAbilityTests.player(c,"SpectralSign");
        SignManager.state(p).learn(SignType.YRDEN);
        world.setBlockState(p.getBlockPos().down(),Blocks.STONE.getDefaultState());
        var wraith=ModEntities.WRAITH.create(world);
        wraith.refreshPositionAndAngles(p.getPos().add(1,0,0),180,0);
        wraith.setAiDisabled(true);
        world.spawnEntity(wraith);
        var melee=world.getDamageSources().playerAttack(p);
        c.assertTrue(!wraith.damage(melee,4),"Ordinary physical damage blocked in incorporeal form");
        c.assertTrue(wraith.damage(world.getDamageSources().magic(),2),"Nonphysical damage bypasses incorporeality");
        SignManager.state(p).select(SignType.YRDEN);
        c.assertTrue(SignManager.cast(p,1),"Actual Yrden cast");
        c.runAtTick(20,()->{
            c.assertTrue(wraith.isMaterialized(),"Yrden sets the tracked materialized form");
            wraith.timeUntilRegen=0;
            float hp=wraith.getHealth();
            c.assertTrue(wraith.damage(melee,4)&&Math.abs(hp-wraith.getHealth()-4)<.01,"Materialized Wraith receives ordinary damage");
            // Move just this target out of the ring while the caster and trap stay put.
            wraith.setPosition(p.getPos().add(0,0,10));
        });
        c.runAtTick(21,()->c.assertTrue(wraith.isMaterialized(),"A step outside does not instantly remove vulnerability"));
        c.runAtTick(44,()->{
            com.witchersbestiary.quest.QuestHardeningTests.track(p, false);
            c.assertTrue(!wraith.isMaterialized()&&!wraith.damage(melee,4),"Exposure expires and physical damage is blocked again");
            wraith.discard();
            p.discard();
            c.complete();
        });
    }

    @GameTest(templateName=ARENA)
    public void habitatsAndWardKeepPacksBounded(TestContext c){
        var world=c.getWorld();
        var reg=world.getRegistryManager().get(RegistryKeys.BIOME);
        for(String id:new String[]{"minecraft:plains","minecraft:taiga","minecraft:dark_forest","biomesoplenty:ominous_woods","biomesoplenty:dead_forest"}){
            if(id.startsWith("biomesoplenty:")&&!FabricLoader.getInstance().isModLoaded("biomesoplenty"))continue;
            var biome=reg.get(Identifier.of(id));
            var entries = biome.getSpawnSettings().getSpawnEntries(SpawnGroup.MONSTER).getEntries().stream()
                    .filter(e -> e.type == ModEntities.WRAITH).toList();
            c.assertTrue(entries.size() == 1 && entries.getFirst().minGroupSize == 2 && entries.getFirst().maxGroupSize == 4
                    && entries.getFirst().getWeight().getValue() == 4, "One Wraith entry, weight 4 and group 2–4 in " + id);
        }
        var defaults = new com.witchersbestiary.config.NaturalSpawnSettings(new java.util.Properties());
        c.assertTrue(defaults.effectiveWeight("wraith", 5) == 3.75 && defaults.admissionChance("wraith", 5) == .9375,
                "Natural rate falls 25% from weight 5, with fractional admission preserved");
        c.assertTrue(NaturalSpawns.specterWindow(ModEntities.WRAITH,6000)&&NaturalSpawns.specterWindow(ModEntities.WRAITH,18000)
                &&!NaturalSpawns.specterWindow(ModEntities.NOONWRAITH,18000),"Wraith open both windows, Noonwraith remains daytime");
        BlockPos probe=c.getAbsolutePos(new BlockPos(8,4,8));
        world.setBlockState(probe.down(),Blocks.STONE.getDefaultState());
        for(int i=0;i<3;i++)world.setBlockState(probe.up(i),Blocks.AIR.getDefaultState());
        var saved=world.getBiome(probe);
        var chunk=world.getChunk(probe);
        var sampler=world.getChunkManager().getNoiseConfig().getMultiNoiseSampler();
        long time=world.getTimeOfDay();
        try{
            var biomes=new java.util.ArrayList<>(java.util.List.of(reg.getEntry(Identifier.of("minecraft:plains")).orElseThrow()));
            reg.getEntry(Identifier.of("biomesoplenty:ominous_woods")).ifPresent(biomes::add);
            for(var biome:biomes){
                chunk.populateBiomes((x,y,z,noise)->biome,sampler);
                for(long hour:new long[]{6000,18000}){
                    world.setTimeOfDay(hour);
                    var random = net.minecraft.util.math.random.Random.create(239);
                    c.assertTrue(java.util.stream.IntStream.range(0, 16).anyMatch(i ->
                            NaturalSpawns.canSpawn(ModEntities.WRAITH,world,SpawnReason.NATURAL,probe,random)),
                            "Real placement admits "+biome.getKey().orElseThrow().getValue()+" at "+hour);
                }
            }
        }finally{
            world.setTimeOfDay(time);
            chunk.populateBiomes((x,y,z,noise)->saved,sampler);
        }
        BlockPos altar=c.getAbsolutePos(new BlockPos(5,2,5));
        world.setBlockState(altar.down(),Blocks.STONE.getDefaultState());
        world.setBlockState(altar,SpiritWardBlock.BLOCK.getDefaultState());
        c.assertTrue(!NaturalSpawns.canSpawn(ModEntities.WRAITH,world,SpawnReason.NATURAL,probe,world.getRandom()),
                "The active altar blocks the very same normal candidate");
        for(int offset:new int[]{1,64,127,128})
            c.assertTrue(SpiritWardBlock.blocks(world,ModEntities.WRAITH,SpawnReason.NATURAL,altar.east(offset)),"Per-member ward radius "+offset);
        c.assertTrue(SpiritWardBlock.blocks(world,ModEntities.NOONWRAITH,SpawnReason.NATURAL,altar.east(128))
                &&!SpiritWardBlock.blocks(world,ModEntities.WRAITH,SpawnReason.NATURAL,altar.east(129)),"Ward boundary and Noonwraith preserved");
        world.setBlockState(altar,Blocks.AIR.getDefaultState());
        c.complete();
    }
}
