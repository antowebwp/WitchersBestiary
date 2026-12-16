package com.witchersbestiary.combat.mixin;

import com.witchersbestiary.alchemy.ArsenalBombs;
import net.minecraft.entity.AreaEffectCloudEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AreaEffectCloudEntity.class)
abstract class BombCloudMixin {
    @Inject(method = "tick", at = @At("TAIL"))
    private void witchersbestiary$pulseCloud(CallbackInfo ci) {
        ArsenalBombs.tick((AreaEffectCloudEntity)(Object)this);
    }
}
