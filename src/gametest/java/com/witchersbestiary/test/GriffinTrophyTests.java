package com.witchersbestiary.test;

import com.witchersbestiary.contracts.procedural.ContractTargetAccess;
import com.witchersbestiary.contracts.procedural.ProceduralCombat;
import com.witchersbestiary.contracts.procedural.ProceduralProfile;
import com.witchersbestiary.entity.ModEntities;
import com.witchersbestiary.registry.ModBlocks;
import com.witchersbestiary.registry.ModEffects;
import com.witchersbestiary.registry.ModItems;
import com.witchersbestiary.signs.SignManager;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Block;
import net.minecraft.block.Blocks;
import net.minecraft.block.WallMountedBlock;
import net.minecraft.block.enums.BlockFace;
import net.minecraft.entity.Entity;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.item.ItemStack;
import net.minecraft.loot.context.LootContextParameterSet;
import net.minecraft.loot.context.LootContextParameters;
import net.minecraft.loot.context.LootContextTypes;
import net.minecraft.registry.Registries;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

public final class GriffinTrophyTests implements FabricGameTest {
    private static final List<String> HEADS = List.of("bonecrusher", "drowner", "endrega_warrior", "fiend",
            "foglet", "ghoul", "grave_hag", "griffin", "infernal_basilisk", "katakan", "leshen", "nekker",
            "noonwraith", "water_hag", "werewolf", "wraith");

    @GameTest(templateName = EMPTY_STRUCTURE)
    public void allSixteenRegisteredHeadsHaveAReachableSingleLootPath(TestContext c) {
        var player = UnicornTests.player(c);
        for (String name : HEADS) {
            var entity = Registries.ENTITY_TYPE.get(Identifier.of("witchersbestiary", name)).create(c.getWorld());
            var item = Registries.ITEM.get(Identifier.of("witchersbestiary", name + "_head"));
            c.assertTrue(item instanceof BlockItem && entity != null, name + " has an entity and head item");
            int found = count(c, entity, item, player.getDamageSources().playerAttack(player), player, 512);
            c.assertTrue(found > 0, name + " head is obtainable from the actual server loot table");
        }
        player.discard();
        c.complete();
    }

    @GameTest(templateName = EMPTY_STRUCTURE)
    public void griffinRatesAndKillerAttribution(TestContext c) {
        var world = c.getWorld();
        var player = UnicornTests.player(c);
        var griffin = ModEntities.GRIFFIN.create(world);
        var melee = world.getDamageSources().playerAttack(player);
        int ordinary = count(c, griffin, ModItems.GRIFFIN_HEAD, melee, player, 4096);
        c.assertTrue(ordinary >= 525 && ordinary <= 705, "Ordinary rate near 15 percent: " + ordinary);
        bind(griffin, false);
        int contract = count(c, griffin, ModItems.GRIFFIN_HEAD, melee, player, 4096);
        c.assertTrue(contract >= 915 && contract <= 1140, "Contract rate near 25 percent: " + contract);
        bind(griffin, true);
        var igni = new DamageSource(world.getRegistryManager().get(RegistryKeys.DAMAGE_TYPE).entryOf(SignManager.FIRE), player);
        c.assertTrue(count(c, griffin, ModItems.GRIFFIN_HEAD, melee, player, 64) == 64, "Legendary melee");
        c.assertTrue(count(c, griffin, ModItems.GRIFFIN_HEAD, igni, player, 64) == 64, "Legendary direct Igni");
        c.assertTrue(count(c, griffin, ModItems.GRIFFIN_HEAD, world.getDamageSources().onFire(), player, 64) == 64,
                "Fire after credited damage counts");
        griffin.addStatusEffect(new StatusEffectInstance(ModEffects.BLEEDING, 80, 0));
        c.assertTrue(count(c, griffin, ModItems.GRIFFIN_HEAD, world.getDamageSources().generic(), player, 64) == 64,
                "Bleeding with player attribution counts");
        c.assertTrue(count(c, griffin, ModItems.GRIFFIN_HEAD, world.getDamageSources().onFire(), null, 64) == 0,
                "Uncredited environmental death cannot yield a trophy");
        c.assertTrue(count(c, griffin, ModItems.GRIFFIN_HEAD, world.getDamageSources().fall(), player, 64) == 0,
                "A recent hit alone does not qualify unrelated environmental damage");
        player.discard();
        c.complete();
    }

