package com.witchersbestiary.combat.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.witchersbestiary.quest.QuestServer;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.damage.DamageSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LivingEntity.class)
abstract class QuestDamageMixin {
    @WrapOperation(method = "applyDamage", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/entity/LivingEntity;setHealth(F)V"))
    private void wbquest$recordDamage(LivingEntity target, float health, Operation<Void> original,
                                     DamageSource source, float amount) {
        float before = target.getHealth();
        original.call(target, health);
        if (!target.getWorld().isClient) QuestServer.recordEncounterDamage(target, source, before - target.getHealth());
    }
}
