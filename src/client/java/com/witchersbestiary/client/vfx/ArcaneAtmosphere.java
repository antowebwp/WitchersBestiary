package com.witchersbestiary.client.vfx;

import net.minecraft.util.math.Vec3d;

import static com.witchersbestiary.client.vfx.ArcaneSprites.*;

final class ArcaneAtmosphere {
    private ArcaneAtmosphere() {}

    static void spectral(ArcaneSprites sprites, Vec3d feet, boolean materialize, double size, double age, double fade) {
        double t = PixelMesh.unit((age+.35) / (materialize ? 13 : 7));
        int count = detail(feet, 7, 15, 21);
        if (!materialize) {
            sprites.card(Ink.FLARE, feet, size, size*.49, 0, 0, 0xc281ff, 110*fade*(1-t));
            return;
        }
        double surge = Math.sin(Math.PI * t);
        sprites.card(Ink.FLARE, feet.add(0,.70,0), size*4.4, 2.45, .15, 0, 0xd695ff, 155*fade*surge);
        for (int i=0; i<count; i++) {
            double a = i * GOLDEN_ANGLE + age*.17;
            double height = .12 + (i/(double)count)*2.34*t;
            var at = feet.add(polar(a,size*(.55+1.23*t))).add(0,height,0);
            sprites.card(i%3==0 ? Ink.AIR : Ink.MIST, at, .65+size, .42+size*.6, a*.3,
                    age*.3+i, 0xc68bff, fade*(1-t*.54)*177);
            if (i%4==0) sprites.card(Ink.FLARE, at.add(polar(a,.21)), .28,.32,a,0,0xf2bcff, fade*(1-t)*178);
        }
    }

    static void shield(ArcaneSprites sprites, Vec3d center, int form, double width, double height,
                       double integrity, double age, double fade, boolean local) {
        boolean held = form == 4;
        double grow = .64 + .36 * Math.sin(Math.PI*.5*PixelMesh.unit((age+.3)/7));
        double r = (held ? 1.36 : Math.max(.69,width*.5+.43))*grow;
        double h = (held ? Math.max(1.36,height*.64) : height*.62)*grow;
        double pulse = .81 + .19 * Math.sin(age*(integrity < .4 ? 1.12 : .21));
        double active = fade*PixelMesh.unit(age/5)*pulse;
        int tint = form == 2 ? 0xffe6aa : form == 3 ? 0xffd485 : 0xffbc65;
        int count = local ? 5 : detail(center, 7, held ? 19 : 13, held ? 27 : 20);
        for (int i=0; i<count; i++) {
            double p = cycle(age*(held ? .038 : .022)+i*.38197);
            double turn = i*GOLDEN_ANGLE + age*(held ? .091 : .048) + p*.72;
            double latitude = local ? .69+.25*p : .16+.69*p;
            double projected = Math.sin(latitude*Math.PI);
            var at = center.add(polar(turn, r * projected)).add(0,h*Math.cos(latitude*Math.PI),0);
            double energy = Math.sin(Math.PI*p)*active;
            sprites.card(Ink.MIST, at, held ? .98 : .59, held ? .57 : .36, .34*Math.sin(turn),
                    age*.095+i,tint,(held ? 119 : 91)*energy);
            if (i % 3 == 0)
                sprites.card(Ink.FLARE,at,.16+.15*(1-integrity),.22,turn,0,
                        0xffe19a,143*energy);
        }
        if (form == 3) {
            for (int i=0; i<count; i++) {
                var at = center.add(polar(i*TURN/count+age*.048,1.9)).add(0,-height*.5+.17,0);
                sprites.card(Ink.MIST,at,.93,.35,0,age*.085+i,tint,active*106);
            }
        }
    }

