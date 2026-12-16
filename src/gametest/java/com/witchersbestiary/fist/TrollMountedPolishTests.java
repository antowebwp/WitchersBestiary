package com.witchersbestiary.fist;

import com.mojang.authlib.GameProfile;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.FabricGameTest;
import net.minecraft.block.Blocks;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.network.ClientConnection;
import net.minecraft.network.NetworkSide;
import net.minecraft.server.network.ConnectedClientData;
import net.minecraft.server.network.ServerPlayNetworkHandler;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.test.GameTest;
import net.minecraft.test.TestContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;

public final class TrollMountedPolishTests implements FabricGameTest {
    @GameTest(templateName = EMPTY_STRUCTURE)
    public void widePunchTwoHitsAndWall(TestContext test) {
        var world = test.getWorld();
        var center = test.getAbsolutePos(new BlockPos(0, 72, 0));
        for (var block : BlockPos.iterate(center.add(-6, -1, -6), center.add(6, -1, 6)))
            world.setBlockState(block, Blocks.STONE.getDefaultState());
        for (int x = 1; x <= 2; x++) for (int height = 0; height < 4; height++)
            world.setBlockState(center.add(x, height, 2), Blocks.STONE.getDefaultState());
        var base = center.toBottomCenterPos();
        // A joined vanilla mock cannot receive Cardinal Components payloads and is kicked mid-test.
        var profile = new GameProfile(UUID.randomUUID(), "MountedTest");
        var client = ConnectedClientData.createDefault(profile, false);
        var rider = new ServerPlayerEntity(world.getServer(), world, profile, client.syncedOptions()) {
            @Override public boolean isDisconnected() { return false; }
        };
        rider.networkHandler = new ServerPlayNetworkHandler(world.getServer(),
                new ClientConnection(NetworkSide.SERVERBOUND), rider, client);
        rider.refreshPositionAndAngles(base.x, base.y, base.z - 3, 0, 0);
        var troll = place(test, FistRegistry.ROCK_TROLL, base);
        var owner = new NbtCompound();
        owner.putUuid("TrollOwner", rider.getUuid());
        troll.readCustomDataFromNbt(owner);
        test.assertTrue(rider.startRiding(troll, true), "Owner mounts the troll");
        troll.setNoGravity(true);
        var zombie = place(test, EntityType.ZOMBIE, base.add(0, 0, 3.6));
        zombie.setBaby(false);
        var fireproof = net.minecraft.entity.effect.StatusEffects.FIRE_RESISTANCE;
        zombie.addStatusEffect(new net.minecraft.entity.effect.StatusEffectInstance(fireproof, 100));
        troll.setAiDisabled(false);
        var cow = place(test, EntityType.COW, base.add(-2.2, 0, 2.5));
        var behindWall = place(test, EntityType.ZOMBIE, base.add(2.4, 0, 3.7));
        behindWall.addStatusEffect(new net.minecraft.entity.effect.StatusEffectInstance(fireproof, 100));
        var behindTroll = place(test, EntityType.COW, base.add(0, 0, -3));
        float blockHealth = behindWall.getHealth();
        float rearHealth = behindTroll.getHealth();
        float cowHealth = cow.getHealth();
        float zombieHealth = zombie.getHealth();
        test.assertTrue(troll.getArmor() >= 16, "Rock plate armor is present");
        Runnable tap = () -> {
            test.assertTrue(troll.getControllingPassenger() == rider, "The fixture still has an owning rider");
            troll.mountedCombat().input(rider, TrollRideInput.Action.START);
            troll.mountedCombat().input(rider, TrollRideInput.Action.RELEASE);
        };
        // GameTest stores actions by Runnable identity. Two registrations of tap overwrite one another.
        test.runAtTick(2, tap::run);
        test.runAtTick(7, () -> test.assertTrue(zombie.getHealth() == zombieHealth, "Wind-up causes no damage"));
        test.runAtTick(13, () -> {
            test.assertTrue(zombie.isAlive() && zombie.getHealth() <= 9 && zombie.getHealth() > 0,
                    "An unarmored zombie survives one hit with at most nine health; observed " + zombie.getHealth()
                            + " from " + zombieHealth + ", troll pose " + troll.pose());
            test.assertTrue(cow.getHealth() < cowHealth, "One swing hits a peaceful target off center");
            test.assertTrue(behindWall.getHealth() == blockHealth && behindTroll.getHealth() == rearHealth,
                    "The wall and rear sector protect their targets");
            zombie.refreshPositionAndAngles(base.x, base.y, base.z + 3.6, 0, 0);
        });
        test.runAtTick(34, tap::run);
        test.runAtTick(46, () -> {
            test.assertTrue(!zombie.isAlive(), "The second successful hit defeats the zombie");
            for (var entity : java.util.List.of(cow, behindWall, behindTroll, rider, troll)) entity.discard();
            test.complete();
        });
    }

    private static <T extends MobEntity> T place(TestContext test, EntityType<T> type, Vec3d pos) {
        var world = test.getWorld();
        var entity = type.create(world);
        entity.refreshPositionAndAngles(pos.x, pos.y, pos.z, 0, 0);
        entity.setAiDisabled(true);
        entity.setNoGravity(true);
        world.spawnEntity(entity);
        return entity;
    }
}
