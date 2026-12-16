package com.witchersbestiary.combat.mixin;

import com.witchersbestiary.client.tracking.QuestPropRenderer;
import net.minecraft.block.entity.BannerBlockEntity;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.block.entity.BannerBlockEntityRenderer;
import net.minecraft.client.util.math.MatrixStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(BannerBlockEntityRenderer.class)
abstract class QuestDrawingBannerMixin {
    @Inject(method = "render(Lnet/minecraft/block/entity/BannerBlockEntity;FLnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumerProvider;II)V",
            at = @At("HEAD"), cancellable = true)
    private void renderQuestDrawing(BannerBlockEntity banner, float delta, MatrixStack matrices,
                                    VertexConsumerProvider buffers, int light, int overlay, CallbackInfo callback) {
        if (banner.getWorld() != null && QuestPropRenderer.replacesBanner(banner.getPos())) callback.cancel();
    }
}
