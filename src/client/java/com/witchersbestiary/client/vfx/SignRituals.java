package com.witchersbestiary.client.vfx;

import net.minecraft.util.math.Vec3d;

final class SignRituals {
    private static final double TURN = Math.PI * 2;
    private static final double GOLDEN = 2.39996323;

    private SignRituals() {}

    static void flame(PixelMesh mesh, Vec3d origin, Vec3d direction, int form, double age, double fade) {
        double progress = PixelMesh.unit((age + .7) / 8);
        var axis = direction.multiply(1, 0, 1).normalize();
        var side = PixelMesh.side(axis);
        double reach = direction.length() * (.12 + .78 * Math.sqrt(progress));
        int[] heat = {0xb72d16, 0xf65220, 0xff8b23, 0xffc953, 0xfff6b0};
        int alpha = (int)(250 * fade);
        int bands = form == 1 ? 2 : 3;
        int cells = form == 1 ? 54 : 27;
        for (int band = 0; band < bands; band++) {
            for (int i = 0; i < cells; i++) {
                double u = i / (cells - 1.0);
                double angle = form == 1 ? u * TURN : (u - .5) * 1.22;
                double turbulence = Math.sin(angle * 7 - age * .48 + band * 1.63)
                        + .55 * Math.sin(angle * 13 + age * .27);
                if (turbulence < -.93 && (band == 0 || i % 5 == 0)) continue;
                var ray = form == 1 ? polar(angle, 1)
                        : axis.multiply(Math.cos(angle)).add(side.multiply(Math.sin(angle)));
                double distance = reach * (.72 - .22 * band + .063 * turbulence);
                var base = origin.add(ray.multiply(distance)).add(0, form == 1 ? -.42 : .07, 0);
                double height = (.30 + Math.max(0, turbulence + .15) * .55) * (1 - .48 * progress);
                double width = Math.min(.21, .085 + distance * (form == 1 ? .047 : .031)) * fade;
                for (int j = 0; j < 6; j++) {
                    double f = j / 5.0;
                    var at = base.add(0, height * f, 0).add(ray.multiply(.36 * f * f));
                    double size = width * (1.1 - .82 * f);
                    mesh.pixel(at, size, heat[Math.max(0, 4 - j - band)], alpha);
                }
                if (i % 6 == band) {
                    var tip = base.add(ray.multiply(.34 + progress * .59)).add(0, .22 + height, 0);
                    mesh.pixel(tip, .029 + .018 * fade, heat[3], alpha);
                }
            }
        }
        if (form == 1 && progress < .74) {
            for (int i = 0; i < 19; i++) {
                var spark = polar(i * GOLDEN, progress * (i % 5) * .22);
                mesh.pixel(origin.add(spark).add(0, -.31 + (i % 7) * .11, 0),
                        .105 * (1 - progress), heat[3 + i % 2], alpha);
            }
            mesh.ring(origin.add(0, -.46, 0), reach * .80, .019, heat[2], alpha / 3, 30);
        }
    }

    static void firestorm(PixelMesh mesh, Vec3d center, double radius, double age, double fade, boolean lowDetail) {
        var base = center.add(0, -.45, 0);
        double growth = .42 + .58 * PixelMesh.unit(age / 9.0);
        double reach = radius * growth;
        int alpha = (int) (fade * 235);
        mesh.ring(base, reach, .027, 0xff8537, alpha / 2, 36);
        for (int ribbon = 0; ribbon < 3; ribbon++) {
            int points = lowDetail ? 15 : 28;
            double phase = age * .28 + ribbon * TURN / 3;
            for (int i = 0; i < points; i++) {
                double rise = i / (points - 1.0);
                double angle = phase + rise * 3.8;
                double width = reach * (.94 - .55 * rise);
                double flutter = .93 + .07 * Math.sin(age * .5 + i * .7);
                var flame = base.add(polar(angle, width * flutter)).add(0, .12 + rise * 2.7, 0);
                mesh.pixel(flame, (.18 - .09 * rise) * growth, i % 4 == 0 ? 0xffed98 : 0xf56623, alpha);
                if (!lowDetail) {
                    var wake = base.add(polar(angle - .10, width * .98)).add(0, .13 + rise * 2.8, 0);
                    mesh.pixel(wake, (.15 - .08 * rise) * growth, 0xc63819, alpha * 2 / 3);
                }
            }
        }
        for (int i = 0; i < (lowDetail ? 12 : 23); i++) {
            double lift = ((age * .027 + i * .179) % 1);
            var ember = base.add(polar(i * GOLDEN + age * .10, reach * (.24 + i % 5 * .13))).add(0, lift * 3.4, 0);
            mesh.pixel(ember, .055 * (1 - lift * .65), 0xffcc62, (int) (alpha * (1 - lift)));
        }
    }

