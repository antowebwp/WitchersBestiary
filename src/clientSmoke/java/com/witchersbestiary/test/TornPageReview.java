package com.witchersbestiary.test;

import com.witchersbestiary.client.notes.NoteScreen;
import com.witchersbestiary.notes.TornPageItem;
import com.witchersbestiary.registry.ModItems;
import java.io.IOException;
import java.nio.file.Path;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.ScrollableWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.client.util.ScreenshotRecorder;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.resource.DataConfiguration;
import net.minecraft.text.Text;
import net.minecraft.util.Hand;
import net.minecraft.world.Difficulty;
import net.minecraft.world.GameMode;
import net.minecraft.world.GameRules;
import net.minecraft.world.gen.GeneratorOptions;
import net.minecraft.world.gen.WorldPresets;
import net.minecraft.world.level.LevelInfo;

final class TornPageReview {
    private int ticks, phase, since;
    private boolean requested;

    void start() { ClientTickEvents.END_CLIENT_TICK.register(this::tick); }

    private void tick(MinecraftClient client) {
        if (++ticks > 1800) throw new IllegalStateException("Torn page client review timed out at phase " + phase);
        if (!requested && client.getOverlay() == null) {
            requested = true;
            client.options.pauseOnLostFocus = false;
            client.options.getViewDistance().setValue(3);
            client.options.getGuiScale().setValue(2);
            client.options.language = "ru_ru";
            client.getLanguageManager().setLanguage("ru_ru");
            client.createIntegratedServerLoader().createAndStart("NoteReview-" + System.currentTimeMillis(),
                    new LevelInfo("Torn Page Review", GameMode.CREATIVE, false, Difficulty.PEACEFUL,
                            true, new GameRules(), DataConfiguration.SAFE_MODE), new GeneratorOptions(23, false, false),
                    r -> r.get(RegistryKeys.WORLD_PRESET).get(WorldPresets.FLAT).createDimensionsRegistryHolder(), null);
        }
        if (client.player == null || client.getOverlay() != null) return;
        if (phase == 0) {
            var playerId = client.player.getUuid();
            var server = client.getServer();
            server.execute(() -> {
                var player = server.getPlayerManager().getPlayer(playerId);
                player.setStackInHand(Hand.MAIN_HAND, ModItems.TORN_PAGE.getDefaultStack());
                player.playerScreenHandler.sendContentUpdates();
            });
            next();
        } else if (phase == 1 && client.player.getMainHandStack().isOf(ModItems.TORN_PAGE)) {
            client.interactionManager.interactItem(client.player, Hand.MAIN_HAND);
            next();
        } else if (client.currentScreen instanceof NoteScreen screen && ticks - since >= 10) {
            switch (phase) {
                case 2 -> {
                    screen.children().stream().filter(TextFieldWidget.class::isInstance).map(TextFieldWidget.class::cast)
                            .findFirst().orElseThrow().setText("Записка из подвала");
                    type(screen, "Следы ведут к старому колодцу.\nПроверь его после заката.");
                    press(screen, "add");
                    type(screen, "Keep away from the well until dawn.");
                    press(screen, "save");
                    next();
                }
                case 3 -> {
                    if (TornPageItem.content(client.player.getMainHandStack()).pages().size() != 2) return;
                    capture(client, "draft.png");
                    press(screen, "finish");
                    next();
                }
                case 4 -> {
                    capture(client, "confirm.png");
                    press(screen, "finish");
                    next();
                }
                case 5 -> {
                    if (!TornPageItem.content(client.player.getMainHandStack()).finished()) return;
                    if (screen.children().stream().anyMatch(TextFieldWidget.class::isInstance))
                        throw new IllegalStateException("Sealed note still has a title editor");
                    client.options.getGuiScale().setValue(3);
                    client.onResolutionChanged();
                    pressLiteral(screen, "‹");
                    next();
                }
                case 6 -> {
                    var note = TornPageItem.content(client.player.getMainHandStack());
                    if (!note.title().equals("Записка из подвала") || !note.pages().getFirst().startsWith("Следы")
                            || !note.pages().get(1).startsWith("Keep")) throw new IllegalStateException("Wrong saved note payload");
                    capture(client, "finished.png");
                    System.out.println("Stage 23N GUI review passed");
                    next();
                    client.scheduleStop();
                }
                default -> { }
            }
        }
    }

    private void next() { phase++; since = ticks; }

    private static void type(NoteScreen screen, String value) {
        var box = screen.children().stream().filter(ScrollableWidget.class::isInstance)
                .map(ScrollableWidget.class::cast).findFirst().orElseThrow();
        screen.mouseClicked(box.getX() + 8, box.getY() + 8, 0);
        for (char character : value.toCharArray()) {
            if (character == '\n') screen.keyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER, 0, 0);
            else screen.charTyped(character, 0);
        }
    }

    private static void press(NoteScreen screen, String key) {
        pressLiteral(screen, Text.translatable("screen.witchersbestiary.note." + key).getString());
    }

    private static void pressLiteral(NoteScreen screen, String label) {
        var button = screen.children().stream().filter(ButtonWidget.class::isInstance).map(ButtonWidget.class::cast)
                .filter(candidate -> candidate.getMessage().getString().equals(label) && candidate.active)
                .findFirst().orElseThrow();
        screen.mouseClicked(button.getX() + 2, button.getY() + 2, 0);
    }

    private static void capture(MinecraftClient client, String file) {
        try (var image = ScreenshotRecorder.takeScreenshot(client.getFramebuffer())) {
            image.writeTo(Path.of("..", file));
        } catch (IOException error) {
            throw new IllegalStateException(error);
        }
    }
}
