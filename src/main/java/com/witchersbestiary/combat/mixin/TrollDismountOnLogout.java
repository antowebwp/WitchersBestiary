package com.witchersbestiary.combat.mixin;

import com.witchersbestiary.fist.RockTrollEntity;
import net.minecraft.server.PlayerManager;
import net.minecraft.server.network.ServerPlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PlayerManager.class)
public abstract class TrollDismountOnLogout {
    @Inject(method = "remove", at = @At("HEAD"))
    private void witchersbestiary$leaveTrollInWorld(ServerPlayerEntity player, CallbackInfo info) {
        // Vanilla saves sole-player vehicles in playerdata and unloads them on logout.
        if (player.getVehicle() instanceof RockTrollEntity) player.stopRiding();
    }
}