    static void air(PixelMesh mesh, Vec3d origin, Vec3d direction, int form, double age, double fade) {
        double t = PixelMesh.unit((age + .5) / 8);
        var axis = direction.normalize();
        var side = PixelMesh.side(axis);
        var up = axis.crossProduct(side);
        if (form == 3) {
            for (int i = 0; i < 45; i++) {
                double z = (i / 45.0 + 1 - t) % 1;
                double a = i * .57 + age * .82;
                double r = .16 + 1.46 * z;
                var p = origin.add(axis.multiply(z * direction.length()))
                        .add(side.multiply(r * Math.cos(a))).add(up.multiply(r * Math.sin(a) * .65));
                mesh.bar(p, p.add(axis.multiply(-.32)).add(side.multiply(Math.sin(a) * .19))
                        .add(up.multiply(-Math.cos(a) * .18)), .027, .036, i % 4 == 0 ? 0xf3fbff : 0x9adaf3, (int)(215 * fade));
            }
            return;
        }
        int rings = form == 1 ? 3 : 4;
        for (int i = 0; i < rings; i++) {
            double travel = Math.max(.06, t - i * .12);
            double radius = form == 1 ? direction.length() * travel : .25 + (form == 4 ? 1.3 : .75) * travel;
            var center = form == 1 ? origin.add(0, -.78 + i * .12, 0)
                    : origin.add(axis.multiply(direction.length() * travel));
            for (int j = 0; j < 24; j++) {
                double a = j * TURN / 24;
                double b = a + .19;
                var from = form == 1 ? center.add(polar(a, radius))
                        : center.add(side.multiply(Math.cos(a) * radius)).add(up.multiply(Math.sin(a) * radius * .75));
                var to = form == 1 ? center.add(polar(b, radius))
                        : center.add(side.multiply(Math.cos(b) * radius)).add(up.multiply(Math.sin(b) * radius * .75));
                mesh.bar(from, to, (.046 - i * .007), .027, i == 0 ? 0xdbf8ff : 0x87bedb, (int)((190 - 32 * i) * fade));
                if (j % 4 == 0) mesh.bar(from, from.add(axis.multiply(-.31 - travel * .4)),
                        .026, .028, 0xd7eaf6, (int)(153 * fade));
            }
        }
    }

    static void spectral(PixelMesh mesh, Vec3d feet, boolean materialize, double size, double age, double fade) {
        double t = PixelMesh.unit((age + .2) / (materialize ? 13 : 8));
        int alpha = (int) ((materialize ? 234 : 150) * fade * (1 - .39 * t));
        if (!materialize) {
            mesh.ring(feet, size * (.19 + .56*t), .017, 0xe1a2f6, alpha, 26);
            for (int i = 0; i < 6; i++)
                mesh.pixel(feet.add(polar(i * GOLDEN, .17 + .49*t)).add(0, .14*t, 0), .021, 0xdd94ff, alpha);
            return;
        }
        for (int strand = 0; strand < 4; strand++) {
            double angle = strand * TURN / 4 + t * 1.8;
            var prior = feet.add(polar(angle, size * (1.7 - t)));
            for (int i = 1; i <= 12; i++) {
                double u = i / 12.0;
                var at = feet.add(polar(angle + 1.9*u, size * (1.7 - t) * (1 - .66*u)))
                        .add(0, u * (1.65 + t * .70), 0);
                if (u < .22 + 1.1*t)
                    mesh.bar(prior, at, .024 - u*.010, .015,
                            i % 3 == 0 ? 0xf6d8ff : 0xb860f0, alpha);
                if (i % 4 == 0) mesh.pixel(at.add(polar(angle, .24*t)), .033 * (1 - .5*t), 0xe5b7ff, alpha);
                prior = at;
            }
        }
        mesh.ring(feet.add(0, .045, 0), size * (.42 + 1.8*t), .026, 0xe3adff, alpha, 38);
        mesh.ring(feet.add(0, .36 + 1.51*t, 0), size * (1.25 - .4*t), .019, 0xf3cbff, alpha, 26);
    }

