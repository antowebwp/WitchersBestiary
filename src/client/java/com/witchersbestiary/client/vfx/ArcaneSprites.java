package com.witchersbestiary.client.vfx;

import net.minecraft.client.render.RenderLayer;
import net.minecraft.util.math.Vec3d;

import java.util.Locale;

record ArcaneSprites(SignSurface surface) {
    static final RenderLayer LAYER = SignSurface.layer("arcane_atmosphere");
    static final double TURN = Math.PI * 2;
    static final double GOLDEN_ANGLE = 2.39996323;
    private static final double INSET = .5 / 512;
    private static final int QUALITY = readQuality();

    enum Ink { MIST, AIR, FLARE }

    private static int readQuality() {
        return switch (System.getProperty("witchersbestiary.signVfxQuality",
                Boolean.getBoolean("witchersbestiary.fxLowDetail") ? "low" : "medium").toLowerCase(Locale.ROOT)) {
            case "low" -> 0;
            case "high" -> 2;
            default -> 1;
        };
    }

    static int detail(Vec3d origin, int low, int medium, int high) {
        return switch (origin.lengthSquared() > 25 * 25 ? 0 : QUALITY) {
            case 0 -> low;
            case 2 -> high;
            default -> medium;
        };
    }

    static double cycle(double time) {
        return time - Math.floor(time);
    }

    static Vec3d polar(double angle, double radius) {
        return new Vec3d(Math.cos(angle) * radius, 0, Math.sin(angle) * radius);
    }

    void card(Ink ink, Vec3d center, double width, double height, double rotation, double phase, int tint, double alpha) {
        if (center.lengthSquared() < .08 || alpha < 3) return;
        var normal = center.normalize();
        var right = PixelMesh.side(normal);
        var up = normal.crossProduct(right);
        double cos = Math.cos(rotation), sin = Math.sin(rotation);
        oriented(ink, center, right.multiply(cos).add(up.multiply(sin)).multiply(width * .5),
                up.multiply(cos).subtract(right.multiply(sin)).multiply(height * .5), phase, tint, alpha);
    }

    void oriented(Ink ink, Vec3d center, Vec3d right, Vec3d up, double phase, int tint, double alpha) {
        if (alpha < 3) return;
        double u = Math.floorMod((int)Math.floor(phase), 4) * .25;
        double v = ink.ordinal() * .25;
        int opacity = (int)Math.clamp(alpha, 0, 255);
        vertex(center.subtract(right).add(up), u+INSET, v+INSET, tint, opacity);
        vertex(center.subtract(right).subtract(up), u+INSET, v+.25-INSET, tint, opacity);
        vertex(center.add(right).subtract(up), u+.25-INSET, v+.25-INSET, tint, opacity);
        vertex(center.add(right).add(up), u+.25-INSET, v+INSET, tint, opacity);
    }

    private void vertex(Vec3d at, double u, double v, int color, int alpha) {
        surface.vertex(at, u, v, color >> 16 & 255, color >> 8 & 255, color & 255, alpha);
    }
}
