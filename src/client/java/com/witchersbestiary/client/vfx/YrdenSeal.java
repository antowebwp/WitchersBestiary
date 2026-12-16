package com.witchersbestiary.client.vfx;

import net.minecraft.client.render.RenderLayer;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.BlockView;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.List;

final class YrdenSeal {
    static final RenderLayer LAYER = SignSurface.layer("yrden_seal");
    static final RenderLayer GLOW = SignSurface.layer("yrden_glow");
    private record Tile(double left, double right, double near, double far, double top) {}
    private record Lightning(double angle, int sector, Vec3d base) {}
    private final List<Tile> tiles;
    private final List<Lightning> anchors;
    private final double extent;

    YrdenSeal(World world, Vec3d center, double radius) {
        extent = radius;
        var surfaces = new ArrayList<Tile>();
        var arcs = new ArrayList<Lightning>();
        int bottom = (int) Math.floor(center.y - 1.65), top = (int) Math.floor(center.y + .99);
        for (int x = (int) Math.floor(center.x - radius); x <= Math.floor(center.x + radius); x++) {
            for (int z = (int) Math.floor(center.z - radius); z <= Math.floor(center.z + radius); z++) {
                if (!world.isChunkLoaded(new BlockPos(x, bottom, z))) continue;
                for (int y = bottom; y <= top; y++) {
                    var pos = new BlockPos(x, y, z);
                    var shape = world.getBlockState(pos).getCollisionShape(world, pos);
                    for (var box : shape.getBoundingBoxes()) {
                        double height = y + box.maxY;
                        if (height < center.y - 1.25 || height > center.y + 1.02) continue;
                        if (box.maxY == 1 && fullBottom(world, pos.up())) continue;
                        surfaces.add(new Tile(x + box.minX, x + box.maxX, z + box.minZ, z + box.maxZ, height));
                    }
                }
            }
        }
        for (int i = 0; i < 12; i++) {
            double angle = i * Math.PI / 6;
            double x = center.x + radius * .89 * Math.cos(angle);
            double z = center.z + radius * .89 * Math.sin(angle);
            double y = Double.NEGATIVE_INFINITY;
            for (var tile : surfaces) {
                if (x >= tile.left && x < tile.right && z >= tile.near && z < tile.far) y = Math.max(y, tile.top);
            }
            if (Double.isFinite(y)) arcs.add(new Lightning(angle, i, new Vec3d(x, y + .02, z)));
        }
        tiles = List.copyOf(surfaces);
        anchors = List.copyOf(arcs);
    }

    private static boolean fullBottom(BlockView world, BlockPos pos) {
        return world.getBlockState(pos).isFullCube(world, pos);
    }

    void draw(SignSurface surface, Vec3d camera, Vec3d center, int owner, int form, double age, double fade, boolean glow) {
        double radius = extent * formation(age);
        double left = center.x - radius, near = center.z - radius;
        double diameter = radius * 2;
        int alpha = (int) (((glow ? 168 : 193) + 22 * Math.sin(age * .21)) * fade);
        alpha = Math.min(255, alpha);
        double lift = .014 + Math.floorMod(owner, 97) * .00012 + (glow ? .007 : 0);
        for (var tile : tiles) {
            double x0 = Math.max(tile.left, left), x1 = Math.min(tile.right, left + diameter);
            double z0 = Math.max(tile.near, near), z1 = Math.min(tile.far, near + diameter);
            if (x0 >= x1 || z0 >= z1) continue;
            vertex(surface, camera, x0, tile.top + lift, z0, left, near, diameter, form, alpha);
            vertex(surface, camera, x0, tile.top + lift, z1, left, near, diameter, form, alpha);
            vertex(surface, camera, x1, tile.top + lift, z1, left, near, diameter, form, alpha);
            vertex(surface, camera, x1, tile.top + lift, z0, left, near, diameter, form, alpha);
        }
    }

    private static void vertex(SignSurface surface, Vec3d camera, double x, double y, double z,
                               double left, double near, double diameter, int form, int alpha) {
        surface.vertex(new Vec3d(x, y, z).subtract(camera), (x-left)/diameter, (z-near)/diameter,
                form == 2 ? 200 : 255, form == 9 ? 224 : 195, 255, alpha);
    }