    static void mind(PixelMesh mesh, Vec3d head, Vec3d caster, int form, double age, double fade, boolean miss) {
        double formation = PixelMesh.unit((age + .5) / 5);
        var axis = head.subtract(caster).normalize();
        if (axis.lengthSquared() < .5) axis = new Vec3d(0, 0, 1);
        var side = PixelMesh.side(axis);
        var up = axis.crossProduct(side);
        double radius = (.17 + .17*formation) * (1 + .055*Math.sin(age*.22));
        int color = miss ? 0x779982 : form >= 2 ? 0x8cbb9a : 0xc3e7c2;
        int alpha = (int) ((miss ? 118 : 195) * fade * (.40 + .60*formation));
        var peak = head.add(up.multiply(-radius));
        var left = head.add(side.multiply(-radius)).add(up.multiply(radius * .62));
        var right = head.add(side.multiply(radius)).add(up.multiply(radius * .62));
        mesh.bar(peak, left, .018, .013, color, alpha);
        mesh.bar(right, peak, .018, .013, color, alpha);
        if (!miss) {
            mesh.bar(left, right, .018, .013, color, alpha);
            mesh.bar(left.lerp(peak, .51), right.lerp(peak, .51), .011, .012, 0xe1f6da, alpha);
            mesh.pixel(head, .039 + .018*Math.sin(age*.35), 0xd7f0cc, alpha);
            if (age < 11) mesh.ring(head, .14 + age*.046, .014, color, alpha * 2 / 3, 32);
        }
        if (age > 9) return;
        for (int i = 0; i < 11; i++) {
            double t = PixelMesh.unit((age+.35) / 5 - i * .054);
            if (t <= 0) break;
            var at = caster.lerp(head, t).add(side.multiply(Math.sin(t * TURN + i*.27) * .115 * (1-t)));
            var step = at.subtract(axis.multiply(Math.min(.11, caster.distanceTo(at))));
            mesh.bar(step, at, .013, .011, color, alpha * (12-i) / 12);
        }
    }

    static void ice(PixelMesh mesh, Vec3d feet, double size, double age, double fade) {
        double growth = PixelMesh.unit((age + 1) / 7);
        int alpha = (int)(247 * fade);
        mesh.ring(feet, .89 * size, .027, 0xb5ecff, alpha, 24);
        for (int i = 0; i < 9; i++) {
            var root = feet.add(polar(GOLDEN * i, size * (.45 + .08 * (i % 5))));
            double h = (.46 + .15 * (i % 5)) * growth;
            for (int n = 0; n < 7; n++) {
                double step = n / 7.0;
                var p = root.add(0, h * step, 0).add(polar(i * GOLDEN, step * .22));
                mesh.pixel(p, (.125 - .096 * step) * (.5 + .5 * growth) * fade,
                        n < 2 ? 0x467db7 : n < 5 ? 0x81cdeb : 0xcfedff, alpha);
            }
            double scatter = (age * .033 + i * .17) % 1;
            mesh.pixel(root.add(0, .13 + scatter * .95, 0).add(polar(i * GOLDEN, scatter * .23)),
                    .029 * fade, 0xc9f4ff, alpha);
        }
    }

    private static Vec3d polar(double angle, double radius) {
        return new Vec3d(Math.cos(angle) * radius, 0, Math.sin(angle) * radius);
    }
}
