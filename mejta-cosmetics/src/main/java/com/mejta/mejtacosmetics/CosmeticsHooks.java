package com.mejta.mejtacosmetics;

import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.server.level.ServerPlayer;

/**
 * Registers Fabric lifecycle, entity, tick, connection, and death hooks for MejtaCosmetics.
 */
public final class CosmeticsHooks {
	private CosmeticsHooks() {
	}

	public static void register(CosmeticsService service, CosmeticsEffects effects) {
		ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> effects.onEntityLoad(entity));
		ServerEntityEvents.ENTITY_UNLOAD.register((entity, level) -> effects.onEntityUnload(entity));

		ServerTickEvents.END_SERVER_TICK.register(effects::tick);

		ServerPlayConnectionEvents.JOIN.register((handler, sender, server) ->
				server.execute(() -> effects.onJoin(handler.player)));

		ServerPlayConnectionEvents.DISCONNECT.register((handler, server) ->
				service.onDisconnect(handler.player.getUUID()));

		ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
			if (entity instanceof ServerPlayer player) {
				effects.onDeath(player);
			}
		});

		ServerLifecycleEvents.SERVER_STOPPING.register(server -> effects.clearTracking());
	}
}
