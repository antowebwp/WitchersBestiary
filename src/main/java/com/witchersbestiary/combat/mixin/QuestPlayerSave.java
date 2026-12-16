package com.witchersbestiary.combat.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.witchersbestiary.quest.QuestRewards;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.PlayerManager;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.world.SaveProperties;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(PlayerManager.class)
public abstract class QuestPlayerSave {
    @WrapOperation(method = "loadPlayerData", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/SaveProperties;getPlayerData()Lnet/minecraft/nbt/NbtCompound;"))
    private NbtCompound wbquest$preferDurableRewardSnapshot(SaveProperties properties, Operation<NbtCompound> original,
                                                        ServerPlayerEntity player) {
        var host = original.call(properties);
        if (host != null && player.getServer().isHost(player.getGameProfile())
                && QuestRewards.hasNewerPlayerSnapshot(player, host)) return null;
        return host;
    }
}
