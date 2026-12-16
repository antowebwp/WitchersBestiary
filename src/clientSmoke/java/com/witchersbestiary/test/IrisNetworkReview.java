package com.witchersbestiary.test;

import com.witchersbestiary.client.vfx.IrisFx;
import com.witchersbestiary.equipment.armory.IrisItem;
import com.witchersbestiary.equipment.armory.LegendaryAbilities;
import com.witchersbestiary.registry.ModItems;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.client.gui.screen.multiplayer.ConnectScreen;
import net.minecraft.client.network.ServerAddress;
import net.minecraft.client.network.ServerInfo;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.client.util.ScreenshotRecorder;
import org.lwjgl.glfw.GLFW;

final class IrisNetworkReview {
    private static final InputUtil.Key ATTACK = InputUtil.Type.MOUSE.createFromCode(GLFW.GLFW_MOUSE_BUTTON_LEFT);
    private boolean connecting, finished;
    private int ticks, phase, age;
    private String capture;

    void start(String address) {
        ClientTickEvents.END_CLIENT_TICK.register(client -> tick(client, address));
        HudRenderCallback.EVENT.register((draw, counter) -> {
            if (capture == null) return;
            try (var image = ScreenshotRecorder.takeScreenshot(MinecraftClient.getInstance().getFramebuffer())) {
                image.writeTo(Path.of("..", capture + ".png"));
                capture = null;
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        });
    }

    private void tick(MinecraftClient client, String address) {
        if (finished) return;
        if (++ticks > 2800) throw new IllegalStateException("Iris review timed out in phase " + phase);
        if (!connecting && client.currentScreen instanceof TitleScreen && client.getOverlay() == null) {
            connecting = true;
            client.options.pauseOnLostFocus = false;
            client.options.getMaxFps().setValue(45);
            client.options.getViewDistance().setValue(4);
            client.options.getGamma().setValue(.65);
            ConnectScreen.connect(client.currentScreen, client, ServerAddress.parse(address),
                    new ServerInfo("Iris test", address, ServerInfo.ServerType.OTHER), false, null);
        }
        if (client.player == null || client.world == null || client.currentScreen != null
                || !Files.exists(Path.of("../ready.txt"))) return;

        if (client.getSession().getUsername().equals("IrisCaster")) {
            chargeAndStrike(client);
        } else {
            if (Files.exists(Path.of("../picked-up.txt")) && !Files.exists(Path.of("../rejoined.txt"))) {
                if (IrisItem.charge(client.player.getMainHandStack()) == 4) {
                    if (phase == 3) record("rejoined", "Observer rejoined with the transferred charge at 100%.");
                    else if (phase == 2) {
                        phase = 3;
                        client.world.disconnect();
                        client.disconnect(new TitleScreen());
                        connecting = false;
                        return;
                    }
                }
            } else if (phase == 2 && IrisItem.charge(client.player.getMainHandStack()) == 4) {
                record("picked-up", "Observer picked up the dropped Iris with charge still at 100%.");
            }
            for (var player : client.world.getPlayers()) {
                if (!player.getGameProfile().getName().equals("IrisCaster")) continue;
                if (phase == 0 && IrisItem.charge(player.getMainHandStack()) == 4) {
                    capture = "iris-full-observer";
                    phase = 1;
                }
                if (phase == 1 && IrisFx.followThrough(player.getId()) > .3f) {
                    capture = "iris-special";
                    phase = 2;
                    record("observer", "Full charge synchronized to remote equipment and special animation received.");
                }
            }
        }
        if (Files.exists(Path.of("../done.txt"))) {
            finished = true;
            client.scheduleStop();
        }
    }

    private void chargeAndStrike(MinecraftClient client) {
        var stack = client.player.getMainHandStack();
        if (!stack.isOf(ModItems.IRIS)) return;
        if (++age % 3 == 0) KeyBinding.setKeyPressed(ATTACK, false);
        int charge = IrisItem.charge(stack);
        switch (phase) {
            case 0 -> {
                if (age == 20) capture = "iris-normal";
                if (age > 30 && age % 16 == 0) pressAttack();
                if (charge == 4) {
                    phase = 1;
                    age = 0;
                }
            }
            case 1 -> {
                if (age == 18) capture = "iris-full";
                if (age == 30) ClientPlayNetworking.send(LegendaryAbilities.Activate.INSTANCE);
                if (age == 34) pressAttack();
                if (charge == 0 && client.player.getHealth() <= 18.01f) {
                    record("caster", "Four Better Combat strikes charged the saber; fifth attack spent full charge and 2 HP.");
                    phase = 2;
                    age = 0;
                }
            }
            case 2 -> {
                if (age > 16 && charge < 4 && age % 16 == 0) pressAttack();
                if (charge == 4) {
                    client.player.dropSelectedItem(false);
                    record("dropped", "Caster dropped the recharged saber through the normal item-drop packet.");
                    phase = 3;
                }
            }
            default -> { }
        }
    }

    private static void pressAttack() {
        KeyBinding.setKeyPressed(ATTACK, true);
        KeyBinding.onKeyPressed(ATTACK);
    }

    private static void record(String name, String content) {
        try {
            Files.writeString(Path.of("..", name + ".txt"), content + "\n");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
