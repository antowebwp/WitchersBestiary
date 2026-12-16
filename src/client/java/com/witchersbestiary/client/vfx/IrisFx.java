package com.witchersbestiary.client.vfx;

import com.witchersbestiary.equipment.armory.IrisCombat.Cue;
import java.util.HashMap;
import java.util.Map;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientWorldEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.util.math.Vec3d;

public final class IrisFx {
    private static final int DURATION = 9;
    private static final Map<Integer, Afterstrike> ACTIVE = new HashMap<>();

    private record Afterstrike(Cue cue, long start) {}

    private IrisFx() {}

    public static void initialize() {
        ClientPlayNetworking.registerGlobalReceiver(Cue.ID, (cue, context) -> {
            var world = context.client().world;
            if (world != null) ACTIVE.put(cue.attacker(), new Afterstrike(cue, world.getTime()));
        });
        ClientWorldEvents.AFTER_CLIENT_WORLD_CHANGE.register((client, world) -> ACTIVE.clear());
        WorldRenderEvents.AFTER_ENTITIES.register(context -> {
            if (context.matrixStack() == null || context.consumers() == null) return;
            double now = context.world().getTime() + context.tickCounter().getTickDelta(false);
            ACTIVE.values().removeIf(arc -> now - arc.start() >= DURATION);
            if (ACTIVE.isEmpty()) return;
            var mesh = new PixelMesh(context.consumers().getBuffer(RenderLayer.getDebugQuads()),
                    context.matrixStack().peek().getPositionMatrix());
            var camera = context.camera().getPos();
            for (var swing : ACTIVE.values()) {
                double age = Math.max(0, now - swing.start());
                double progress = Math.min(1, (age + 2) / 5);
                double fade = 1 - age / DURATION;
                var center = swing.cue().origin().subtract(camera);
                for (int i = 0; i < 20; i++) {
                    double a = i / 20.0;
                    if (a > progress) break;
                    double b = Math.min(progress, (i + 1) / 20.0);
                    var from = point(swing, center, a);
                    var to = point(swing, center, b);
                    mesh.bar(from, to, .045, .032, 0xff5448, (int)(235 * fade));
                    mesh.bar(from.add(0, -.055, 0), to.add(0, -.055, 0),
                            .066, .028, 0xc42239, (int)(165 * fade));
                }
            }
        });
    }

    private static Vec3d point(Afterstrike swing, Vec3d center, double progress) {
        float angle = (float)(148 * progress - 74);
        return center.add(Vec3d.fromPolar(0, swing.cue().yaw() + angle).multiply(2.35))
                .add(0, .66 + progress * .87, 0);
    }

    public static float followThrough(int entityId) {
        var swing = ACTIVE.get(entityId);
        var client = MinecraftClient.getInstance();
        if (swing == null || client.world == null) return 0f;
        double age = client.world.getTime() + client.getRenderTickCounter().getTickDelta(false) - swing.start();
        return age >= 0 && age < DURATION ? (float)Math.sin(age * Math.PI / DURATION) : 0;
    }
}
