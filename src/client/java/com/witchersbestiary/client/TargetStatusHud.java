package com.witchersbestiary.client;

import com.witchersbestiary.combat.TargetStatus;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.util.Identifier;

final class TargetStatusHud {
    private static final Identifier STUN = Identifier.of("witchersbestiary", "textures/mob_effect/stunned.png");

    static void register() {
        HudRenderCallback.EVENT.register((draw, delta) -> {
            var mc = MinecraftClient.getInstance();
            if (mc.options.hudHidden || mc.currentScreen != null || mc.player == null || mc.player.isSpectator()
                    || !(mc.targetedEntity instanceof TargetStatus target) || !mc.targetedEntity.isAlive()
                    || mc.targetedEntity.isInvisibleTo(mc.player)) return;
            int value = target.wb$status();
            if (value == 0) return;
            int x = draw.getScaledWindowWidth()/2, y = draw.getScaledWindowHeight()/2 + 17;
            int charges = value & 255, limit = value >>> 8 & 255, ticks = value >>> 16;
            if (charges > 0) {
                int left = x - limit*4;
                draw.fill(left-2,y-2,x+limit*4+1,y+6,0xc51b1915);
                for (int i=0; i<limit; i++) {
                    int u = left+i*8;
                    int color = i>=charges ? 0xff514e40 : charges==limit ? 0xffc4fa62 : 0xff80b650;
                    draw.fill(u,y,u+7,y+4,color);
                    if (i<charges) draw.fill(u+1,y,u+6,y+1,0xffedf9af);
                }
                y += 10;
            }
            if (ticks > 0) {
                draw.drawTexture(STUN,x-9,y,0,0,18,18,18,18);
                int width = Math.min(20,ticks);
                draw.fill(x-10,y+18,x+10,y+20,0xc51b1915);
                draw.fill(x-10,y+18,x-10+width,y+20,0xffd7c6ff);
            }
        });
    }
}
