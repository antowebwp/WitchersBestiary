package com.witchersbestiary.client.vfx;

import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Vec3d;
import org.joml.Matrix4f;

record SignSurface(VertexConsumer out, Matrix4f matrix) {
    static RenderLayer layer(String texture) {
        return RenderLayer.getEntityTranslucentEmissive(
                Identifier.of("witchersbestiary", "textures/effect/" + texture + ".png"));
    }

    void vertex(Vec3d point, double u, double v, int red, int green, int blue, int alpha) {
        out.vertex(matrix, (float) point.x, (float) point.y, (float) point.z)
                .color(red, green, blue, alpha).texture((float) u, (float) v)
                .overlay(OverlayTexture.DEFAULT_UV).light(0xF000F0).normal(0, 1, 0);
    }
}
