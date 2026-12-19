package com.mejta.mejtaquests;

import net.fabricmc.fabric.api.entity.event.v1.ServerEntityCombatEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import com.mejta.mejtacore.api.MejtaCoreAPI;
import com.mejta.mejtacore.api.notify.Notification;
import com.mejta.mejtacore.api.notify.NotificationProvider;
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

		ServerMessageEvents.ALLOW_CHAT_MESSAGE.register((message, sender, params) -> {
			QuestService service = MejtaQuests.serviceOrNull();
			if (service == null) {
				return true;
			}
			CommunityGoalService community = service.communityGoal();
			if (!community.isEnabled()) {
				return true;
			}
			var state = community.currentGoal();
			if (state.phase() != CommunityGoalService.Phase.VOTING) {
				return true;
			}
			Integer option = CommunityGoalService.parseVoteChoice(message.signedContent(), state.options().size());
			if (option == null || !MejtaCoreAPI.hasPermission(sender, QuestPermissions.USE)) {
				return true;
			}
			if (!community.vote(sender.getUUID(), option)) {
				return true;
			}
			CommunityGoalService.EventTemplate template = CommunityGoalService.templateById(state.options().get(option - 1));
			sender.sendSystemMessage(Component.literal("[Community Event] Vote counted" + (template != null ? " for " + template.title() : "")
					+ ".").withStyle(ChatFormatting.GREEN));
			return false;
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

		MejtaCoreAPI.notifications().registerProvider(new QuestAuditBridge());
		ServerLifecycleEvents.SERVER_STARTED.register(server -> {
			runningServer = server;
			QuestService bootService = MejtaQuests.serviceOrNull();
			if (bootService != null) {
				bootService.validateCrates();
				bootService.communityGoal().onServerStarted(server);
			}
			cancelSampler();
			samplerTask = MejtaCoreAPI.scheduler().runEvery(SAMPLE_INTERVAL_TICKS, () -> {
				QuestService service = MejtaQuests.serviceOrNull();
				MinecraftServer s = runningServer;
				if (service != null && s != null) {
					service.sampleOnlinePlayers(s);
					service.communityGoal().tick(s);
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

	/**
	 * Mirrors MejtaCrates crate openings and MejtaMarket sales from MejtaCore's audit notifications into
	 * {@code CRATE_OPEN} and {@code MARKET_SALE} quests, without depending on either addon directly.
	 */
	private static final class QuestAuditBridge implements NotificationProvider {
		@Override
		public String id() {
			return "mejtaquests-bridge";
		}

		@Override
		public boolean accepts(Notification notification) {
			if (notification == null || notification.fields() == null) {
				return false;
			}
			String channel = notification.channel();
			if (!"mejtacrates.audit".equals(channel) && !"mejtamarket.audit".equals(channel)) {
				return false;
			}
			String outcome = notification.fields().get("outcome");
			return outcome == null || "SUCCESS".equals(outcome);
		}

		@Override
		public void deliver(Notification notification) {
			MinecraftServer server = runningServer;
			if (server == null) {
				return;
			}
			server.execute(() -> {
				QuestService service = MejtaQuests.serviceOrNull();
				MinecraftServer current = runningServer;
				if (service == null || current == null) {
					return;
				}
				var fields = notification.fields();
				String action = fields.getOrDefault("action", "");
				String uuidText = fields.getOrDefault("uuid", "");
				String name = fields.getOrDefault("target", "");
				if (uuidText.isEmpty()) {
					return;
				}
				java.util.UUID uuid;
				try {
					uuid = java.util.UUID.fromString(uuidText);
				} catch (IllegalArgumentException e) {
					return;
				}
				if ("mejtacrates.audit".equals(notification.channel()) && "crate.open".equals(action)) {
					String crate = fields.getOrDefault("crate", "any");
					service.onCrateOpened(uuid, name, crate, current);
				} else if ("mejtamarket.audit".equals(notification.channel())
						&& ("market.buy".equals(action) || "market.fill".equals(action))) {
					String item = fields.getOrDefault("item", "any");
					int space = item.indexOf(' ');
					String itemId = space > 0 ? item.substring(0, space) : item;
					service.onMarketSale(uuid, name, itemId, current);
				}
			});
		}
	}

	private static void cancelSampler() {
		Scheduler.Task task = samplerTask;
		samplerTask = null;
		if (task != null) {
			task.cancel();
		}
	}
}
