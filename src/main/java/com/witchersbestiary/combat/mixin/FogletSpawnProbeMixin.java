package com.witchersbestiary.combat.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.witchersbestiary.entity.ModEntities;
import com.witchersbestiary.world.FogletSpawnProbe;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityType;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.SpawnHelper;
import net.minecraft.world.WorldView;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(SpawnHelper.class)
abstract class FogletSpawnProbeMixin {
    @WrapOperation(method = "canSpawn", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/entity/SpawnRestriction;isSpawnPosAllowed(Lnet/minecraft/entity/EntityType;Lnet/minecraft/world/WorldView;Lnet/minecraft/util/math/BlockPos;)Z"))
    private static boolean wb$recordLocation(EntityType<?> type, WorldView world, BlockPos pos, Operation<Boolean> original) {
        boolean allowed = original.call(type, world, pos);
        if (type == ModEntities.FOGLET && world instanceof ServerWorld server)
            FogletSpawnProbe.record(server, pos, allowed ? "location-pass" : "ground-or-fluid");
        return allowed;
    }

    @WrapOperation(method = "spawnEntitiesInChunk(Lnet/minecraft/entity/SpawnGroup;Lnet/minecraft/server/world/ServerWorld;Lnet/minecraft/world/chunk/Chunk;Lnet/minecraft/util/math/BlockPos;Lnet/minecraft/world/SpawnHelper$Checker;Lnet/minecraft/world/SpawnHelper$Runner;)V", at = @At(value = "INVOKE", target =
            "Lnet/minecraft/server/world/ServerWorld;spawnEntityAndPassengers(Lnet/minecraft/entity/Entity;)V"))
    private static void wb$recordInsertion(ServerWorld world, Entity entity, Operation<Void> original) {
        original.call(world, entity);
        if (entity.getType() == ModEntities.FOGLET)
            FogletSpawnProbe.record(world, entity.getBlockPos(),
                    world.getEntity(entity.getUuid()) == entity ? "spawned" : "insertion-refused");
    }
}
