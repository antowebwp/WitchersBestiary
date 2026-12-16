package com.witchersbestiary.client;

import com.witchersbestiary.entity.monster.NoonwraithEntity;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Vec3d;
import software.bernie.geckolib.renderer.GeoEntityRenderer;
import software.bernie.geckolib.renderer.layer.AutoGlowingGeoLayer;
import software.bernie.geckolib.util.Color;

public final class NoonwraithRenderer extends GeoEntityRenderer<NoonwraithEntity> {
    private static final Identifier EYES =
            Identifier.of("witchersbestiary", "textures/entity/noonwraith_glowmask.png");

    public NoonwraithRenderer(EntityRendererFactory.Context context) {
        super(context, new NoonwraithModel());
        shadowRadius = .25f;
        addRenderLayer(new AutoGlowingGeoLayer<>(this) {
            @Override
            protected RenderLayer getRenderType(NoonwraithEntity entity, VertexConsumerProvider buffers) {
                return entity.isInvisible() ? null : RenderLayer.getEntityTranslucentEmissive(EYES);
            }
        });
    }

    @Override
    public Color getRenderColor(NoonwraithEntity entity, float partialTick, int light) {
        Color base = super.getRenderColor(entity, partialTick, light);
        int alpha = Math.round(entity.noonwraithSpectralAlpha(partialTick) * base.getAlpha());
        return Color.ofARGB(alpha, base.getRed(), base.getGreen(), base.getBlue());
    }

    @Override
    public RenderLayer getRenderType(NoonwraithEntity entity, Identifier texture,
                                     VertexConsumerProvider buffers, float partialTick) {
        if (!entity.isInvisible() && entity.noonwraithSpectralAlpha(partialTick) < 1f)
            return RenderLayer.getEntityTranslucent(texture);
        return super.getRenderType(entity, texture, buffers, partialTick);
    }

    @Override
    public Vec3d getPositionOffset(NoonwraithEntity entity, float partialTick) {
        Vec3d base = super.getPositionOffset(entity, partialTick);
        double time = entity.age + partialTick;
        float veil = 1f - entity.noonwraithSpectralAlpha(partialTick);
        return base.add(Math.sin(time * .31) * veil * .075, Math.sin(time * .27) * veil * .04,
                Math.cos(time * .19) * veil * .041);
    }

    @Override
    protected float getDeathMaxRotation(NoonwraithEntity entity) {
        return 0;
    }
}
