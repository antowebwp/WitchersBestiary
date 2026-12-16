package com.witchersbestiary.client.vfx;

import com.witchersbestiary.alchemy.BombVfx;
import net.minecraft.util.math.Vec3d;

final class BombVolumes {
    private static final int[] MOON = {0xeff8ff, 0xa9d0e6, 0x7d9bb8, 0x596e89};
    private static final int[] GAS = {0xd4d56a, 0xb4be48, 0x8f9e3a, 0x707e31};
    private static final int[] SMOKE = {0x7f6457, 0x6f5551, 0x514951, 0x403840};
    private static final int[] FIRE = {0xffef9f, 0xffb332, 0xe96a1d, 0xaa3c20};

    private BombVolumes() {}

    static void render(PixelMesh mesh, BombVfx.Cue cue, Vec3d center, double age, double remaining, boolean coarse) {
        double phase = (cue.seed() & 255) * .0245;
        double radius = cue.radius();
        switch (cue.type()) {
            case GRAPESHOT -> wave(mesh, center, radius, age, 11, 0xffc583, coarse);
            case MOON_DUST -> cloud(mesh, center, radius, age, remaining, phase, MOON, false, coarse);
            case GAS -> cloud(mesh, center, radius, age, remaining, phase, GAS, true, coarse);
            case SAMUM -> {
                samum(mesh, center.add(0,.34,0), age, phase, coarse);
                wave(mesh, center, radius, age, 10, 0xffecb4, coarse);
                if (age > 4) cloud(mesh, center, radius, age, remaining, phase,
                        new int[]{0xf1e2bb, 0xcdbc98, 0x9e8e78, 0x796c61}, false, true);
            }
            case IGNITION -> ignition(mesh, center, radius, age, phase, coarse);
            case SUPPRESSION -> suppression(mesh, center, age, remaining, 0xc6e8ff);
            case MAGIC_LOCK -> suppression(mesh, center, age, remaining, 0xb6dfc9);
            case FIRE -> {
                ignition(mesh, center, radius, age, phase, coarse);
                if (age >= 10) fireField(mesh, center, radius, age, remaining, phase, coarse);
            }
            case POISON -> cloud(mesh, center, radius, age, remaining, phase,
                    new int[]{0xa3bd74, 0x839658, 0x566e47, 0x435842}, true, coarse);
            case FROST -> {
                wave(mesh, center, radius, age, 14, 0xaae9fa, coarse);
                cloud(mesh, center, radius, age, remaining, phase, MOON, false, coarse);
            }
            case FROZEN -> shards(mesh, center, radius, age, remaining);
            case ANTIMAGIC -> antimagneticField(mesh, center, radius, age, remaining, phase, coarse);
        }
    }

    private static void wave(PixelMesh mesh, Vec3d center, double radius, double age, int life, int color, boolean coarse) {
        if (age > life) return;
        double t = PixelMesh.unit(age / life);
        double reach = radius * Math.sqrt(t);
        mesh.ring(center.add(0,.07,0), reach, .04 * (1 - t), color,
                (int)(210 * (1 - t)), coarse ? 16 : 32);
        mesh.ring(center.add(0,.2,0), reach * .79, .025, color, (int)(85 * (1 - t)), coarse ? 12 : 24);
    }

    private static void cloud(PixelMesh mesh, Vec3d center, double radius, double age, double remaining, double phase,
                              int[] colors, boolean gas, boolean coarse) {
        double grow = gas ? 1 : Math.sqrt(PixelMesh.unit((age + 1) / 12));
        double fade = PixelMesh.unit(remaining / (gas ? 12 : 14));
        int total = coarse ? 11 : 21;
        for (int i = 0; i < total; i++) {
            double swirl = phase + i*2.39996 + age*(.021 + (i % 4)*.006);
            double distance = radius * .9 * grow * Math.sqrt((i+.2)/total);
            double lift = gas ? .43 + .22*Math.sin(age*.11 + i*1.2)
                    : .11 + .66*Math.sin(Math.PI*PixelMesh.unit((age+i*.22)/37)) * (1 - i/(double)total);
            var p = center.add(Math.cos(swirl)*distance, lift, Math.sin(swirl)*distance);
            double size = (gas ? .29 : .18) + .093*Math.sin(i*3.3 + age*.14);
            puff(mesh, p, size * (.61 + grow*.61), colors, i, (int)(fade*(gas ? 134 : 94)), swirl, coarse);
            if (!gas && !coarse) {
                double motes = (age*.14 + i*.61) % 1;
                mesh.pixel(p.add(Math.cos(i)*motes*.47, .52*(1-motes), Math.sin(i)*motes*.47),
                        .024, 0xe9f9ff, (int)(212*fade));
            }
        }
        if (gas) mesh.ring(center.add(0,.045,0), radius, .022, colors[0], (int)(93*fade), coarse ? 14 : 32);
    }