    static void shieldReaction(ArcaneSprites sprites, Vec3d center, Vec3d incoming, int form, double radius,
                               double age, double fade, boolean local) {
        double t = PixelMesh.unit((age+.25) / (form == 5 ? 10 : 8));
        int count = detail(center, 8, 24, 32);
        if (form == 5 || form == 7) {
            boolean blast = form == 5;
            double reach = blast ? radius*Math.sin(t*Math.PI*.5) : radius+.65*t;
            for (int i=0; i<count; i++) {
                double angle = i * (blast ? TURN/count : GOLDEN_ANGLE);
                double y = blast ? .15 + .16*Math.sin(i*GOLDEN_ANGLE) : (1-2*(i+.5)/count)*reach;
                var at = center.add(polar(angle,blast ? reach : Math.sqrt(Math.max(0,reach*reach-y*y)))).add(0,y,0);
                if (local && !blast && y>.1) continue;
                sprites.card(Ink.MIST,at,.39+.67*t,.32+.44*t,angle,age*.18+i,0xffbb60,112*fade*(1-.6*t));
                if (i%3==0) sprites.card(Ink.FLARE,at,.25,.30,angle,0,0xffde9d,149*fade*(1-t));
            }
            return;
        }
        var normal = incoming.lengthSquared() > .001 ? incoming.normalize() : new Vec3d(0,0,1);
        var side = PixelMesh.side(normal);
        var up = normal.crossProduct(side);
        var hit = center.add(normal.multiply(radius)).add(0, local ? -.34 : 0, 0);
        sprites.card(Ink.FLARE,hit,.74,.84,.18,0,0xffe0a1,fade*(1-t)*185);
        for (int i=0; i<count; i++) {
            double theta = i*TURN/count;
            double spread = .12+1.39*t;
            var meridian = side.multiply(Math.cos(theta)).add(up.multiply(Math.sin(theta)));
            var at = center.add(normal.multiply(Math.cos(spread)*radius))
                    .add(meridian.multiply(Math.sin(spread)*radius)).add(0,local ? -.34 : 0,0);
            if (local && at.y > center.y+.13) continue;
            sprites.card(Ink.AIR,at,.32+.62*t,.25+.28*t,theta,age*.36+i,
                    form==6 ? 0xffeac6 : 0xffcc79,139*fade*(1-.68*t));
            if (form==6 && i%4==0) {
                var recoil=hit.add(normal.multiply(.55+1.2*t)).add(meridian.multiply(.20*t));
                sprites.card(Ink.FLARE,recoil,.26,.26,theta,0,0xffedb5,(1-t)*fade*157);
            }
        }
    }

    static void mind(ArcaneSprites sprites, Vec3d head, Vec3d caster, int form, double age, double fade, boolean miss) {
        double opening = PixelMesh.unit((age+.5)/5);
        var axis = head.subtract(caster).normalize();
        if (axis.lengthSquared() < .5) axis = new Vec3d(0,0,1);
        var side = PixelMesh.side(axis);
        var up = axis.crossProduct(side);
        int tint = switch (form) {
            case 1 -> 0xcbebc5;
            case 2 -> 0x83cea8;
            case 3 -> 0x91c5da;
            case 4 -> 0xe7f5c2;
            default -> 0xb7e6bd;
        };
        double flash = PixelMesh.unit(1-Math.abs(age-5)/8);
        sprites.card(Ink.FLARE,head,.89,1.02,0,0,tint,(miss ? 80 : 173)*fade*flash);
        if (!miss) {
            int count = detail(head, 4, 8, 12);
            double speed = form >= 2 ? -.094 : .06;
            for (int i=0; i<count; i++) {
                double theta = i*TURN/count + age*speed;
                double r = (form==4 ? .33 : .47) + flash*.34;
                var at = head.add(polar(theta,r)).add(0,.17*Math.sin(theta*(form==3?3:2)),0);
                sprites.card(i%3==0 ? Ink.FLARE : Ink.AIR,at,.49,.33,theta,age*.16+i,tint,
                        fade*opening*(48+80*flash));
            }
        }
        if (age>10) return;
        int strands = form==3 || form==4 ? 2 : 1;
        for (int i=0; i<10; i++) {
            double reach = opening-i*.074;
            if (reach<=0) break;
            double a=i*.76+age*.21;
            for (int strand=0; strand<strands; strand++) {
                var at=caster.lerp(head,reach).add(side.multiply(Math.sin(a+strand*Math.PI)*.11))
                        .add(up.multiply(Math.cos(a+strand*Math.PI)*.11));
                sprites.card(Ink.AIR,at,.33,.31,a,age*.3+i,tint,fade*(miss?54:126)*flash);
            }
        }
    }
}
