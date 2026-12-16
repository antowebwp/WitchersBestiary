package com.witchersbestiary.client.quest;

import com.witchersbestiary.quest.DialoguePackets;
import java.util.List;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientWorldEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.passive.VillagerEntity;
import net.minecraft.util.Identifier;

public final class VillageMarkerRenderer {
    private static final RenderLayer OFFER = layer("offer");
    private static final RenderLayer ACTIVE = layer("active");
    private static List<DialoguePackets.VillageMarker> markers = List.of();
    private static long expires;

    private VillageMarkerRenderer() {}

    public static void initialize() {
        ClientPlayNetworking.registerGlobalReceiver(DialoguePackets.VillageMarkers.ID, (packet, context) ->
                context.client().execute(() -> {
                    var world = context.client().world;
                    if (world == null) return;
                    markers = List.copyOf(packet.markers());
                    expires = world.getTime() + 30;
                }));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> markers = List.of());
        ClientWorldEvents.AFTER_CLIENT_WORLD_CHANGE.register((client, world) -> markers = List.of());
        WorldRenderEvents.AFTER_ENTITIES.register(VillageMarkerRenderer::render);
    }

    private static RenderLayer layer(String name) {
        return RenderLayer.getEntityCutoutNoCull(Identifier.of("witchersbestiary", "textures/gui/quest_marker_" + name + ".png"));
    }

    private static void render(WorldRenderContext context) {
        var client = MinecraftClient.getInstance();
        if (markers.isEmpty() || client.player == null || client.world == null || client.options.hudHidden
                || client.player.isSpectator() || client.world.getTime() >= expires
                || context.matrixStack() == null || context.consumers() == null) return;
        var matrices = context.matrixStack();
        var camera = context.camera().getPos();
        float delta = context.tickCounter().getTickDelta(false);
        for (var marker : markers) {
            if (!(client.world.getEntityById(marker.entity()) instanceof VillagerEntity actor) || !actor.isAlive()) continue;
            var pos = actor.getLerpedPos(delta).subtract(camera);
            if (pos.lengthSquared() > 900) continue;
            matrices.push();
            matrices.translate(pos.x, pos.y + actor.getHeight() + .70, pos.z);
            matrices.multiply(context.camera().getRotation());
            var buffer = context.consumers().getBuffer(marker.active() ? ACTIVE : OFFER);
            var matrix = matrices.peek();
            float size = .39f;
            vertex(buffer, matrix, -size, size, 0, 0);
            vertex(buffer, matrix, -size, -size, 0, 1);
            vertex(buffer, matrix, size, -size, 1, 1);
            vertex(buffer, matrix, size, size, 1, 0);
            matrices.pop();
        }
    }

    private static void vertex(VertexConsumer buffer, MatrixStack.Entry matrix, float x, float y, float u, float v) {
        buffer.vertex(matrix, x, y, 0).color(255, 255, 255, 255).texture(u, v)
                .overlay(OverlayTexture.DEFAULT_UV).light(0xf000f0).normal(matrix, 0, 0, 1);
    }
}