    @GameTest(templateName = EMPTY_STRUCTURE)
    public void creditedBleedingDeathDropsOneHead(TestContext c) {
        var world = c.getWorld();
        var player = UnicornTests.player(c);
        var griffin = ModEntities.GRIFFIN.create(world);
        bind(griffin, true);
        var pos = c.getAbsolutePos(new BlockPos(1, 2, 1));
        griffin.refreshPositionAndAngles(pos.getX()+.5, pos.getY(), pos.getZ()+.5, 0, 0);
        griffin.setAiDisabled(true);
        world.spawnEntity(griffin);
        griffin.damage(world.getDamageSources().playerAttack(player), 2);
        griffin.setHealth(1);
        griffin.timeUntilRegen = 0;
        griffin.addStatusEffect(new StatusEffectInstance(ModEffects.BLEEDING, 80, 0));
        ModEffects.BLEEDING.value().applyUpdateEffect(griffin, 0);
        // Process a repeated death notification; contract logic must not award another head.
        com.witchersbestiary.contracts.Contracts.onDeath(griffin, world.getDamageSources().generic());
        var drops = world.getEntitiesByClass(net.minecraft.entity.ItemEntity.class,
                new net.minecraft.util.math.Box(pos).expand(3), drop -> drop.getStack().isOf(ModItems.GRIFFIN_HEAD));
        c.assertTrue(!griffin.isAlive() && drops.size() == 1 && drops.getFirst().getStack().getCount() == 1,
                "Vanilla death and its event yield exactly one trophy");
        drops.forEach(Entity::discard);
        griffin.discard();
        player.discard();
        c.complete();
    }

    @GameTest(templateName = EMPTY_STRUCTURE)
    public void headPlacesAndKeepsFloorAndWallState(TestContext c) {
        var world = c.getWorld();
        var player = UnicornTests.player(c);
        var item = (BlockItem) ModItems.GRIFFIN_HEAD;
        var floor = c.getAbsolutePos(new BlockPos(0, 1, 0));
        var wall = c.getAbsolutePos(new BlockPos(3, 2, 2));
        world.setBlockState(floor, Blocks.STONE.getDefaultState());
        world.setBlockState(wall, Blocks.STONE.getDefaultState());
        player.setYaw(0);
        place(c, player, item, floor, Direction.UP, BlockFace.FLOOR, Direction.NORTH);
        place(c, player, item, wall, Direction.EAST, BlockFace.WALL, Direction.EAST);
        player.discard();
        c.complete();
    }

    private static void place(TestContext c, ServerPlayerEntity player, BlockItem item, BlockPos support,
                              Direction face, BlockFace expectedFace, Direction expectedFacing) {
        var clicked = Vec3d.ofCenter(support).add(Vec3d.of(face.getVector()).multiply(.5));
        var hit = new BlockHitResult(clicked, face, support, false);
        var stack = new ItemStack(item);
        player.setStackInHand(Hand.MAIN_HAND, stack);
        var place = new ItemPlacementContext(player, Hand.MAIN_HAND, stack, hit);
        c.assertTrue(item.place(place).isAccepted(), "Head places on " + expectedFace);
        var state = c.getWorld().getBlockState(support.offset(face));
        c.assertTrue(state.isOf(ModBlocks.GRIFFIN_HEAD) && state.get(WallMountedBlock.FACE) == expectedFace
                && state.get(WallMountedBlock.FACING) == expectedFacing
                && Block.getStateFromRawId(Block.getRawIdFromState(state)).equals(state),
                "Orientation survives serialization through the existing block state ID");
    }

    private static void bind(Entity entity, boolean legendary) {
        var profile = legendary ? ProceduralProfile.legendary(17, "griffin") : ProceduralProfile.generate(17, "griffin");
        ((ContractTargetAccess) entity).witcher$bind(UUID.fromString("b215a7f5-b922-41af-92e7-bde42c97fd57"),
                new ProceduralCombat(profile));
    }

    private static int count(TestContext c, Entity entity, Item item, DamageSource source,
                             ServerPlayerEntity player, int samples) {
        var world = c.getWorld();
        var loot = world.getServer().getReloadableRegistries().getLootTable(entity.getType().getLootTableId());
        var context = new LootContextParameterSet.Builder(world)
                .add(LootContextParameters.THIS_ENTITY, entity)
                .add(LootContextParameters.ORIGIN, entity.getPos())
                .add(LootContextParameters.DAMAGE_SOURCE, source)
                .addOptional(LootContextParameters.ATTACKING_ENTITY, source.getAttacker())
                .addOptional(LootContextParameters.DIRECT_ATTACKING_ENTITY, source.getSource())
                .addOptional(LootContextParameters.LAST_DAMAGE_PLAYER, player)
                .build(LootContextTypes.ENTITY);
        int successes = 0;
        for (int i = 1; i <= samples; i++) {
            int heads = loot.generateLoot(context, 0x9e3779b97f4a7c15L * i).stream()
                    .filter(stack -> stack.isOf(item)).mapToInt(ItemStack::getCount).sum();
            c.assertTrue(heads <= 1, "One death has at most one " + Registries.ITEM.getId(item));
            successes += heads;
        }
        return successes;
    }
}
