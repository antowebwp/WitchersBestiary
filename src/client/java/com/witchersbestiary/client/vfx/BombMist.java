package com.witchersbestiary.client.vfx;

import com.witchersbestiary.alchemy.BombVfx;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.minecraft.util.math.Vec3d;

final class BombMist {
    private BombMist() {}

    static void render(WorldRenderContext context, BombVfx.Cue cue, Vec3d center, double age,
                       double remaining, boolean coarse) {
        int color = switch (cue.type()) {
            case GRAPESHOT, IGNITION, FIRE -> 0xb58260;
            case MOON_DUST, FROST -> 0x98c9e5;
            case SAMUM -> 0xffe6af;
            case GAS -> 0xa6ad60;
            case POISON -> 0x829e62;
            case ANTIMAGIC -> 0x9ebfb3;
            default -> 0;
        };
        if (color == 0) return;
        var surface = new SignSurface(context.consumers().getBuffer(SignSurface.layer("arsenal_mist")),
                context.matrixStack().peek().getPositionMatrix());
        var forward = center.normalize();
        var right = PixelMesh.side(forward);
        var up = forward.crossProduct(right).normalize();
        double fade = PixelMesh.unit(remaining / 9);
        if (cue.type() == BombVfx.Kind.SAMUM && age < 5) {
            double flash = PixelMesh.unit((5 - age) / 5);
            billboard(surface, center.add(0, .34, 0), right, up, .45 + age*.29, 0xfff1c8, (int)(215*flash), 0);
        }
        int count = coarse ? 4 : 9;
        for (int i = 0; i < count; i++) {
            double spin = i*2.39996 + age*.029 + (cue.seed() & 31)*.17;
            double reach = cue.radius()*.77*Math.sqrt((i+.5)/count);
            var position = center.add(Math.cos(spin)*reach, .24 + .37*Math.sin(age*.12+i),
                    Math.sin(spin)*reach);
            double size = (.55 + .17*Math.sin(i*3.1+age*.12)) * (coarse ? 1.18 : 1);
            billboard(surface, position, right, up, size, color, (int)(126*fade), ((int)(age/4)+i)%4);
        }
    }

    private static void billboard(SignSurface out, Vec3d center, Vec3d right, Vec3d up,
                                  double size, int color, int alpha, int frame) {
        var horizontal = right.multiply(size);
        var vertical = up.multiply(size*.7);
        double u0 = (frame*32+.5)/128, u1 = (frame*32+31.5)/128;
        int red = color >> 16 & 255, green = color >> 8 & 255, blue = color & 255;
        out.vertex(center.subtract(horizontal).add(vertical), u0, .015625, red, green, blue, alpha);
        out.vertex(center.subtract(horizontal).subtract(vertical), u0, .984375, red, green, blue, alpha);
        out.vertex(center.add(horizontal).subtract(vertical), u1, .984375, red, green, blue, alpha);
        out.vertex(center.add(horizontal).add(vertical), u1, .015625, red, green, blue, alpha);
    }
}
