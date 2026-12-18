package com.mejta.mejtaquests;

import net.fabricmc.fabric.api.entity.event.v1.ServerEntityCombatEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import com.mejta.mejtacore.api.MejtaCoreAPI;
import com.mejta.mejtacore.api.server.Scheduler;

/**
 * Wires Minecraft & Fabric events into {@link QuestService}:
 * block breaking (mining), entity combat kills (mob hunting), and a 40-tick scheduler sampler
 * for biome exploration and cooking/crafting stat deltas.
 */
public final class QuestHooks {
	private static final int SAMPLE_INTERVAL_TICKS = 40;
	private static volatile Scheduler.Task samplerTask;
	private static volatile MinecraftServer runningServer;

	private QuestHooks() {
	}

	public static void register() {
		PlayerBlockBreakEvents.AFTER.register((level, player, pos, state, blockEntity) -> {
			if (player instanceof ServerPlayer sp) {
				QuestService service = MejtaQuests.serviceOrNull();
				if (service != null) {
					String blockId = BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
					service.onBlockBroken(sp, blockId);
				}
			}
		});

		ServerEntityCombatEvents.AFTER_KILLED_OTHER_ENTITY.register((level, entity, killedEntity, damageSource) -> {
			if (entity instanceof ServerPlayer sp) {
				QuestService service = MejtaQuests.serviceOrNull();
				if (service != null) {
					String entityId = BuiltInRegistries.ENTITY_TYPE.getKey(killedEntity.getType()).toString();
					service.onMobKilled(sp, entityId);
				}
			}
		});

		ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
			QuestService service = MejtaQuests.serviceOrNull();
			if (service != null) {
				server.execute(() -> service.onPlayerJoin(handler.player));
			}
		});

		ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
			QuestService service = MejtaQuests.serviceOrNull();
			if (service != null) {
				service.onPlayerDisconnect(handler.player.getUUID());
			}
		});

		ServerLifecycleEvents.SERVER_STARTED.register(server -> {
			runningServer = server;
			QuestService bootService = MejtaQuests.serviceOrNull();
			if (bootService != null) {
				bootService.validateCrates();
				bootService.communityGoal().syncBossBar(server);
			}
			cancelSampler();
			samplerTask = MejtaCoreAPI.scheduler().runEvery(SAMPLE_INTERVAL_TICKS, () -> {
				QuestService service = MejtaQuests.serviceOrNull();
				MinecraftServer s = runningServer;
				if (service != null && s != null) {
					service.sampleOnlinePlayers(s);
				}
			});
		});

		ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
			cancelSampler();
			runningServer = null;
			QuestService service = MejtaQuests.serviceOrNull();
			if (service != null) {
				service.clearSnapshots();
				service.communityGoal().clearBossBar();
			}
		});
	}

	public static MinecraftServer runningServer() {
		return runningServer;
	}

	private static void cancelSampler() {
		Scheduler.Task task = samplerTask;
		samplerTask = null;
		if (task != null) {
			task.cancel();
		}
	}
}
