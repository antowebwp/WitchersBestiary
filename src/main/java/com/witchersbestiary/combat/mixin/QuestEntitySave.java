package com.witchersbestiary.combat.mixin;

import com.witchersbestiary.quest.QuestServer;
import net.minecraft.entity.Entity;
import net.minecraft.nbt.NbtCompound;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Entity.class)
abstract class QuestEntitySave {
    @Inject(method = "saveSelfNbt", at = @At("HEAD"), cancellable = true)
    private void wbquest$checkpointBeforeEntitySave(NbtCompound nbt, CallbackInfoReturnable<Boolean> cir) {
        if (!QuestServer.saveEncounterEntity((Entity) (Object) this)) cir.setReturnValue(false);
    }
}
