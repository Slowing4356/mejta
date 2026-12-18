package com.mejta.mejtacore.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerPlayer;

@Mixin(ChunkMap.class)
public interface ChunkMapAccessor {
	@Invoker("updateChunkTracking")
	void mejtacore$updateChunkTracking(ServerPlayer player);
}
