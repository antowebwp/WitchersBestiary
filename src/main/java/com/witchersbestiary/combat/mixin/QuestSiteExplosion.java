package com.witchersbestiary.combat.mixin;

import com.witchersbestiary.quest.QuestServer;
import java.util.List;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraft.world.explosion.Explosion;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Explosion.class)
abstract class QuestSiteExplosion {
    @Shadow @Final private World world;
    @Shadow public abstract List<BlockPos> getAffectedBlocks();

    @Inject(method = "affectWorld", at = @At("HEAD"))
    private void wbquest$protectSite(boolean particles, CallbackInfo callback) {
        if (world instanceof ServerWorld target) getAffectedBlocks().removeIf(pos -> QuestServer.protectsSite(target, pos));
    }
}
