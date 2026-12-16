package com.witchersbestiary.test;

import com.witchersbestiary.WitchersBestiary;
import com.witchersbestiary.client.NekkerRenderer;
import com.witchersbestiary.entity.ModEntities;
import com.witchersbestiary.entity.monster.NekkerEntity;
import com.witchersbestiary.entity.monster.NekkerEntity.HeadVariant;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.util.ScreenshotRecorder;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.passive.CowEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.resource.DataConfiguration;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Difficulty;
import net.minecraft.world.GameMode;
import net.minecraft.world.GameRules;
import net.minecraft.world.gen.GeneratorOptions;
import net.minecraft.world.gen.WorldPresets;
import net.minecraft.world.level.LevelInfo;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

final class NekkerReforgedReview {
    private static final Vec3d STAGE = new Vec3d(.5, -60, .5);
    private static final Vec3d LANE = STAGE.add(0, 0, 13);
    private static final HeadVariant[] HEADS = HeadVariant.values();
    private final int[] specimens = new int[HEADS.length];
    private final Set<String> photos = new HashSet<>();
    private final Set<String> clips = new HashSet<>();
    private NekkerEntity runner;
    private CowEntity prey;
    private int tick, timeout;
    private boolean requested, ready, complete, blink;
    private float minBreath = 2, maxBreath;
    private String shot;

    void start() {
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        WorldRenderEvents.END.register(context -> {
            var client = MinecraftClient.getInstance();
            if (shot != null) {
                capture(client, shot);
                shot = null;
            }
            if (tick > 22 && tick < 116 && client.world != null
                    && client.world.getEntityById(specimens[0]) instanceof NekkerEntity bare) {
                var renderer = (NekkerRenderer) client.getEntityRenderDispatcher().getRenderer(bare);
                var ribs = renderer.getGeoModel().getAnimationProcessor().getBone("ribs");
                if (ribs != null) {
                    minBreath = Math.min(minBreath, ribs.getScaleX());
                    maxBreath = Math.max(maxBreath, ribs.getScaleX());
                    blink |= !renderer.getGeoModel().getAnimationProcessor().getBone("lid_left").isHidden();
                }
            }
            if (runner == null || client.world == null
                    || !(client.world.getEntityById(runner.getId()) instanceof NekkerEntity entity)) return;
            var controller = entity.getAnimatableInstanceCache().getManagerForId(entity.getId())
                    .getAnimationControllers().get("action");
            var animation = controller == null ? null : controller.getCurrentAnimation();
            if (animation == null) return;
            String clip = animation.animation().name().substring("animation.nekker.".length());
            clips.add(clip);
            if (clip.equals("walk") || clip.equals("run")) capture(client, clip);
            if (clip.startsWith("claw_")) {
                var renderer = (NekkerRenderer) client.getEntityRenderDispatcher().getRenderer(entity);
                var jaw = renderer.getGeoModel().getAnimationProcessor().getBone("jaw");
                if (jaw != null && Math.abs(jaw.getRotX()) > .47f) capture(client, clip);
            }
            if (clip.equals("leap") && !entity.isOnGround()) capture(client, "pounce");
        });
    }

