package com.witchersbestiary.test;

import com.witchersbestiary.entity.ModEntities;
import com.witchersbestiary.entity.monster.WerewolfEntity;
import com.witchersbestiary.entity.monster.WerewolfEntity.Attack;
import com.witchersbestiary.registry.ModBlocks;
import com.witchersbestiary.registry.ModItems;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.block.Blocks;
import net.minecraft.block.WallMountedBlock;
import net.minecraft.block.enums.BlockFace;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.InventoryScreen;
import net.minecraft.client.util.ScreenshotRecorder;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.passive.CowEntity;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.tag.BiomeTags;
import net.minecraft.resource.DataConfiguration;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.Difficulty;
import net.minecraft.world.GameMode;
import net.minecraft.world.GameRules;
import net.minecraft.world.Heightmap;
import net.minecraft.world.gen.GeneratorOptions;
import net.minecraft.world.gen.WorldPresets;
import net.minecraft.world.level.LevelInfo;

import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.TreeSet;

final class WerewolfReview {
    private static final String[] ATTACK_FILES = {"claw-left", "claw-right", "double-claws", "wide-sweep", "rending-strike", "predator-leap"};
    private static final Attack[] ATTACKS = {Attack.LEFT, Attack.RIGHT, Attack.DOUBLE, Attack.SWEEP, Attack.REND, Attack.LEAP};
    private final Set<String> seen = new TreeSet<>();
    private final java.util.List<String> gaitFrames = new java.util.ArrayList<>();
    private static final int STRIDE_FRAMES = 22;
    private int firstRunTick = -1;
    private final java.util.List<String> combat = new java.util.ArrayList<>();
    private boolean requested, staged, done;
    private final String runName = "WerewolfReforged-" + System.currentTimeMillis();
    private int elapsed, tick, renderDelay;
    private boolean leapCaptured, landCaptured;
    private final boolean portraitsOnly = Boolean.getBoolean("witchersbestiary.werewolfPortraitsOnly");
    private Vec3d stage, trophy;
    private String shot;
    private WerewolfEntity wolf;
    private CowEntity cow;

    void start() {
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        WorldRenderEvents.END.register(context -> {
            var client = MinecraftClient.getInstance();
            if (client.world != null && wolf != null && client.world.getEntityById(wolf.getId()) instanceof WerewolfEntity entity) {
                for (var controller : entity.getAnimatableInstanceCache().getManagerForId(entity.getId()).getAnimationControllers().values()) {
                    var current = controller.getCurrentAnimation();
                    if (current != null) {
                        String clip = current.animation().name();
                        seen.add(clip);
                        if (tick >= 610 && tick < 692 && entity.getAttack() == Attack.NONE
                                && clip.equals("animation.werewolf.run")) captureStride(client, entity);
                    }
                }
            }
            if (shot == null || renderDelay-- > 0) return;
            capture(client, shot);
            shot = null;
        });
    }