    private static void fireField(PixelMesh mesh, Vec3d center, double radius, double age, double remaining,
                                  double phase, boolean coarse) {
        int count = coarse ? 9 : 18;
        double fade = PixelMesh.unit(remaining / 9);
        mesh.ring(center.add(0,.045,0), radius, .026, 0xea8b51, (int)(109 * fade), count * 2);
        for (int i = 0; i < count; i++) {
            double theta = phase + i * 2.39996;
            double distance = radius * Math.sqrt((i + .4) / count);
            var root = center.add(Math.cos(theta) * distance, .07, Math.sin(theta) * distance);
            double t = (age * .068 + i * .381) % 1;
            double height = (.25 + .68 * Math.sin(Math.PI * t)) * fade;
            var middle = root.add(.07 * Math.cos(theta), height * .54, .07 * Math.sin(theta));
            var tip = middle.add(.12 * Math.cos(theta), height * .46, .12 * Math.sin(theta));
            mesh.bar(root, middle, .087, .069, FIRE[i%3], (int)(200 * fade));
            mesh.bar(middle, tip, .043, .033, FIRE[2 + i%2], (int)(159 * fade));
            mesh.pixel(tip.add(0,t*.53,0), .024, 0xffcc79, (int)(183 * (1-t) * fade));
            if (!coarse && i % 3 == 0)
                puff(mesh, root.add(.2*t, .4+t, 0), .18+.14*t, SMOKE, i, (int)(81*(1-t)*fade), theta, false);
        }
    }

    private static void shards(PixelMesh mesh, Vec3d center, double width, double age, double remaining) {
        int alpha = (int)(220 * PixelMesh.unit(remaining / 9));
        for (int i = 0; i < 7; i++) {
            double angle = i * 2.39996;
            var direction = new Vec3d(Math.cos(angle), 0, Math.sin(angle));
            var root = center.add(direction.multiply(width * .38));
            var tip = root.add(direction.multiply(.19)).add(0, .26 + (i%4)*.11, 0);
            mesh.bar(root, tip, .051, .044, 0x83cee9, alpha);
            mesh.bar(root.add(0,.13,0), tip, .021, .021, 0xd8f7ff, alpha);
        }
        mesh.ring(center.add(0,.06,0), width*.6, .022, 0xc4edff, alpha, 16);
    }

    private static void antimagneticField(PixelMesh mesh, Vec3d center, double radius, double age,
                                           double remaining, double phase, boolean coarse) {
        var metals = new int[]{0xc2ded0, 0x97b8ae, 0x698981, 0x506961};
        int count = coarse ? 10 : 20;
        double fade = PixelMesh.unit(remaining / 10);
        mesh.ring(center.add(0,.065,0), radius, .024, metals[1], (int)(150 * fade), count*2);
        for (int i = 0; i < count; i++) {
            double theta = phase + i * 2.39996 + age*.016;
            double t = (age*.052 + i*.371) % 1;
            double r = radius * (.15 + .78 * Math.sqrt((i+.5)/count)) * (1 - .34*t);
            var p = center.add(Math.cos(theta)*r, .12 + .84*(1-t), Math.sin(theta)*r);
            var q = p.add(-.09*Math.cos(theta), -.11, -.09*Math.sin(theta));
            mesh.bar(p, q, .019, .025, metals[i%4], (int)(225*(1-t)*fade));
            if (!coarse && i%4 == 0)
                puff(mesh, q, .23+.09*t, metals, i, (int)(79*fade), theta, false);
        }
    }