    private void tick(MinecraftClient client) {
        if (complete) return;
        if (++timeout > 1600) throw new IllegalStateException("Nekker review timed out");
        if (!requested && client.getOverlay() == null) {
            requested = true;
            client.options.hudHidden = true;
            client.options.pauseOnLostFocus = false;
            client.options.getViewDistance().setValue(5);
            client.createIntegratedServerLoader().createAndStart("NekkerReforged",
                    new LevelInfo("Nekker Reforged", GameMode.CREATIVE, false, Difficulty.NORMAL,
                            true, new GameRules(), DataConfiguration.SAFE_MODE), new GeneratorOptions(237, false, false),
                    lookup -> lookup.get(RegistryKeys.WORLD_PRESET).get(WorldPresets.FLAT).createDimensionsRegistryHolder(), null);
            return;
        }
        if (client.world == null || client.player == null || client.getServer() == null) return;
        var server = client.getServer();
        if (!ready) {
            server.submit(() -> {
                var observer = server.getPlayerManager().getPlayerList().getFirst();
                var world = observer.getServerWorld();
                observer.teleport(world, .5, -56, 10, 180, 0);
                world.getGameRules().get(GameRules.DO_MOB_SPAWNING).set(false, server);
                world.getGameRules().get(GameRules.DO_DAYLIGHT_CYCLE).set(false, server);
                world.setTimeOfDay(3350);
                for (int i = 0; i < HEADS.length; i++)
                    specimens[i] = spawn(world, STAGE.add((i-2)*1.62, 0, .36*(i%2)), HEADS[i], true).getId();
                woodedEdge(world);
            }).join();
            ready = true;
            return;
        }
        if (!(client.world.getEntityById(specimens[0]) instanceof NekkerEntity)) return;
        tick++;
        if (tick == 10) portrait(client, 0);
        for (int i = 0; i < HEADS.length; i++) {
            if (tick == (i == 0 ? 34 : 98 + 18*i)) portrait(client, i);
        }
        if (tick == 190) {
            GriffinReview.camera(client, STAGE.add(0,.65,.11), new Vec3d(1.20,.93,5.8));
            shot = "mixed-pack";
        }
        if (tick == 207) {
            server.submit(() -> {
                var world = server.getOverworld();
                for (int id : specimens) world.getEntityById(id).setInvisible(true);
                runner = spawn(world, LANE, HeadVariant.HORNED, false);
                prey = EntityType.COW.create(world);
                prey.refreshPositionAndAngles(LANE.add(0,0,17),0,0);
                prey.setAiDisabled(true);
                prey.getAttributeInstance(EntityAttributes.GENERIC_MAX_HEALTH).setBaseValue(100);
                prey.setHealth(100);
                world.spawnEntity(prey);
            }).join();
        }
        if (tick >= 220 && tick < 259) server.submit(() -> runner.setVelocity(0,runner.getVelocity().y,.14)).join();
        if (tick == 260) server.submit(() -> runner.setTarget(prey)).join();
        if (tick >= 212 && client.world.getEntityById(runner.getId()) instanceof NekkerEntity entity) {
            GriffinReview.camera(client, entity.getPos().add(0,.70,.05), new Vec3d(2.80,.40,1.48));
        }
        if (tick == 380) {
            complete = true;
            WitchersBestiary.LOGGER.info("Nekker review captures={}, live clips={}, blinking={}, rib movement={}",
                    photos, clips, blink, maxBreath-minBreath);
            if (!photos.contains("mixed-pack") || !clips.containsAll(Set.of("walk","run"))
                    || photos.stream().noneMatch(name -> name.startsWith("claw_") || name.equals("pounce")))
                throw new IllegalStateException("Nekker review missed pack, gait or combat rendering");
            for (var head : HEADS) if (!photos.contains(name(head))) throw new IllegalStateException("Missing head " + head);
            client.scheduleStop();
        }
    }

    private void portrait(MinecraftClient client, int index) {
        if (!(client.world.getEntityById(specimens[index]) instanceof NekkerEntity entity)
                || entity.headVariant() != HEADS[index]) throw new IllegalStateException("Nekker tracker lost " + HEADS[index]);
        GriffinReview.camera(client, entity.getPos().add(0,1.08,.35), new Vec3d(.58,.19,1.24));
        if (tick > 10) shot = name(HEADS[index]);
    }

    private static String name(HeadVariant head) { return head.name().toLowerCase(Locale.ROOT); }

    private void capture(MinecraftClient client, String name) {
        if (!photos.add(name)) return;
        try (var frame = ScreenshotRecorder.takeScreenshot(client.getFramebuffer())) {
            frame.writeTo(Path.of("..", name + ".png"));
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }

    private static NekkerEntity spawn(ServerWorld world, Vec3d pos, HeadVariant head, boolean frozen) {
        var mob = ModEntities.NEKKER.create(world);
        var data = new NbtCompound();
        data.putByte("NekkerSkull", (byte)head.ordinal());
        mob.readCustomDataFromNbt(data);
        mob.refreshPositionAndAngles(pos,0,0);
        mob.setHeadYaw(0);
        mob.setBodyYaw(0);
        mob.setAiDisabled(frozen);
        mob.setPersistent();
        world.spawnEntity(mob);
        return mob;
    }

    private static void woodedEdge(ServerWorld world) {
        for (int x=-10; x<=10; x++) for (int z=-9; z<7; z++) {
            var pos = new BlockPos(x,-60,z);
            int patch = Math.floorMod(x*41+z*87+x*z*7,23);
            if (patch==0) world.setBlockState(pos,Blocks.SHORT_GRASS.getDefaultState());
            if (patch==2) world.setBlockState(pos.down(),Blocks.PODZOL.getDefaultState());
        }
        for (var trunk : new BlockPos[]{new BlockPos(-6,-60,-2),new BlockPos(-2,-60,-4),
                new BlockPos(1,-60,-5),new BlockPos(5,-60,-4),new BlockPos(9,-60,-7)}) {
            for (int x=-2; x<=2; x++) for (int z=-2; z<=2; z++) for (int y=3; y<=5; y++)
                if (Math.abs(x)+Math.abs(z)+(y==5?1:0)<=3)
                    world.setBlockState(trunk.add(x,y,z),Blocks.DARK_OAK_LEAVES.getDefaultState());
            for (int y=0; y<5; y++) world.setBlockState(trunk.up(y),Blocks.DARK_OAK_LOG.getDefaultState());
        }
    }
}