    private static double formation(double age) {
        return .13 + .87 * Math.sin(Math.PI * .5 * PixelMesh.unit((age + .3) / 9));
    }

    void atmosphere(ArcaneSprites sprites, Vec3d camera, Vec3d center, int form, double age, double fade) {
        int count = ArcaneSprites.detail(center.subtract(camera), 9, 22, 32);
        double radius = extent * formation(age);
        double activation = PixelMesh.unit(age / 7);
        int tint = switch (form) {
            case 1 -> 0xc974ff;
            case 2 -> 0x9b8cff;
            case 3 -> 0xf18bdb;
            case 9 -> 0xc991ff;
            default -> 0xc086ff;
        };
        double pulse = form == 3 ? .63 + .37 * Math.pow(.5 + .5*Math.sin(age*.24), 4) : .93;
        for (int i = 0; i < count; i++) {
            double phase = ArcaneSprites.cycle(age * (.009 + .002*(i % 3)) + i * .38197);
            double angle = i * ArcaneSprites.GOLDEN_ANGLE + age * (form == 1 ? .018 : .029);
            double spread = i % 4 == 0 ? .43 + phase*.25 : .80 + .075*Math.sin(age*.062+i);
            if (form == 9) spread = .91 - .40*phase;
            var at = center.add(ArcaneSprites.polar(angle, radius * spread));
            double top = topAt(at);
            if (!Double.isFinite(top)) continue;
            var point = new Vec3d(at.x, top + .13 + .42*phase, at.z).subtract(camera);
            double density = Math.sin(Math.PI * phase) * fade * activation * pulse;
            double width = Math.min(2.84, radius * (.39+.19*phase));
            sprites.card(ArcaneSprites.Ink.MIST, point, width, .43+.39*phase,
                    .14*Math.sin(angle), age*.058+i, tint, 176*density);
            if (i % 3 == 0) {
                var swirl = new Vec3d(-Math.sin(angle), .11, Math.cos(angle)).multiply(width * .53);
                sprites.oriented(ArcaneSprites.Ink.AIR, point.add(0, .08, 0), swirl,
                        new Vec3d(0, .18, 0), age*.072+i, tint, 132*density);
                var mote = point.add(0, .18 + .44*phase, 0);
                sprites.card(ArcaneSprites.Ink.FLARE, mote, .21, .21, i, 0, tint, 149*density);
            }
        }
        if (form == 3 || form == 9) {
            double beat = ArcaneSprites.cycle(age/26);
            double wave = radius * (form == 3 ? .24 + beat*.70 : .92 - beat*.67);
            for (int i = 0; i < Math.min(12, count); i++) {
                double a = i * ArcaneSprites.TURN / Math.min(12, count);
                var at = center.add(ArcaneSprites.polar(a, wave));
                double top = topAt(at);
                if (!Double.isFinite(top)) continue;
                sprites.card(ArcaneSprites.Ink.AIR, new Vec3d(at.x,top+.13,at.z).subtract(camera),
                        .71, .31, a, age*.12+i, tint, 92*fade*activation*Math.sin(Math.PI*beat));
            }
        }
    }

    private double topAt(Vec3d at) {
        double top = Double.NEGATIVE_INFINITY;
        for (var tile : tiles) {
            if (at.x >= tile.left && at.x < tile.right && at.z >= tile.near && at.z < tile.far)
                top = Math.max(top, tile.top);
        }
        return top;
    }

    void sparks(PixelMesh mesh, Vec3d camera, double age, double fade) {
        if (age < 8) return;
        for (var anchor : anchors) {
            double phase = (age + 4.7 * anchor.sector) % 31;
            if (phase > 4) continue;
            var base = anchor.base.subtract(camera);
            var knee = base.add(.10 * Math.cos(anchor.angle), .14, .10 * Math.sin(anchor.angle));
            var end = knee.add(-.09 * Math.cos(anchor.angle), .15 + .035 * phase, -.09 * Math.sin(anchor.angle));
            int alpha = (int) (188 * fade * (1 - phase / 4));
            mesh.bar(base, knee, .012, .012, 0xc877ee, alpha);
            mesh.bar(knee, end, .009, .009, 0xf3cbff, alpha);
        }
    }
}
