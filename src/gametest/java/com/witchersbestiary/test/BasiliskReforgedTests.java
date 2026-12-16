package com.witchersbestiary.test;

import com.witchersbestiary.combat.BasiliskRideProtection;
import com.witchersbestiary.contracts.procedural.ContractTargetAccess;
import com.witchersbestiary.contracts.procedural.ProceduralCombat;
import com.witchersbestiary.contracts.procedural.ProceduralProfile;
import com.witchersbestiary.entity.ModEntities;
import com.witchersbestiary.entity.monster.InfernalBasiliskEntity;
import com.witchersbestiary.registry.ModBlocks;
import com.witchersbestiary.registry.ModItems;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Blocks;
import net.minecraft.block.WallMountedBlock;
import net.minecraft.block.enums.BlockFace;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.ItemEntity;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.loot.LootTable;
import net.minecraft.loot.context.LootContextParameterSet;
import net.minecraft.loot.context.LootContextParameters;
import net.minecraft.loot.context.LootContextTypes;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtSizeTracker;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

public final class BasiliskReforgedTests implements FabricGameTest {
    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE)
    public void fireDamageTagsOnly(TestContext context) {
        var basilisk = context.spawnEntity(ModEntities.INFERNAL_BASILISK, 1, 2, 1);
        basilisk.setAiDisabled(true);
        var damage = context.getWorld().getDamageSources();
        float health = basilisk.getHealth();
        for (var source : List.of(damage.inFire(), damage.onFire(), damage.lava(), damage.hotFloor())) {
            context.assertFalse(basilisk.damage(source, 8), "Fire damage accepted: " + source);
        }
        context.assertTrue(basilisk.getHealth() == health, "Fire reduced basilisk health");
        context.assertTrue(basilisk.damage(damage.generic(), 4), "Ordinary damage must still apply");
        context.complete();
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE)
    public void lavaProtectionRequiresMountedOwner(TestContext context) {
        var basilisk = context.spawnEntity(ModEntities.INFERNAL_BASILISK, 2, 2, 2);
        basilisk.setAiDisabled(true);
        var rider = UnicornTests.player(context);
        basilisk.setTamed(true, true);
        basilisk.setOwner(rider);
        var below = BlockPos.ofFloored(basilisk.getX(), basilisk.getY() - .5, basilisk.getZ());
        context.getWorld().setBlockState(below, Blocks.LAVA.getDefaultState());
        context.assertTrue(rider.startRiding(basilisk, true), "Owner failed to mount");
        context.assertTrue(basilisk.onLava(), "Lava surface was not detected");
        context.assertTrue(BasiliskRideProtection.active(rider), "Mounted owner protection was inactive");
        rider.stopRiding();
        context.assertFalse(BasiliskRideProtection.active(rider), "Protection outlasted dismount");
        rider.discard();
        context.complete();
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE)
    public void basiliskTamingOwnerMountAndDiskIdentity(TestContext context) {
        var owner = UnicornTests.player(context);
        var basilisk = context.spawnEntity(ModEntities.INFERNAL_BASILISK, 1, 2, 1);
        basilisk.setAiDisabled(true);
        basilisk.setHealth(20);
        basilisk.tick();
        context.assertTrue(basilisk.exhaustedTicks() > 0, "Weakened taming window");
        owner.setStackInHand(Hand.MAIN_HAND, new ItemStack(ModItems.MOLTEN_HEART));
        basilisk.interactMob(owner, Hand.MAIN_HAND);
        context.assertTrue(basilisk.isTamed() && owner.getUuid().equals(basilisk.getOwnerUuid()),
                "Molten Heart assigns the exact owner");
        owner.setStackInHand(Hand.MAIN_HAND, new ItemStack(Items.SADDLE));
        basilisk.interactMob(owner, Hand.MAIN_HAND);
        owner.setStackInHand(Hand.MAIN_HAND, ItemStack.EMPTY);
        context.assertTrue(owner.startRiding(basilisk, true) && basilisk.isSaddled()
                && basilisk.getControllingPassenger() == owner, "Saddled mount accepts its owner");
        owner.stopRiding();

        var saved = new NbtCompound();
        basilisk.saveNbt(saved);
        try {
            var file = Files.createTempFile(Path.of("."), "basilisk-", ".nbt");
            try {
                NbtIo.writeCompressed(saved, file);
                saved = NbtIo.readCompressed(file, NbtSizeTracker.ofUnlimitedBytes());
            } finally {
                Files.delete(file);
            }
        } catch (IOException error) {
            throw new IllegalStateException("Basilisk test NBT round trip failed", error);
        }
        var restored = (InfernalBasiliskEntity) EntityType.loadEntityWithPassengers(saved, context.getWorld(), entity -> entity);
        context.assertTrue(restored != null && restored.getUuid().equals(basilisk.getUuid())
                && restored.isTamed() && restored.isSaddled() && owner.getUuid().equals(restored.getOwnerUuid()),
                "Saved pet keeps identity, owner, saddle and taming");
        basilisk.remove(Entity.RemovalReason.UNLOADED_TO_CHUNK);
        context.runAtTick(3, () -> {
            context.assertTrue(context.getWorld().spawnEntity(restored), "Reload the same pet");
            restored.discard();
            owner.discard();
            context.complete();
        });
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE)
    public void wildTrophyDropsFromActualDeath(TestContext context) {
        var world = context.getWorld();
        var hunter = UnicornTests.player(context);
        var basilisk = context.spawnEntity(ModEntities.INFERNAL_BASILISK, 1, 2, 1);
        basilisk.setAiDisabled(true);

        var table = world.getServer().getReloadableRegistries().getLootTable(basilisk.getLootTable());
        var source = world.getDamageSources().playerAttack(hunter);
        var credited = trophyContext(basilisk, hunter);
        int wild = 0;
        long winningSeed = 0;
        for (int roll = 1; roll <= 2048; roll++) {
            long seed = roll * 0x9e3779b97f4a7c15L;
            int count = trophyCount(table, credited, seed);
            context.assertTrue(count <= 1, "Only one trophy per death");
            wild += count;
            if (count == 1 && winningSeed == 0) winningSeed = seed;
        }
        context.assertTrue(wild >= 245 && wild <= 370, "Wild trophy rate near 15 percent: " + wild);

        var nbt = new NbtCompound();
        basilisk.writeCustomDataToNbt(nbt);
        nbt.putString("DeathLootTable", basilisk.getLootTable().getValue().toString());
        nbt.putLong("DeathLootTableSeed", winningSeed);
        basilisk.readCustomDataFromNbt(nbt);
        context.assertTrue(basilisk.getLootTableSeed() == winningSeed, "Test seeded the real mob loot roll");
        basilisk.damage(source, 1000);
        var drops = world.getEntitiesByClass(ItemEntity.class, new Box(basilisk.getBlockPos()).expand(3),
                item -> item.getStack().isOf(ModItems.INFERNAL_BASILISK_HEAD));
        context.assertTrue(!basilisk.isAlive() && drops.size() == 1 && drops.getFirst().getStack().getCount() == 1,
                "Credited death dropped the real basilisk head");
        drops.forEach(Entity::discard);
        hunter.discard();
        context.complete();
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE)
    public void trophyRespectsHuntBindingAndKillCredit(TestContext context) {
        var world = context.getWorld();
        var hunter = UnicornTests.player(context);
        var basilisk = ModEntities.INFERNAL_BASILISK.create(world);
        var table = world.getServer().getReloadableRegistries().getLootTable(basilisk.getLootTable());
        var credited = trophyContext(basilisk, hunter);
        var uncredited = trophyContext(basilisk, null);
        var target = (ContractTargetAccess) (Entity) basilisk;
        var binding = UUID.randomUUID();
        // Supply a supported profile as a test fixture for the generic contract-binding metadata.
        target.witcher$bind(binding, new ProceduralCombat(ProceduralProfile.generate(17, "griffin")));
        int contracts = 0;
        for (int roll = 1; roll <= 2048; roll++) {
            contracts += trophyCount(table, credited, roll * 0x9e3779b97f4a7c15L);
        }
        context.assertTrue(contracts >= 435 && contracts <= 590, "Bound trophy rate near 25 percent: " + contracts);

        target.witcher$bind(binding, new ProceduralCombat(ProceduralProfile.legendary(17, "griffin")));
        for (int roll = 1; roll <= 64; roll++) {
            context.assertTrue(trophyCount(table, credited, roll) == 1, "Legendary trophy guaranteed");
            context.assertTrue(trophyCount(table, uncredited, roll) == 0, "Uncredited death cannot yield a trophy");
        }
        basilisk.setTamed(true, true);
        context.assertTrue(trophyCount(table, credited, 1) == 0, "Pet death cannot yield a trophy");
        hunter.discard();
        context.complete();
    }

    @GameTest(templateName = FabricGameTest.EMPTY_STRUCTURE)
    public void trophyPlacesOnFloorAndWall(TestContext context) {
        var hunter = UnicornTests.player(context);
        hunter.setYaw(0);
        placeTrophy(context, hunter, new BlockPos(0,1,0), Direction.UP, BlockFace.FLOOR, Direction.NORTH);
        placeTrophy(context, hunter, new BlockPos(3,2,2), Direction.EAST, BlockFace.WALL, Direction.EAST);
        hunter.discard();
        context.complete();
    }

    private static void placeTrophy(TestContext context, ServerPlayerEntity player, BlockPos offset,
                                    Direction side, BlockFace face, Direction facing) {
        var support = context.getAbsolutePos(offset);
        var world = context.getWorld();
        world.setBlockState(support, Blocks.STONE.getDefaultState());
        var item = (BlockItem) ModItems.INFERNAL_BASILISK_HEAD;
        var stack = new ItemStack(item);
        var hit = new BlockHitResult(Vec3d.ofCenter(support).add(Vec3d.of(side.getVector()).multiply(.5)),
                side, support, false);
        player.setStackInHand(Hand.MAIN_HAND, stack);
        context.assertTrue(item.place(new ItemPlacementContext(player, Hand.MAIN_HAND, stack, hit)).isAccepted(),
                "Trophy placement on " + face);
        var state = world.getBlockState(support.offset(side));
        context.assertTrue(state.isOf(ModBlocks.INFERNAL_BASILISK_HEAD) && state.get(WallMountedBlock.FACE) == face
                && state.get(WallMountedBlock.FACING) == facing, "Placed trophy uses the expected state");
    }

    private static LootContextParameterSet trophyContext(InfernalBasiliskEntity basilisk, ServerPlayerEntity hunter) {
        var world = (net.minecraft.server.world.ServerWorld) basilisk.getWorld();
        var source = hunter == null ? world.getDamageSources().fall() : world.getDamageSources().playerAttack(hunter);
        return new LootContextParameterSet.Builder(world).add(LootContextParameters.THIS_ENTITY, basilisk)
                .add(LootContextParameters.ORIGIN, basilisk.getPos())
                .add(LootContextParameters.DAMAGE_SOURCE, source)
                .addOptional(LootContextParameters.ATTACKING_ENTITY, source.getAttacker())
                .addOptional(LootContextParameters.DIRECT_ATTACKING_ENTITY, source.getSource())
                .addOptional(LootContextParameters.LAST_DAMAGE_PLAYER, hunter)
                .build(LootContextTypes.ENTITY);
    }

    private static int trophyCount(LootTable table, LootContextParameterSet parameters, long seed) {
        return table.generateLoot(parameters, seed).stream().filter(stack -> stack.isOf(ModItems.INFERNAL_BASILISK_HEAD))
                .mapToInt(ItemStack::getCount).sum();
    }
}
