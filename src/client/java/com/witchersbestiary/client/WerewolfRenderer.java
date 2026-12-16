package com.witchersbestiary.client;

import com.witchersbestiary.entity.monster.WerewolfEntity;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.client.render.entity.MobEntityRenderer;
import net.minecraft.client.render.entity.model.EntityModelLayers;
import net.minecraft.client.render.entity.model.VillagerResemblingModel;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.RotationAxis;
import software.bernie.geckolib.renderer.GeoEntityRenderer;
import software.bernie.geckolib.renderer.layer.AutoGlowingGeoLayer;

public final class WerewolfRenderer extends GeoEntityRenderer<WerewolfEntity> {
    private final HumanRenderer human;

    public WerewolfRenderer(EntityRendererFactory.Context context) {
        super(context, new WerewolfModel());
        addRenderLayer(new AutoGlowingGeoLayer<>(this));
        human = new HumanRenderer(context);
        shadowRadius = .58f;
    }

    @Override public void render(WerewolfEntity entity, float yaw, float partialTick, MatrixStack matrices,
                                 VertexConsumerProvider buffers, int light) {
        matrices.push();
        if (entity.isTransforming()) {
            matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees((float) Math.sin((entity.age + partialTick) * 2.4) * 5));
        }
        if (entity.isHumanForm()) human.render(entity, yaw, partialTick, matrices, buffers, light);
        else super.render(entity, yaw, partialTick, matrices, buffers, light);
        matrices.pop();
    }

    private static final class HumanRenderer extends MobEntityRenderer<WerewolfEntity, VillagerResemblingModel<WerewolfEntity>> {
        private HumanRenderer(EntityRendererFactory.Context context) {
            super(context, new VillagerResemblingModel<>(context.getPart(EntityModelLayers.VILLAGER)), .36f);
        }

        @Override public Identifier getTexture(WerewolfEntity entity) {
            return Identifier.ofVanilla("textures/entity/villager/villager.png");
        }
    }
}
