package com.witchersbestiary.combat.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.witchersbestiary.equipment.armory.IrisItem;
import com.witchersbestiary.registry.ModItems;
import java.util.List;
import net.minecraft.client.MinecraftClient;
import com.witchersbestiary.client.vfx.IrisFx;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.model.BakedModel;
import net.minecraft.client.render.model.json.ModelTransformationMode;
import net.minecraft.entity.LivingEntity;
import net.minecraft.util.math.RotationAxis;
import net.minecraft.client.render.item.ItemRenderer;
import net.minecraft.client.render.model.BakedQuad;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ItemRenderer.class)
abstract class IrisItemRendererMixin {
    @WrapOperation(method = "renderItem(Lnet/minecraft/entity/LivingEntity;Lnet/minecraft/item/ItemStack;Lnet/minecraft/client/render/model/json/ModelTransformationMode;ZLnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumerProvider;Lnet/minecraft/world/World;III)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/render/item/ItemRenderer;renderItem(Lnet/minecraft/item/ItemStack;Lnet/minecraft/client/render/model/json/ModelTransformationMode;ZLnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumerProvider;IILnet/minecraft/client/render/model/BakedModel;)V"))
    private void witcher$followThrough(ItemRenderer renderer, ItemStack stack, ModelTransformationMode mode,
            boolean left, MatrixStack matrices, VertexConsumerProvider buffers, int light, int overlay,
            BakedModel model, Operation<Void> original, LivingEntity holder) {
        float motion = holder != null && holder.getMainHandStack() == stack && stack.isOf(ModItems.IRIS)
                ? IrisFx.followThrough(holder.getId()) : 0f;
        if (motion <= 0f) {
            original.call(renderer, stack, mode, left, matrices, buffers, light, overlay, model);
            return;
        }
        matrices.push();
        try {
            matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(motion * (left ? -25f : 25f)));
            matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(motion * -16f));
            original.call(renderer, stack, mode, left, matrices, buffers, light, overlay, model);
        } finally {
            matrices.pop();
        }
    }

    @WrapOperation(method = "renderBakedItemQuads", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/render/VertexConsumer;quad(Lnet/minecraft/client/util/math/MatrixStack$Entry;Lnet/minecraft/client/render/model/BakedQuad;FFFFII)V"))
    private void witcher$lightIris(VertexConsumer consumer, MatrixStack.Entry entry, BakedQuad quad,
            float red, float green, float blue, float alpha, int light, int overlay, Operation<Void> original,
            MatrixStack matrices, VertexConsumer target, List<BakedQuad> quads, ItemStack stack) {
        if (stack.isOf(ModItems.IRIS)) {
            int charge = IrisItem.charge(stack);
            int tint = quad.getColorIndex();
            if ((tint == 6 && charge >= 2) || (tint == 7 && charge >= 3)) {
                int level = 6 + charge * 2;
                var client = MinecraftClient.getInstance();
                if (charge == IrisItem.FULL && client.world != null) {
                    double time = client.world.getTime() + client.getRenderTickCounter().getTickDelta(false);
                    green *= .90f + .10f * (float)Math.sin(time * .27);
                }
                light = (light & 0x00ff0000) | Math.max(light & 0xff, level << 4);
            }
        }
        original.call(consumer, entry, quad, red, green, blue, alpha, light, overlay);
    }
}
