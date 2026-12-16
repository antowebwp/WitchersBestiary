package com.witchersbestiary.quest;

import java.util.Map;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.BarrelBlockEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.registry.Registries;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;

public final class QuestSiteTerrainTests implements FabricGameTest {
    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "qe-stability-terrain")
    public void nativeSitePlansUnevenTerrain(TestContext test) {
        var world = test.getWorld();
        var base = test.getAbsolutePos(new BlockPos(2, 0, 2)).withY(240);
        var dirt = Blocks.DIRT.getDefaultState();
        var grass = Blocks.GRASS_BLOCK.getDefaultState();
        var bopSoil = Identifier.of("biomesoplenty:origin_grass_block");
        var bopFlower = Identifier.of("biomesoplenty:rose");
        boolean bop = Registries.BLOCK.containsId(bopSoil) && Registries.BLOCK.containsId(bopFlower);
        var plant = bop ? Registries.BLOCK.get(bopFlower).getDefaultState() : Blocks.POPPY.getDefaultState();
        var support = bop ? Registries.BLOCK.get(bopSoil).getDefaultState() : grass;
        var size = new BlockPos(8, 5, 7);
        var floor = new BlockPos(1, 0, 1);
        var entry = new BlockPos(7, 0, 3);
        var spec = new QuestSiteSpec(Identifier.of("test:uneven"), null, null, size, floor.up(), entry, 0, null,
                Map.of(floor, new QuestSiteSpec.Cell(Blocks.STONE.getDefaultState(), null)), null, 0, 5);
        for (int x = 0; x < 11; x++) {
            for (int z = 0; z < 7; z++) {
                int height = x < 2 ? -1 : x == 2 ? 2 : 0;
                for (int dy = -4; dy < height - 1; dy++) world.setBlockState(base.add(x, dy, z), dirt);
                world.setBlockState(base.add(x, height - 1, z), x == 3 ? support : grass);
            }
        }
        var flower = base.add(4, 0, 4);
        world.setBlockState(flower, plant);
        var mode = QuestSitePlacement.Mode.TERRAIN_FIT;
        var plan = QuestSitePlacement.inspect(world, spec, base, mode, false);
        test.assertTrue(plan.origin().equals(base) && plan.grade() == 3 && plan.cuts() > 0 && plan.supports() > 0,
                "A three-block grade uses cuts and support at the entrance-compatible height");
        test.assertTrue(plan.changes().get(flower).original().equals(plant) && world.getBlockState(flower).equals(plant),
                "Planning lists the actual flower and leaves it in the world");
        test.assertTrue(plan.equals(QuestSitePlacement.inspect(world, spec, base, mode, false)), "Unchanged world yields identical plan");
        world.setBlockState(flower, Blocks.AIR.getDefaultState());
        test.assertTrue(!plan.equals(QuestSitePlacement.inspect(world, spec, base, mode, false)), "Changed terrain invalidates plan");
        var barrel = base.add(3, 0, 4);
        world.setBlockState(barrel, Blocks.BARREL.getDefaultState());
        var inventory = (BarrelBlockEntity) world.getBlockEntity(barrel);
        inventory.setStack(0, new ItemStack(Items.BREAD, 7));
        try {
            QuestSitePlacement.inspect(world, spec, base, mode, false);
            throw new AssertionError("A barrel in the footprint must prevent placement");
        } catch (IllegalArgumentException rejected) {
            test.assertTrue(inventory.getStack(0).getCount() == 7 && world.getBlockEntity(barrel) == inventory,
                    "Refusal preserves the actual container and contents");
        }
        test.complete();
    }
    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "qe-stability-override")
    public void overridePreparesSteepTerrainWithoutClearingUnusedVolume(TestContext test) {
        var world = test.getWorld();
        var base = test.getAbsolutePos(new BlockPos(2, 0, 2)).withY(240);
        var size = new BlockPos(8, 8, 7);
        var cells = new java.util.LinkedHashMap<BlockPos, QuestSiteSpec.Cell>();
        var stone = new QuestSiteSpec.Cell(Blocks.STONE_BRICKS.getDefaultState(), null);
        var actor = new BlockPos(4, 1, 4);
        var entry = new BlockPos(7, 0, 3);
        for (int x = 0; x < 13; x++) {
            for (int z = 0; z < 7; z++) {
                int height = x < 2 ? -2 : x == 2 ? 6 : 0;
                for (int y = -5; y < height; y++) world.setBlockState(base.add(x, y, z), Blocks.DIRT.getDefaultState());
                if (x < 8 && (x != 6 || z != 0)) cells.put(new BlockPos(x, 0, z), stone);
            }
        }
        cells.put(new BlockPos(5, 1, 2), stone);
        var spec = new QuestSiteSpec(Identifier.of("test:override"), null, null, size, actor, entry, 0, null,
                cells, null, 0, 5);
        var copper = base.add(3, -1, 4);
        var mossy = base.add(4, -1, 4);
        var wall = base.add(5, 1, 2);
        var outside = base.add(6, 4, 0);
        world.setBlockState(copper, Blocks.COPPER_ORE.getDefaultState());
        world.setBlockState(mossy, Blocks.MOSSY_COBBLESTONE.getDefaultState());
        try {
            QuestSitePlacement.inspect(world, spec, base, QuestSitePlacement.Mode.TERRAIN_FIT, false);
            throw new AssertionError("SAFE accepted a slope beyond its limit");
        } catch (IllegalArgumentException expected) {
            test.assertTrue(expected.getMessage().startsWith("TERRAIN_TOO_STEEP"), "SAFE terrain grade is conserved");
        }

        world.setBlockState(wall, Blocks.OAK_PLANKS.getDefaultState());
        world.setBlockState(outside, Blocks.BARREL.getDefaultState());
        var inventory = (BarrelBlockEntity) world.getBlockEntity(outside);
        inventory.setStack(0, new ItemStack(Items.BREAD, 7));
        var mode = QuestSitePlacement.Mode.OPERATOR_FORCE;
        var plan = QuestSitePlacement.inspect(world, spec, base.up(30), mode, false);
        test.assertTrue(plan.origin().equals(base) && plan.grade() == 8 && plan.supports() > 0 && plan.cuts() > 0,
                "Override chooses Y, cuts high ground and supports the low side");
        test.assertTrue(!plan.changes().containsKey(copper) && !plan.changes().containsKey(mossy)
                && !plan.changes().containsKey(outside) && inventory.getStack(0).getCount() == 7,
                "Copper and mossy cobblestone are retained as support and the unused volume is spared");
        test.assertTrue(plan.changes().get(wall).original().isOf(Blocks.OAK_PLANKS)
                && world.getBlockState(wall).isOf(Blocks.OAK_PLANKS), "Preview lists deliberate replacement of a wall");
        var half = net.minecraft.state.property.Properties.DOUBLE_BLOCK_HALF;
        var tallGrass = Blocks.TALL_GRASS.getDefaultState();
        world.setBlockState(wall, tallGrass.with(half, net.minecraft.block.enums.DoubleBlockHalf.LOWER), 18);
        world.setBlockState(wall.up(), tallGrass.with(half, net.minecraft.block.enums.DoubleBlockHalf.UPPER), 18);
        var plants = QuestSitePlacement.inspect(world, spec, base, mode, false);
        test.assertTrue(plants.changes().containsKey(wall) && plants.changes().get(wall.up()).target().state().isAir(),
                "A two-block plant is explicitly listed even when one half protrudes beyond the template");
        var chest = base.add(4, 1, 4);
        world.setBlockState(chest, Blocks.BARREL.getDefaultState());
        try {
            QuestSitePlacement.inspect(world, spec, base, mode, false);
            throw new AssertionError("Override accepted a container in the actor clearance");
        } catch (IllegalArgumentException expected) {
            test.assertTrue(expected.getMessage().contains("PROTECTED_BLOCK_ENTITY")
                    && expected.getMessage().contains(chest.toShortString()), "Critical conflict identifies its position");
        }
        test.complete();
    }

    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "wb02-overlap")
    public void differentRegisteredSitesProtectTheirBoundary(TestContext test) {
        var registered = new net.minecraft.nbt.NbtCompound();
        for (int i = 0; i < 2; i++) {
            var row = new net.minecraft.nbt.NbtCompound();
            row.putLong("ProtectionMin", new BlockPos(i * 20, 60, 0).asLong());
            row.putLong("ProtectionMax", new BlockPos(i * 20 + 4, 64, 4).asLong());
            registered.put("test:house_" + i, row);
        }
        test.assertTrue(QuestSites.overlapsRegistered(registered, new net.minecraft.util.math.Box(24,64,4,27,66,8)),
                "Last block of second registered site is protected");
        test.assertTrue(!QuestSites.overlapsRegistered(registered, new net.minecraft.util.math.Box(25,64,4,27,66,8)),
                "Adjacent site may start outside the envelope");
        test.complete();
    }

    @GameTest(templateName = EMPTY_STRUCTURE, batchId = "qe-stability-safe")
    public void safeFitsSmallSlopesAndTaggedSupports(TestContext test) {
        var world = test.getWorld();
        var base = test.getAbsolutePos(new BlockPos(1, 0, 1)).withY(240);
        var size = new BlockPos(8, 5, 7);
        var actor = new BlockPos(1, 1, 1);
        var entry = new BlockPos(7, 0, 3);
        var spec = new QuestSiteSpec(Identifier.of("test:safe"), null, null, size, actor, entry, 0, null,
                Map.of(actor.down(), new QuestSiteSpec.Cell(Blocks.STONE.getDefaultState(), null)), null, 0, 5);
        for (int grade : new int[] {0, 1, 3, 5}) {
            for (int x = 0; x < 11; x++) for (int z = 0; z < 7; z++) {
                int height = x == 0 ? -Math.max(0, grade - 2) : x == 1 ? Math.min(grade, 2) : 0;
                for (int y = -5; y <= 2; y++) world.setBlockState(base.add(x, y, z),
                        (y < height ? Blocks.DIRT : Blocks.AIR).getDefaultState());
            }
            var copper = base.add(3, -1, 4);
            var mossy = base.add(4, -1, 4);
            world.setBlockState(copper, Blocks.COPPER_ORE.getDefaultState());
            world.setBlockState(mossy, Blocks.MOSSY_COBBLESTONE.getDefaultState());
            var plan = QuestSitePlacement.inspect(world, spec, base, QuestSitePlacement.Mode.TERRAIN_FIT, false);
            test.assertTrue(plan.grade() == grade && !plan.changes().containsKey(copper)
                    && !plan.changes().containsKey(mossy), "SAFE grade and tagged support " + grade);
        }
        test.complete();
    }

}
