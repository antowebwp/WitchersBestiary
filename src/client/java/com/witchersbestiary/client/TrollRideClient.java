package com.witchersbestiary.client;

import com.witchersbestiary.fist.RockTrollEntity;
import com.witchersbestiary.fist.TrollRideInput;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;

/** Context for the shared ability binding. Only key edges are sent. */
final class TrollRideClient {
    private static Held held;
    private static final Identifier PUNCH = Identifier.of("witchersbestiary", "textures/gui/troll_punch.png");
    private static final Identifier ROCK = Identifier.of("witchersbestiary", "textures/gui/troll_rock.png");

    private record Held(ClientPlayerEntity rider, RockTrollEntity troll) { }

    private TrollRideClient() {}

    static RockTrollEntity controlled(ClientPlayerEntity player) {
        return player != null && player.getVehicle() instanceof RockTrollEntity troll
                && troll.getControllingPassenger() == player ? troll : null;
    }

    static boolean input(ClientPlayerEntity player, KeyBinding binding, boolean pressed, boolean usable) {
        var troll = controlled(player);
        if (held != null) {
            boolean valid = usable && held.rider() == player && held.troll() == troll;
            if (!valid || !binding.isPressed()) {
                send(held.troll(), valid ? TrollRideInput.Action.RELEASE : TrollRideInput.Action.CANCEL);
                held = null;
            }
            return true;
        }
        if (troll == null) return false;
        if (usable && pressed) {
            send(troll, TrollRideInput.Action.START);
            if (binding.isPressed()) held = new Held(player, troll);
            else send(troll, TrollRideInput.Action.RELEASE);
        }
        return true;
    }

    static void clear() { held = null; }

    private static void send(RockTrollEntity troll, TrollRideInput.Action action) {
        if (ClientPlayNetworking.canSend(TrollRideInput.ID))
            ClientPlayNetworking.send(new TrollRideInput(troll.getId(), action));
    }

    static void render(DrawContext draw, MinecraftClient client, KeyBinding binding, RockTrollEntity troll) {
        int y = draw.getScaledWindowHeight() - 91;
        int x = draw.getScaledWindowWidth() / 2;
        line(draw, client, PUNCH, "punch", troll.punchCooldown(), troll.performingRideAttack(), x, y);
        line(draw, client, ROCK, "rock_throw", troll.rockCooldown(), troll.performingRideAttack(), x, y + 13);
        int preparation = troll.rockPreparation();
        if (preparation > 0) {
            draw.fill(x - 34, y + 26, x + 34, y + 29, 0xd0181715);
            draw.fill(x - 34, y + 26, x - 34 + preparation * 68 / 9, y + 29, 0xffc7aa72);
        } else {
            draw.drawCenteredTextWithShadow(client.textRenderer, binding.getBoundKeyLocalizedText(), x, y + 25, 0xffb7aea1);
        }
    }

    private static void line(DrawContext draw, MinecraftClient client, Identifier icon, String name,
                             int cooldown, boolean busy, int center, int y) {
        Text title = Text.translatable("ability.witchersbestiary.troll." + name);
        Text label = cooldown > 0
                ? Text.translatable("ability.witchersbestiary.cooldown", title, (cooldown + 19) / 20)
                : title;
        int left = center - (client.textRenderer.getWidth(label) + 14) / 2;
        draw.drawTexture(icon, left, y - 1, 0, 0, 11, 11, 11, 11);
        draw.drawTextWithShadow(client.textRenderer, label, left + 14, y,
                cooldown > 0 || busy ? 0xffaba39a : 0xffffe2ab);
    }
}