    private static void puff(PixelMesh mesh, Vec3d p, double size, int[] colors, int index, int alpha, double angle, boolean coarse) {
        if (!coarse) {
            GrapeshotVolume.puff(mesh, p, size, angle, colors, index, alpha);
            return;
        }
        mesh.bar(p.add(0,-size*.68,0), p.add(0,size*.72,0), size*1.36, size, colors[index%4], alpha);
        mesh.bar(p.add(size*.3,0,-size*.28), p.add(size*.16,size*1.33,-size*.31),
                size*.75, size*.67, colors[(index+1)%4], alpha);

    }

    private static void samum(PixelMesh mesh, Vec3d center, double age, double phase, boolean coarse) {
        double flash = PixelMesh.unit((6.5 - age) / 5);
        mesh.pixel(center, (.24 + age*.045)*flash, 0xfff9d2, 255);
        int rays = coarse ? 8 : 15;
        for (int i = 0; i < rays; i++) {
            double theta = phase + i*2.39996;
            var direction = new Vec3d(Math.cos(theta), (i % 7 - 2)*.29, Math.sin(theta)).normalize();
            double distance = (.20 + age*.24) * (1 + .38*Math.sin(i*4.2));
            var root = center.add(direction.multiply(distance*.34));
            var middle = center.add(direction.multiply(distance));
            var tip = center.add(direction.multiply(distance+.31*flash));
            mesh.bar(root,middle,.062*flash,.046*flash, i%3 == 0 ? 0xffd16a : 0xfff7d4, 255);
            mesh.bar(middle,tip,.027*flash,.024*flash,0xffde8b,255);
            mesh.pixel(tip.add(direction.multiply(.14)), .027*flash, 0xffefa4, 255);
        }
    }

    private static void suppression(PixelMesh mesh, Vec3d center, double age, double remaining, int color) {
        int alpha = (int)(214*PixelMesh.unit(remaining/9));
        double angle = age*.075;
        var right = new Vec3d(Math.cos(angle),0,Math.sin(angle));
        var top = center.add(0,.23,0);
        var bottom = center.add(0,-.19,0);
        var left = center.subtract(right.multiply(.18));
        var edge = center.add(right.multiply(.18));
        mesh.bar(top,left,.028,.028,color,alpha);
        mesh.bar(left,bottom,.028,.028,color,alpha);
        mesh.bar(bottom,edge,.028,.028,color,alpha);
        mesh.bar(edge,top,.028,.028,color,alpha);
        mesh.bar(left.add(0,-.17,0),edge.add(0,.19,0),.031,.031,color,alpha);
    }

    private static void ignition(PixelMesh mesh, Vec3d center, double radius, double age, double phase, boolean coarse) {
        int tongues = coarse ? 12 : 23;
        for (int i = 0; i < tongues; i++) {
            double theta = phase + i*2.39996;
            double radial = Math.sqrt((i+.4)/tongues);
            double t = (age - radial*4.4) / (7 + i%3);
            double f = Math.sin(Math.PI*PixelMesh.unit(t));
            var root = center.add(Math.cos(theta)*radius*.88*radial,-.23,Math.sin(theta)*radius*.88*radial);
            if (t > 0 && t < 1) {
                double height = (.76 + (i%5)*.24)*Math.sqrt(f);
                var mid = root.add(Math.cos(theta)*.17*f,height*.58,Math.sin(theta)*.17*f);
                var tip = mid.add(Math.cos(theta)*.21*f,height*.44,Math.sin(theta)*.21*f);
                mesh.bar(root,mid,.16*f,.13*f,FIRE[i%3],255);
                mesh.bar(mid,tip,.081*f,.071*f,FIRE[2+i%2],255);
                mesh.pixel(mid.add(0,.31+.51*t,0),.034*f,0xffd05d,255);
            }
            double smoke = (age - 6 - radial*3)/22;
            if (smoke > 0 && smoke < 1 && i%2 == 0) {
                var rise = root.add(Math.cos(theta)*smoke*.42,.54 + smoke*1.7,Math.sin(theta)*smoke*.42);
                puff(mesh,rise,(.15+.31*smoke)*PixelMesh.unit((1-smoke)*4),
                        SMOKE,i,(int)(181*PixelMesh.unit((1-smoke)*3)),theta + smoke,coarse);
            }
        }
        if (age < 12) mesh.ring(center.add(0,-.29,0),radius*(.12 + age*.073),.05,0xe89137,
                (int)(156*PixelMesh.unit((12-age)/8)),coarse ? 12 : 24);
    }
}