    private void tick(MinecraftClient client) {
        if (done) return;
        if (++elapsed > 2500) throw new IllegalStateException("Werewolf client review timed out at " + tick);
        if (!requested && client.getOverlay() == null) {
            requested = true;
            client.options.hudHidden = true;
            client.options.pauseOnLostFocus = false;
            client.options.getViewDistance().setValue(7);
            client.options.getGamma().setValue(.72);
            client.createIntegratedServerLoader().createAndStart(runName,
                    new LevelInfo("Werewolf Reforged", GameMode.CREATIVE, false, Difficulty.NORMAL, true,
                            new GameRules(), DataConfiguration.SAFE_MODE), new GeneratorOptions(239, false, false),
                    lookup -> lookup.get(RegistryKeys.WORLD_PRESET).get(WorldPresets.DEFAULT).createDimensionsRegistryHolder(), null);
            return;
        }
        var server = client.getServer();
        if (server == null || client.world == null || client.player == null || server.getPlayerManager().getPlayerList().isEmpty()) return;
        var observer = server.getPlayerManager().getPlayerList().getFirst();
        if (!staged) {
            server.submit(() -> prepare(observer)).join();
            staged = true;
            return;
        }
        if (client.world.getEntityById(wolf.getId()) == null && tick < 680 && tick != 479 && tick != 594 && tick != 595) return;
        if (portraitsOnly && shot != null) return;
        tick++;
        for (int i = 0; i < ATTACKS.length; i++) {
            Attack action = ATTACKS[i];
            int begins = 104 + i * 48;
            if (tick == begins) server.submit(() -> {
                reset(action == Attack.LEAP ? 5.3 : 2);
                wolf.setOnGround(true);
                if (action == Attack.LEAP) wolf.setAiDisabled(false);
                if (!wolf.startAttack(action)) throw new IllegalStateException("Could not stage " + action + " ground=" + wolf.isOnGround() + " visible=" + wolf.canSee(cow) + " current=" + wolf.getAttack());
            }).join();
            if (action != Attack.LEAP && tick == begins + switch (action) {
                case LEAP -> 16;
                case REND -> 15;
                case SWEEP -> 12;
                case DOUBLE -> 20;
                default -> 7;
            }) {
                photo(client, ATTACK_FILES[i], stage.add(0, 1.65, 1.15), new Vec3d(4.5, .57, 4.6));
            }
        }
        if (tick >= 344 && tick < 399 && client.world.getEntityById(wolf.getId()) instanceof WerewolfEntity entity) {
            var action = entity.getAttack();
            if (action == Attack.LEAP && !leapCaptured && entity.getY() > stage.y + .32) {
                leapCaptured = true;
                photo(client, "predator-leap", entity.getPos().add(0,1.55,0), new Vec3d(4.5,.4,4.6));
                renderDelay = 0;
            } else if (action == Attack.LAND && !landCaptured) {
                landCaptured = true;
                photo(client, "landing", entity.getPos().add(0,1.30,0), new Vec3d(4.5,.55,4.6));
            }
        }
        switch (tick) {
            case 26 -> photo(client, "front", stage.add(0,1.78,0), new Vec3d(.14,.52,4.65));
            case 96 -> photo(client, "front", stage.add(0,1.78,0), new Vec3d(.12,.52,4.65));
            case 99 -> {
                client.getEntityRenderDispatcher().setRenderHitboxes(true);
                photo(client, "collision", stage.add(0,1.8,0), new Vec3d(3.43,.57,3.43));
                renderDelay = 0;
            }
            case 102 -> client.getEntityRenderDispatcher().setRenderHitboxes(false);
            case 103 -> {
                if (portraitsOnly) finish(client);
            }
            case 34 -> photo(client, "side", stage.add(0,1.78,0), new Vec3d(4.9,.65,0));
            case 38 -> {
                photo(client, "front-paw", stage.add(-.82,.91,.20), new Vec3d(-1.22,.42,2.1));
                renderDelay = 0;
            }
            case 44 -> {
                photo(client, "rear-paw", stage.add(.24,.39,.09), new Vec3d(1.43,.30,1.8));
                renderDelay = 0;
            }
            case 50 -> photo(client, "rear", stage.add(0,1.78,0), new Vec3d(0,.52,-4.65));
            case 54 -> {
                photo(client, "neutral-45", stage.add(0,1.8,0), new Vec3d(3.43,.57,3.43));
                renderDelay = 0;
            }
            case 61 -> photo(client, "trophy", trophy.add(0,.58,0), new Vec3d(1.6,.69,-3.3));
            case 67 -> {
                client.setCameraEntity(client.player);
                client.options.hudHidden = false;
                server.submit(() -> {
                    observer.getInventory().setStack(0, ModItems.WEREWOLF_HEAD.getDefaultStack());
                    observer.getInventory().selectedSlot = 0;
                    observer.playerScreenHandler.sendContentUpdates();
                    observer.teleport(observer.getServerWorld(), trophy.x, trophy.y + .2, trophy.z - 3, 0, 8);
                }).join();
                client.player.getInventory().selectedSlot = 0;
            }
            case 72 -> queue("trophy-held");
            case 78 -> client.setScreen(new InventoryScreen(client.player));
            case 85 -> capture(client, "trophy-inventory");
            case 94 -> {
                client.setScreen(null);
                client.options.hudHidden = true;
                photo(client, "combat-stance", stage.add(0,1.89,0), new Vec3d(2.7,.20,4.2));
            }
            case 404 -> server.submit(() -> {
                wolf.setAiDisabled(true);
                reset(7);
                wolf.setHealth(35);
            }).join();
            case 417 -> photo(client, "rage-howl", stage.add(0,1.65,0), new Vec3d(2.7,.45,5.75));
            case 460 -> photo(client, "regeneration", stage.add(0,1.52,0), new Vec3d(3,.55,4.4));
            case 479 -> server.submit(() -> forest(observer)).join();
            case 499 -> {
                var pos = client.world.getEntityById(wolf.getId()).getPos();
                photo(client, "night-forest", pos.add(0,1.55,0), new Vec3d(2.7,.4,4.2));
            }
            case 505 -> server.submit(() -> {
                cow = EntityType.COW.create(observer.getServerWorld());
                cow.setAiDisabled(true);
                cow.addStatusEffect(new net.minecraft.entity.effect.StatusEffectInstance(net.minecraft.entity.effect.StatusEffects.INVISIBILITY, 2000, 0, true, false));
                cow.setInvulnerable(true);
                cow.refreshPositionAndAngles(wolf.getPos().add(0,0,13),0,0);
                observer.getServerWorld().spawnEntity(cow);
                wolf.setTarget(cow);
                wolf.setAiDisabled(false);

            }).join();
            case 570 -> {
                var entity = client.world.getEntityById(wolf.getId());
                if (entity != null) photo(client, "forest-pursuit", entity.getPos().add(0,1.45,0), new Vec3d(3.2,.9,4.7));
            }
            case 594 -> server.submit(() -> {
                wolf.discard();
                cow.discard();
                observer.teleport(observer.getServerWorld(),stage.x,stage.y+1,stage.z+9,180,0);
            }).join();
            case 595 -> server.submit(() -> locomotion(observer)).join();
            case 692 -> server.submit(() -> wolf.damage(wolf.getDamageSources().genericKill(),1000)).join();
            case 705 -> queue("death");
            case 730 -> {
                client.setCameraEntity(client.player);
                client.options.hudHidden = false;
                server.submit(() -> prepareCombatObserver(observer)).join();
            }
            case 767 -> server.submit(() -> {
                wolf.setTarget(observer);
                if (!wolf.startAttack(Attack.LEFT)) throw new IllegalStateException("Bare player trial could not start");
            }).join();
            case 779 -> server.submit(() -> combat.add("Unprepared player's HP after a claw: " + observer.getHealth())).join();
            case 790 -> server.submit(() -> equip(observer, net.minecraft.item.Items.IRON_SWORD, false)).join();
            case 815 -> server.submit(() -> swordHit(observer,"Iron")).join();
            case 833 -> server.submit(() -> equip(observer, ModItems.SILVER_WITCHER_SWORD, false)).join();
            case 858 -> server.submit(() -> swordHit(observer,"Silver")).join();
            case 875 -> server.submit(() -> equip(observer, ModItems.SILVER_WITCHER_SWORD, true)).join();
            case 900 -> server.submit(() -> swordHit(observer,"Silver and cursed oil")).join();
            case 925 -> server.submit(() -> combatSigns(observer)).join();
            case 940 -> queue("survival-counterplay");
            case 970 -> finish(client);
        }
        if ((tick >= 500 && tick < 570 || tick >= 595 && tick < 705)
                && client.world.getEntityById(wolf.getId()) instanceof WerewolfEntity entity) {
            if (tick >= 610 && tick < 692) {
                var sideways = Vec3d.fromPolar(0, entity.getBodyYaw()).rotateY((float)(Math.PI * .5));
                GriffinReview.camera(client, entity.getPos().add(0,1.46,0), sideways.multiply(5.9).add(0,.15,0));
                var camera = client.getCameraEntity();
                camera.prevYaw = camera.getYaw();
            } else {
                GriffinReview.camera(client, entity.getPos().add(0,1.45,0), new Vec3d(4.55,.65,4.4));
            }
            if (tick == 624) queue("stalking");

        }
    }

