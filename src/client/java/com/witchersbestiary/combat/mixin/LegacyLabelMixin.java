package com.witchersbestiary.combat.mixin;

import java.util.regex.Pattern;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.EntityRenderer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.Entity;
import net.minecraft.text.Text;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EntityRenderer.class)
abstract class LegacyLabelMixin {
    private static final Pattern WB_DIAGNOSTIC = Pattern.compile(
            "(?i).*\\bHP\\s+[0-9.,+-]+\\s+venom\\s+(true|false)\\s+glow\\s+[-0-9.]+.*");

    @Inject(method="renderLabelIfPresent", at=@At("HEAD"), cancellable=true)
    private void wb$hideDiagnostic(Entity entity, Text text, MatrixStack matrices,
            VertexConsumerProvider consumers, int light, float tickDelta, CallbackInfo ci) {
        if (WB_DIAGNOSTIC.matcher(text.getString()).matches()) ci.cancel();
    }
}
