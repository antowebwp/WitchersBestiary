package com.witchersbestiary.client.vfx;

import net.minecraft.client.render.RenderLayer;
import net.minecraft.util.math.Vec3d;

final class QuenVeil {
    static final RenderLayer LAYER = SignSurface.layer("quen_veil_atmosphere");
    private static final double TURN = 2 * Math.PI;
    private static final int LONGITUDES = 28;
    private static final int LATITUDES = 14;

    private QuenVeil() {}

    static void shell(SignSurface surface, Vec3d center, int form, double width, double height,
                      double integrity, double age, double fade, boolean local) {
        boolean held = form == 4;
        double grow = .64 + .36 * Math.sin(Math.PI * .5 * PixelMesh.unit((age + .3) / 7));
        double r = (held ? 1.36 : Math.max(.69, width * .5 + .43)) * grow;
        double h = (held ? Math.max(1.36, height * .64) : height * .62) * grow;
        double flicker = integrity < .36 ? .78 + .22 * Math.sin(age * 1.6) : 1;
        double flow = age * (held ? .033 : .015);
        double warp = .034*Math.sin(age*.155);
        double surge = 1 + .19*Math.sin(age*(held ? .28 : .20));
        for (int j = local ? LATITUDES - 4 : 0; j < LATITUDES; j++) {
            double v0 = j / (double) LATITUDES, v1 = (j + 1.0) / LATITUDES;
            for (int i = 0; i < LONGITUDES; i++) {
                double u0 = i / (double) LONGITUDES, u1 = (i + 1.0) / LONGITUDES;
                int alpha = (int) ((local ? 66 : held ? 184 : 144) * fade * flicker * surge);
                put(surface, center, r, h, u0, v0, flow, warp, form, alpha);
                put(surface, center, r, h, u1, v0, flow, warp, form, alpha);
                put(surface, center, r, h, u1, v1, flow, warp, form, alpha);
                put(surface, center, r, h, u0, v1, flow, warp, form, alpha);
            }
        }
    }

    private static void put(SignSurface surface, Vec3d center, double r, double h, double u, double v,
                            double flow, double warp, int form, int alpha) {
        surface.vertex(point(center, r, h, u, v), u - flow + warp*Math.sin(v*TURN), v + flow * .37,
                255, form == 2 ? 255 : 224, form == 4 ? 170 : 133, alpha);
    }

    private static Vec3d point(Vec3d center, double r, double h, double u, double v) {
        double vertical = v * Math.PI;
        return center.add(r * Math.sin(vertical) * Math.cos(u * TURN), h * Math.cos(vertical),
                r * Math.sin(vertical) * Math.sin(u * TURN));
    }

    static void details(PixelMesh mesh, Vec3d center, int form, double height, double width,
                        double integrity, double age, double fade, boolean local) {
        if (form == 3) mesh.ring(center.add(0, -height * .5 + .06, 0), 1.9, .022, 0xf6c868, (int) (126 * fade), 42);
        if (integrity >= .63 || local || age < 5) return;
        double r = Math.max(.69, width * .5 + .43) + .014, h = height * .62 + .012;
        int cracks = 1 + (int) ((1 - integrity) * 5);
        for (int i = 0; i < cracks; i++) {
            double u = (i * .38197 + .13) % 1;
            double v = .25 + (i * .278 % .45);
            var from = point(center, r, h, u, v);
            int alpha = (int) (fade * (135 + 56 * Math.sin(age * .39 + i)));
            for (int j = 1; j <= 4; j++) {
                var to = point(center, r, h, u + (j % 2 == 0 ? -.018 : .019) + .008 * j, v + j * .032);
                mesh.bar(from, to, .010, .013, 0xffd66f, alpha);
                if (j == 2 || j == 4) {
                    var fork = point(center, r, h, u - .038 + j * .007, v + j * .035 + .035);
                    mesh.bar(to, fork, .007, .009, 0xffefd0, alpha);
                }
                from = to;
            }
            if ((age + i * 4.3) % 23 < 3)
                mesh.pixel(from.add(from.subtract(center).normalize().multiply(.07)), .029, 0xffedb2, alpha);
        }
    }

    static void reaction(PixelMesh mesh, Vec3d center, Vec3d incoming, int form, double radius,
                         double age, double opacity, boolean local) {
        double t = PixelMesh.unit(age / (form == 5 ? 10 : 8));
        int alpha = (int) (243 * opacity * (1 - .63 * t));
        if (form == 5) {
            double wave = radius * Math.sin(t * Math.PI / 2);
            for (int i = 0; i < 60; i++) {
                double a = i * TURN / 60, b = a + TURN / 60;
                var from = center.add(Math.cos(a) * wave, .19, Math.sin(a) * wave);
                var to = center.add(Math.cos(b) * wave, .19, Math.sin(b) * wave);
                mesh.bar(from, to, .040, .028, 0xffe6a3, alpha);
                if (i % 3 == 0) mesh.bar(from.add(0, .04, 0), from.add(-Math.cos(a) * .27,
                        .22 + .26 * (i % 7) / 7, -Math.sin(a) * .27), .019, .025, 0xffba57, alpha);
            }
            return;
        }
        if (form == 7) {
            for (int i = 0; i < 25; i++) {
                double dy = 1 - 2 * (i + .5) / 25;
                double a = i * 2.39996323;
                var ray = new Vec3d(Math.cos(a) * Math.sqrt(1-dy*dy), dy, Math.sin(a) * Math.sqrt(1-dy*dy));
                var at = center.add(ray.multiply(radius + t * .82)).add(0, -.67 * t * t, 0);
                if (local && at.y > center.y + .15) continue;
                mesh.bar(at, at.add(ray.multiply(.16 + .17*t)).add(.08, -.12, 0),
                        .035 * (1 - .7*t), .023, i % 3 == 0 ? 0xfff0cc : 0xe9a33b, alpha);
            }
            return;
        }
        var normal = incoming.lengthSquared() > .001 ? incoming.normalize() : new Vec3d(0, 0, 1);
        var side = PixelMesh.side(normal);
        var up = normal.crossProduct(side);
        var contact = center.add(normal.multiply(radius));
        if (local) contact = contact.add(0, -.34, 0);
        double wave = .07 + t * .60;
        for (int i = 0; i < 16; i++) {
            double a = i * TURN / 16, b = a + TURN / 16;
            var from = contact.add(side.multiply(Math.cos(a) * wave)).add(up.multiply(Math.sin(a) * wave));
            var to = contact.add(side.multiply(Math.cos(b) * wave)).add(up.multiply(Math.sin(b) * wave));
            mesh.bar(from, to, .023, .017, 0xffedb9, alpha);
            if (i % 3 == 0) mesh.pixel(from.add(normal.multiply(.13 + t * .30)), .027, 0xffc465, alpha);
        }
        if (t < .25) mesh.pixel(contact, .10 * (1 - 2*t), 0xffefc6, alpha);
    }
}
