package com.witchersbestiary.test;

import com.witchersbestiary.client.signs.SignsClient;
import com.witchersbestiary.combat.Stun;
import com.witchersbestiary.entity.ModEntities;
import com.witchersbestiary.registry.ModItems;
import com.witchersbestiary.signs.SignManager;
import com.witchersbestiary.signs.SignPackets;
import com.witchersbestiary.signs.SignType;
import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.util.ScreenshotRecorder;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.resource.DataConfiguration;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.Difficulty;
import net.minecraft.world.GameMode;
import net.minecraft.world.GameRules;
import net.minecraft.world.gen.GeneratorOptions;
import net.minecraft.world.gen.WorldPresets;
import net.minecraft.world.level.LevelInfo;

final class CombatRegressionReview {
    private int age, stage, delay;
    private double wolfStart;
    private boolean launched, done;
    private com.witchersbestiary.entity.monster.WerewolfEntity wolf;

    void start() {
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
    }

    private void tick(MinecraftClient client) {
        if (done) return;
        try {
            if (++age > 1600) throw new IllegalStateException("Combat review timed out in stage " + stage);
            if (!launched && client.getOverlay() == null) {
                launched = true;
                client.options.pauseOnLostFocus = false;
                client.options.getViewDistance().setValue(5);
                client.createIntegratedServerLoader().createAndStart("CombatRegression",
                        new LevelInfo("Combat Regression", GameMode.SURVIVAL, false, Difficulty.NORMAL, true,
                                new GameRules(), DataConfiguration.SAFE_MODE), new GeneratorOptions(22, false, false),
                        r -> r.get(RegistryKeys.WORLD_PRESET).get(WorldPresets.FLAT).createDimensionsRegistryHolder(), null);
            }
            if (client.player == null || client.currentScreen != null || client.getServer() == null) return;
            var server = client.getServer();
            var player = server.getPlayerManager().getPlayerList().getFirst();
            switch (stage) {
                case 0 -> {
                    server.submit(() -> {
                        var world = player.getServerWorld();
                        var feet = player.getBlockPos();
                        world.setTimeOfDay(17500);
                        world.getGameRules().get(GameRules.DO_DAYLIGHT_CYCLE).set(false, server);
                        world.getGameRules().get(GameRules.DO_MOB_SPAWNING).set(false, server);
                        for (int z=0;z<=16;z++) for (int x=-3;x<=3;x++)
                            world.setBlockState(feet.add(x,-1,z),Blocks.SMOOTH_QUARTZ.getDefaultState());
                        for (int y=0;y<4;y++) for (int x=-3;x<=3;x++)
                            world.setBlockState(feet.add(x,y,16),Blocks.RED_CONCRETE.getDefaultState());
                        player.setStackInHand(Hand.MAIN_HAND, ModItems.BOMBS.get(2).getDefaultStack());
                        var state=SignManager.state(player);
                        state.learn(SignType.AARD);
                        state.select(SignType.AARD);
                        var tree=net.puffish.skillsmod.api.SkillsAPI.getCategory(Identifier.of("witchersbestiary","mastery_of_signs")).orElseThrow();
                        tree.unlock(player);
                        tree.getSkill("aard_technique").orElseThrow().unlock(player);
                        SignManager.sync(player);
                        SignManager.syncMastery(player);
                    }).join();
                    delay=0;
                    stage++;
                }
                case 1 -> {
                    client.player.setYaw(0);
                    client.player.setPitch(0);
                    if (++delay<20 || !client.player.getMainHandStack().isOf(ModItems.BOMBS.get(2))) return;
                    capture(client,"samum-before");
                    client.player.setPitch(89);
                    server.submit(() -> player.setPitch(89)).join();
                    delay=0;
                    stage++;
                }
                case 2 -> {
                    if (++delay<4) return;
                    client.interactionManager.interactItem(client.player,Hand.MAIN_HAND);
                    stage++;
                }
                case 3 -> {
                    if (!client.player.hasStatusEffect(StatusEffects.BLINDNESS)) return;
                    client.player.setPitch(0);
                    delay=0;
                    stage++;
                }
                case 4 -> {
                    if (++delay<7) return;
                    if (!client.player.hasStatusEffect(StatusEffects.BLINDNESS)) throw new IllegalStateException("Blindness ended before capture");
                    capture(client,"samum-blind");
                    stage++;
                }
                case 5 -> {
                    if (client.player.hasStatusEffect(StatusEffects.BLINDNESS)) return;
                    capture(client,"samum-after");
                    SignsClient.send(5,SignType.AARD.ordinal()*16+4);
                    delay=0;
                    stage++;
                }
                case 6 -> {
                    if (++delay<12) return;
                    server.submit(() -> {
                        var world=player.getServerWorld();
                        wolf=ModEntities.WEREWOLF.create(world);
                        var pos=player.getPos().add(0,0,4);
                        wolf.refreshPositionAndAngles(pos.x,pos.y,pos.z,180,0);
                        wolf.setTarget(player);
                        world.spawnEntity(wolf);
                        wolfStart=wolf.getZ();
                        if (!SignManager.cast(player,1) || !Stun.active(wolf) || wolf.getVelocity().lengthSquared()==0)
                            throw new IllegalStateException("Live special Aard did not stun and push the werewolf");
                    }).join();
                    delay=0;
                    stage++;
                }
                case 7 -> {
                    if (++delay<6) return;
                    if (!server.submit(() -> Stun.active(wolf) && wolf.getZ()>wolfStart+.1).join())
                        throw new IllegalStateException("Werewolf did not move while stunned");
                    capture(client,"aard-stunned");
                    stage++;
                }
                case 8 -> {
                    if (server.submit(() -> Stun.active(wolf)).join()) return;
                    capture(client,"aard-recovered");
                    Files.writeString(Path.of("combat-review.txt"), "Samum projectile blinded its thrower in first person. Unlocked Aard pushed and stunned the werewolf, then expired.\n");
                    done=true;
                    client.scheduleStop();
                }
                default -> throw new IllegalStateException("Unexpected review stage");
            }
        } catch (Exception failure) {
            failure.printStackTrace();
            done=true;
            client.scheduleStop();
        }
    }

    private static void capture(MinecraftClient client,String name) throws java.io.IOException {
        try (var image=ScreenshotRecorder.takeScreenshot(client.getFramebuffer())) {
            image.writeTo(Path.of(name+".png"));
        }
    }
}
