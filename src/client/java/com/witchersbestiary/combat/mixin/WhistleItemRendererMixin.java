package com.witchersbestiary.combat.mixin;

import com.witchersbestiary.unicorn.Unicorns;
import com.witchersbestiary.registry.ModItems;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.item.ItemRenderer;
import net.minecraft.client.render.model.BakedModel;
import net.minecraft.client.render.model.json.ModelTransformationMode;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(ItemRenderer.class)
abstract class WhistleItemRendererMixin {
    @ModifyVariable(method = "renderItem(Lnet/minecraft/item/ItemStack;Lnet/minecraft/client/render/model/json/ModelTransformationMode;ZLnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumerProvider;IILnet/minecraft/client/render/model/BakedModel;)V",
            at = @At("HEAD"), argsOnly = true)
    private BakedModel witcher$guiIcon(BakedModel model, ItemStack stack, ModelTransformationMode mode) {
        if (mode != ModelTransformationMode.GUI) return model;
        String path;
        if (stack.isOf(Unicorns.WHISTLE)) path = "item/unicorn_whistle_icon";
        else if (stack.isOf(ModItems.NOONWRAITH_HEAD)) path = "item/noonwraith_head_icon";
        else if (stack.getItem() instanceof com.witchersbestiary.alchemy.WitcherBombItem
                || stack.getItem() instanceof com.witchersbestiary.alchemy.DimeritiumMaterial)
            path = "item/arsenal_icons/" + net.minecraft.registry.Registries.ITEM.getId(stack.getItem()).getPath();
        else return model;
        var manager = MinecraftClient.getInstance().getBakedModelManager();
        var icon = manager.getModel(Identifier.of("witchersbestiary", path));
        return icon == manager.getMissingModel() ? model : icon;
    }
}