    private void captureStride(MinecraftClient client, WerewolfEntity entity) {
        if (firstRunTick < 0) firstRunTick = tick;
        if (gaitFrames.size() == STRIDE_FRAMES) return;
        int offset = tick - firstRunTick;
        if (offset < gaitFrames.size()) return;
        String name = "gait-" + String.format(java.util.Locale.ROOT, "%02d", gaitFrames.size());
        capture(client, name);
        gaitFrames.add(name + ": render tick " + tick + ", +" + offset + ", position " + entity.getPos());
    }

    private void prepare(ServerPlayerEntity player) {
        var world = player.getServerWorld();
        world.getGameRules().get(GameRules.DO_MOB_SPAWNING).set(false, world.getServer());
        world.getGameRules().get(GameRules.DO_DAYLIGHT_CYCLE).set(false, world.getServer());
        world.setTimeOfDay(13050);
        var center = world.getSpawnPos().up(15);
        stage = Vec3d.ofBottomCenter(center);
        trophy = stage.add(-6,0,5);
        player.teleport(world,stage.x,stage.y+1,stage.z+9,180,0);
        for (var at : BlockPos.iterate(center.add(-11,-1,-10), center.add(11,-1,25))) {
            var floor = Math.floorMod(at.getX() * at.getZ() + at.getX() * 19 + at.getZ() * 31, 31) == 1 ? Blocks.ANDESITE : Blocks.MOSS_BLOCK;
            world.setBlockState(at,floor.getDefaultState());
        }
        var floor = BlockPos.ofFloored(trophy.add(-1,0,0));
        var wall = BlockPos.ofFloored(trophy.add(1,1,0));
        world.setBlockState(wall.south(),Blocks.SPRUCE_LOG.getDefaultState());
        world.setBlockState(wall.south().down(),Blocks.SPRUCE_LOG.getDefaultState());
        var state=ModBlocks.WEREWOLF_HEAD.getDefaultState().with(WallMountedBlock.FACING, Direction.NORTH);
        world.setBlockState(floor,state.with(WallMountedBlock.FACE, BlockFace.FLOOR));
        world.setBlockState(wall,state.with(WallMountedBlock.FACE, BlockFace.WALL));
        wolf = spawn(world,stage);
        cow = EntityType.COW.create(world);
        cow.setAiDisabled(true);
        cow.addStatusEffect(new net.minecraft.entity.effect.StatusEffectInstance(net.minecraft.entity.effect.StatusEffects.INVISIBILITY, 2000, 0, true, false));
        cow.setInvulnerable(true);
        cow.refreshPositionAndAngles(stage.add(0,0,10),0,0);
        world.spawnEntity(cow);
    }

