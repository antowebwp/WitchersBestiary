package com.witchersbestiary.combat.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.witchersbestiary.quest.QuestConversations;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.ai.brain.Brain;
import net.minecraft.entity.passive.VillagerEntity;
import net.minecraft.server.world.ServerWorld;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(VillagerEntity.class)
abstract class QuestVillagerConversation {
    @WrapOperation(method = "mobTick", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/entity/ai/brain/Brain;tick(Lnet/minecraft/server/world/ServerWorld;Lnet/minecraft/entity/LivingEntity;)V"))
    private void wbquest$holdBrain(Brain<?> brain, ServerWorld world, LivingEntity entity, Operation<Void> original) {
        if (!QuestConversations.holdVillager((VillagerEntity) entity)) original.call(brain, world, entity);
    }
}
