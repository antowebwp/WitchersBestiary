package com.witchersbestiary.client;

import com.witchersbestiary.WitchersBestiary;
import com.witchersbestiary.entity.monster.FogletEntity;
import net.minecraft.client.render.Frustum;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Vec3d;
import software.bernie.geckolib.renderer.GeoEntityRenderer;
import software.bernie.geckolib.renderer.layer.AutoGlowingGeoLayer;
import software.bernie.geckolib.util.Color;

public final class FogletRenderer extends GeoEntityRenderer<FogletEntity> {
    private static final Identifier EYES =
            Identifier.of(WitchersBestiary.MOD_ID, "textures/entity/foglet_glowmask.png");

    public FogletRenderer(EntityRendererFactory.Context context) {
        super(context, new FogletModel());
        shadowRadius = .42f;
        addRenderLayer(new AutoGlowingGeoLayer<>(this) {
            @Override
            protected RenderLayer getRenderType(FogletEntity entity, VertexConsumerProvider buffers) {
                if (entity.isDissolving(0) || !entity.isInvisible())
                    return RenderLayer.getEntityTranslucentEmissive(EYES);
                return null;
            }
        });
    }

    @Override
    public boolean shouldRender(FogletEntity entity, Frustum frustum, double x, double y, double z) {
        if (super.shouldRender(entity, frustum, x, y, z)) return true;
        if (!entity.isDissolving(0)) return false;
        Vec3d offset = entity.fogOrigin().subtract(entity.getPos());
        return entity.shouldRender(x - offset.x, y - offset.y, z - offset.z)
                && frustum.isVisible(entity.getBoundingBox().offset(offset).expand(.4));
    }

    @Override public Vec3d getPositionOffset(FogletEntity entity, float partialTick) {
        if (entity.isDissolving(partialTick))
            return entity.fogOrigin().subtract(entity.getLerpedPos(partialTick));
        return super.getPositionOffset(entity, partialTick);
    }

    @Override
    public Color getRenderColor(FogletEntity entity, float partialTick, int light) {
        if (entity.isDissolving(partialTick) || entity.isReappearing(partialTick))
            return Color.ofARGB(Math.round(entity.fogAlpha(partialTick) * 255), 210, 216, 240);
        Color base = super.getRenderColor(entity, partialTick, light);
        if (entity.isIllusion())
            return Color.ofARGB(Math.round(base.getAlpha() * .69f), 165, 186, 218);
        return base;
    }

    @Override
    public RenderLayer getRenderType(FogletEntity entity, Identifier texture,
                                     VertexConsumerProvider buffers, float partialTick) {
        if (entity.isDissolving(partialTick) || !entity.isInvisible()
                && (entity.isReappearing(partialTick) || entity.isIllusion()))
            return RenderLayer.getEntityTranslucent(texture);
        return super.getRenderType(entity, texture, buffers, partialTick);
    }

    @Override protected float getDeathMaxRotation(FogletEntity entity) {
        return 0;
    }
}
