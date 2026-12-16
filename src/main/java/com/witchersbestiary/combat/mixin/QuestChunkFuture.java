package com.witchersbestiary.combat.mixin;

import java.util.concurrent.CompletableFuture;
import net.minecraft.server.world.OptionalChunk;
import net.minecraft.server.world.ServerChunkManager;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkStatus;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(ServerChunkManager.class)
public interface QuestChunkFuture {
    @Invoker("getChunkFuture")
    CompletableFuture<OptionalChunk<Chunk>> wbquest$request(int x, int z, ChunkStatus status, boolean create);
}