    private WerewolfEntity spawn(ServerWorld world, Vec3d position) {
        var mob = ModEntities.WEREWOLF.create(world);
        mob.setAiDisabled(true);
        mob.setPersistent();
        mob.refreshPositionAndAngles(position,0,0);
        mob.setHeadYaw(0);
        mob.setBodyYaw(0);
        world.spawnEntity(mob);
        return mob;
    }

    private void reset(double reach) {
        wolf.setVelocity(Vec3d.ZERO);
        wolf.refreshPositionAndAngles(stage,0,0);
        wolf.setHeadYaw(0);
        wolf.setBodyYaw(0);
        cow.refreshPositionAndAngles(stage.add(0,0,reach),0,0);
        wolf.setTarget(cow);
    }

    private void forest(ServerPlayerEntity player) {
        var world = player.getServerWorld();
        var forest = world.locateBiome(biome -> biome.isIn(BiomeTags.IS_FOREST),
                BlockPos.ofFloored(stage).add(256,0,0), 3200, 24, 64);
        if (forest == null) throw new IllegalStateException("No forest found");
        BlockPos biome = forest.getFirst();
        player.teleport(world,biome.getX()+.5,world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES,biome.getX(),biome.getZ())+3,
                biome.getZ()+.5,0,0);
        Vec3d spot = null;
        for (int x=-20;x<=20 && spot==null;x+=2) for (int z=-20;z<=20 && spot==null;z+=2) {
            var p = biome.add(x,0,z);
            world.getChunk(p);
            int y = world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES,p.getX(),p.getZ());
            p = p.withY(y);
            if (!world.getBiome(p).isIn(BiomeTags.IS_FOREST) || world.getBlockState(p.down()).isOf(Blocks.MOSS_BLOCK)
                    || !world.getFluidState(p.down()).isEmpty() || p.getSquaredDistance(BlockPos.ofFloored(stage)) < 10000
                    || !world.getBlockState(p.down()).isSideSolidFullSquare(world,p.down(),Direction.UP)) continue;
            var center = Vec3d.ofBottomCenter(p);
            if (world.isSpaceEmpty(new net.minecraft.util.math.Box(center.add(-.8,0,-.8),center.add(3.2,3.8,4.8))))
                spot = center;
        }
        if (spot == null) throw new IllegalStateException("No camera clearing found in forest");
        wolf.discard();
        cow.discard();
        world.setTimeOfDay(14300);
        player.teleport(world,spot.x+3,spot.y+1,spot.z+5,180,0);
        var testLight = BlockPos.ofFloored(spot.add(2,2,2));
        if (world.getBlockState(testLight).isAir()) world.setBlockState(testLight,
                Blocks.LIGHT.getDefaultState().with(net.minecraft.block.LightBlock.LEVEL_15,6));
        wolf = spawn(world,spot);
    }

    private void locomotion(ServerPlayerEntity player) {
        var world = player.getServerWorld();
        world.setTimeOfDay(13050);
        wolf = spawn(world,stage);
        cow = EntityType.COW.create(world);
        cow.setAiDisabled(true);
        cow.addStatusEffect(new net.minecraft.entity.effect.StatusEffectInstance(net.minecraft.entity.effect.StatusEffects.INVISIBILITY, 2000, 0, true, false));
        cow.setInvulnerable(true);
        cow.refreshPositionAndAngles(stage.add(0,0,22),0,0);
        world.spawnEntity(cow);
        wolf.setTarget(cow);
        wolf.setAiDisabled(false);
    }

    private void prepareCombatObserver(ServerPlayerEntity player) {
        var world = player.getServerWorld();
        cow.discard();
        player.changeGameMode(GameMode.SURVIVAL);
        player.setInvulnerable(false);
        player.getInventory().clear();
        player.getHungerManager().setFoodLevel(10);
        player.setHealth(20);
        player.teleport(world,stage.x,stage.y,stage.z+2.25,180,0);
        wolf = spawn(world,stage);
    }

    private void equip(ServerPlayerEntity player, net.minecraft.item.Item weapon, boolean oiled) {
        player.teleport(player.getServerWorld(),stage.x,stage.y,stage.z+2.25,180,0);
        player.getInventory().clear();
        player.getInventory().selectedSlot = 0;
        player.getInventory().setStack(0,weapon.getDefaultStack());
        if (oiled) {
            ((com.witchersbestiary.alchemy.OilPreferences) player).bestiary$autoOils(true);
            player.getInventory().setStack(1,ModItems.CURSED_OIL.getDefaultStack());
        }
        player.playerScreenHandler.sendContentUpdates();
        wolf.refreshPositionAndAngles(stage,0,0);
        wolf.setHealth(wolf.getMaxHealth());
        wolf.setVelocity(Vec3d.ZERO);
    }

    private void swordHit(ServerPlayerEntity player, String label) {
        float before = wolf.getHealth();
        player.attack(wolf);
        combat.add(label + " fully charged hit: " + (before - wolf.getHealth()) + " HP");
        if (player.getInventory().getStack(1).isOf(ModItems.CURSED_OIL)) {
            combat.add("Cursed oil charges after confirmed hit: " + com.witchersbestiary.alchemy.InventoryOils.charges(player.getInventory().getStack(1)));
        }
    }

    private void combatSigns(ServerPlayerEntity player) {
        var signs = com.witchersbestiary.signs.SignManager.state(player);
        for (var sign : com.witchersbestiary.signs.SignType.values()) signs.learn(sign);
        player.teleport(player.getServerWorld(),stage.x,stage.y,stage.z+2.25,180,0);
        player.lookAt(net.minecraft.command.argument.EntityAnchorArgumentType.EntityAnchor.EYES,wolf.getEyePos());
        wolf.setTarget(player);
        boolean windup = wolf.startAttack(Attack.REND);
        signs.select(com.witchersbestiary.signs.SignType.QUEN);
        boolean quen = com.witchersbestiary.signs.SignManager.cast(player,1);
        signs.select(com.witchersbestiary.signs.SignType.AARD);
        boolean aard = com.witchersbestiary.signs.SignManager.cast(player,2);
        combat.add("Rend started: " + windup + "; Quen cast: " + quen + "; Aard cast: " + aard
                + "; action after Aard: " + wolf.getAttack() + "; stun: " + com.witchersbestiary.combat.Stun.active(wolf));
        signs.select(com.witchersbestiary.signs.SignType.IGNI);
        boolean igni = com.witchersbestiary.signs.SignManager.cast(player,3);
        combat.add("Igni cast: " + igni + "; regeneration suppressed: " + wolf.regenerationSuppressed());
    }

    private void photo(MinecraftClient client,String name,Vec3d focus,Vec3d offset) {
        GriffinReview.camera(client,focus,offset);
        var camera = client.getCameraEntity();
        camera.prevYaw = camera.getYaw();
        queue(name);
    }

    private static void capture(MinecraftClient client, String name) {
        try (var frame = ScreenshotRecorder.takeScreenshot(client.getFramebuffer())) {
            frame.writeTo(Path.of("..", name + ".png"));
        } catch (java.io.IOException error) {
            throw new UncheckedIOException(error);
        }
    }

    private void queue(String name) {
        shot=name;
        renderDelay=2;
    }

    private void finish(MinecraftClient client) {
        try {
            Files.write(Path.of("..","animation-review.txt"),seen);
            Files.write(Path.of("..","gait-review.txt"),gaitFrames);
            Files.write(Path.of("..","combat-review.txt"),combat);
        } catch (java.io.IOException error) {
            throw new UncheckedIOException(error);
        }
        done = true;
        client.scheduleStop();
    }
}
