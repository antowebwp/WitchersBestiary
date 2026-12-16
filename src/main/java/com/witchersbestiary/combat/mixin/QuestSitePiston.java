package com.witchersbestiary.combat.mixin;

import com.witchersbestiary.quest.QuestServer;
import java.util.List;
import net.minecraft.block.piston.PistonHandler;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(PistonHandler.class)
abstract class QuestSitePiston {
    @Shadow @Final private World world;
    @Shadow public abstract List<BlockPos> getMovedBlocks();
    @Shadow public abstract List<BlockPos> getBrokenBlocks();
    @Shadow public abstract Direction getMotionDirection();

    @Inject(method = "calculatePush", at = @At("RETURN"), cancellable = true)
    private void wbquest$protectSite(CallbackInfoReturnable<Boolean> callback) {
        if (!(world instanceof ServerWorld target) || !callback.getReturnValue()) return;
        if (getBrokenBlocks().stream().anyMatch(pos -> QuestServer.protectsSite(target, pos))
                || getMovedBlocks().stream().anyMatch(pos -> QuestServer.protectsSite(target, pos)
                    || QuestServer.protectsSite(target, pos.offset(getMotionDirection()))))
            callback.setReturnValue(false);
    }
}
