package com.mejta.mejtadiscord;

import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;

import com.google.gson.JsonObject;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.advancements.DisplayInfo;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import com.mejta.mejtacore.api.AddonRegistrar;
import com.mejta.mejtacore.api.MejtaAddon;
import com.mejta.mejtacore.api.MejtaCoreAPI;
import com.mejta.mejtacore.api.addon.AddonDefinition;
import com.mejta.mejtacore.api.audit.AuditEntry;
import com.mejta.mejtacore.api.audit.AuditOutcome;
import com.mejta.mejtacore.api.config.ConfigHandle;
import com.mejta.mejtacore.api.metrics.Metrics;
import com.mejta.mejtacore.api.notify.Notification;
import com.mejta.mejtacore.api.notify.Severity;
import com.mejta.mejtacore.api.storage.DataStore;
import com.mejta.mejtadiscord.alerts.GrimAcBridge;
import com.mejta.mejtadiscord.net.Bridge;
import com.mejta.mejtadiscord.net.DiscordRestClient;
import com.mejta.mejtadiscord.net.GatewayClient;
import com.mejta.mejtadiscord.net.SlashCommands;
import com.mejta.mejtadiscord.sync.LinkCommands;
import com.mejta.mejtadiscord.sync.LinkManager;
import com.mejta.mejtadiscord.sync.LinkStore;
import com.mejta.mejtadiscord.sync.RoleSyncService;
import com.mejta.mejtadiscord.text.Embeds;
import com.mejta.mejtadiscord.text.Inbound;
import com.mejta.mejtadiscord.text.Redactor;
import com.mejta.mejtadiscord.text.Routing;
import com.mejta.mejtadiscord.text.Sanitizer;

/**
 * MejtaDiscord v2.2.0 entrypoint. Bridges MejtaCore notifications (MejtaAC, crate wins, community
 * quests) and GrimAC violations to Discord webhooks, relays two-way chat with avatars/replies/attachments
 * and server lifecycle/crash notices, handles Discord slash commands ({@code /players}, {@code /tps},
 * {@code /link}), and syncs Discord roles and Server Boosters to MejtaCore ranks.
 *
 * <p>Connections live from server start to server stop. With nothing configured it stays harmless.
 */
public final class MejtaDiscord implements MejtaAddon {
	public static final String ID = "mejtadiscord";
	/** MejtaDiscord's own warnings (a deleted webhook, a refused bot token); never sent to Discord. */
	public static final String CHANNEL_STATUS = ID + ".status";

	private static final URI GATEWAY = URI.create("wss://gateway.discord.gg");

	/** Settings read once per change, so the notification, gateway and server threads never read the config file. */
	record Snapshot(boolean enabled, Routing routing, Severity minSeverity, String notifyUsername, String notifyAvatar,
			boolean chatToDiscord, String chatUsername, String chatAvatar, boolean joinLeave, boolean deaths, boolean advancements,
			boolean chatToMinecraft, String minecraftFormat, int maxLength, int ratePerMinute, int globalPerMinute,
			List<String> filteredWords, boolean slashCommandsEnabled, String applicationId, String chatChannelId,
			RoleSyncService.SyncConfig syncConfig, GrimAcBridge.Config grimConfig,
			LifecycleBridge.Config lifecycleConfig, boolean eventsCrateWins, boolean eventsCommunityQuests) {
	}

	private static volatile ConfigHandle config;
	private static volatile Logger log;
	private static volatile Snapshot snapshot;
	private static volatile Redactor redactor;
	private static volatile Bridge bridge;
	private static volatile DiscordRestClient restClient;
	private static volatile SlashCommands slashCommands;
	private static volatile LinkStore linkStore;
	private static volatile LinkManager linkManager;
	private static volatile RoleSyncService roleSync;
	private static volatile LinkCommands linkCommands;
	private static volatile GrimAcBridge grimAcBridge;
	private static volatile LifecycleBridge lifecycleBridge;
	private static volatile Metrics.Registration linkedAccountsGauge;
	/** Created with the bridge and shut down after it, so no HTTP client threads outlive a server run. */
	private static volatile HttpClient http;
	private static volatile MinecraftServer server;
	private static final DiscordNotifications NOTIFICATIONS = new DiscordNotifications();
	private static final ChatRelay RELAY = new ChatRelay();

	@Override
	public void registerAddons(AddonRegistrar registrar) {
		registrar.register(AddonDefinition.builder(ID)
				.name("MejtaDiscord")
				.version(FabricLoader.getInstance().getModContainer(ID)
						.map(c -> c.getMetadata().getVersion().getFriendlyString()).orElse("unknown"))
				.description("Two-way Discord chat, role/rank sync, slash commands, and anti-cheat alert bridging")
				.icon("minecraft:bell")
				.config(DiscordSettings.SPEC)
				.permissions(DiscordPermissions.ALL)
				.onInitialize(ctx -> {
					config = ctx.config().orElseThrow();
					log = ctx.logger();
					redactor = new Redactor();
					snapshot = readSnapshot();
					DataStore dataStore = MejtaCoreAPI.dataStore(ID);
					linkStore = new LinkStore(dataStore);
					int loadedLinks = linkStore.loadAll();
					linkManager = new LinkManager(linkStore);
					roleSync = new RoleSyncService(linkStore, () -> restClient, () -> {
						Snapshot s = snapshot;
						return s == null ? null : s.syncConfig();
					}, () -> server, log, redactor);
					linkCommands = new LinkCommands(() -> linkManager, () -> roleSync);
					slashCommands = new SlashCommands(() -> restClient, MejtaDiscord::collectServerStats,
							() -> linkManager, MejtaDiscord::onAccountLinked, redactor, log,
							MejtaCoreAPI.metrics().counter(ID, "slash_commands"));
					grimAcBridge = GrimAcBridge.create(() -> {
						Snapshot s = snapshot;
						return s == null ? null : s.grimConfig();
					}, (webhook, payload, important) -> {
						Bridge b = bridge;
						Snapshot s = snapshot;
						return b != null && s != null && s.enabled() && b.send(webhook, payload, important);
					}, () -> server, log);
					lifecycleBridge = new LifecycleBridge(dataStore, () -> {
						Snapshot s = snapshot;
						return s == null ? null : s.lifecycleConfig();
					}, (webhook, payload, important) -> {
						Bridge b = bridge;
						Snapshot s = snapshot;
						return b != null && s != null && s.enabled() && b.send(webhook, payload, important);
					}, System::currentTimeMillis, log);
					linkedAccountsGauge = MejtaCoreAPI.metrics().gauge(ID, "linked_accounts", () -> linkStore.count());

					config.addChangeListener(MejtaDiscord::settingsChanged);
					MejtaCoreAPI.notifications().registerProvider(NOTIFICATIONS);
					MejtaCoreAPI.registerServerCommands(ID, MejtaDiscord::adminCommands);
					linkCommands.registerRootCommands();
					RELAY.register();
					ServerPlayConnectionEvents.JOIN.register((handler, sender, srv) -> {
						ServerPlayer player = handler.getPlayer();
						LinkManager lm = linkManager;
						RoleSyncService rs = roleSync;
						if (lm != null && rs != null) {
							lm.getLink(player.getUUID()).ifPresent(rec -> {
								if (!player.getGameProfile().name().equals(rec.mcName())) {
									LinkStore.LinkRecord updated = rec.withNames(player.getGameProfile().name(), rec.discordName());
									linkStore.put(updated);
									rs.syncPlayerAsync(updated);
								} else {
									rs.syncPlayerAsync(rec);
								}
							});
						}
						if (lifecycleBridge != null) {
							srv.execute(() -> lifecycleBridge.updatePlayerCount(srv));
						}
					});
					ServerPlayConnectionEvents.DISCONNECT.register((handler, srv) -> {
						if (lifecycleBridge != null) {
							srv.execute(() -> lifecycleBridge.updatePlayerCount(srv));
						}
					});
					ServerLifecycleEvents.SERVER_STARTED.register(MejtaDiscord::serverStarted);
					ServerLifecycleEvents.SERVER_STOPPING.register(MejtaDiscord::serverStopping);
					ServerLifecycleEvents.SERVER_STOPPED.register(s -> stopBridge());
					log.info("MejtaDiscord initialized ({} linked account(s) loaded)", loadedLinks);
				})
				.build());
	}

	// ---------------------------------------------------------------- lifecycle

	private static void serverStarted(MinecraftServer started) {
		server = started;
		HttpClient client = HttpClient.newBuilder()
				.connectTimeout(Duration.ofSeconds(10))
				.proxy(ProxySelector.getDefault())
				.build();
		http = client;
		restClient = new DiscordRestClient(client, redactor, log, () -> {
			ConfigHandle c = config;
			return c == null ? "" : c.get(DiscordSettings.BOT_TOKEN);
		});
		if (slashCommands != null) {
			slashCommands.start();
		}
		if (roleSync != null) {
			roleSync.start();
		}
		if (grimAcBridge != null) {
			grimAcBridge.tryHook();
		}
		Bridge b = new Bridge(client, redactor, log, new BridgeEvents(), GATEWAY, 1000);
		Bridge.Config cfg = bridgeConfig();
		logStartupIntentRequirements(cfg);
		b.apply(cfg);
		bridge = b;
		String status = String.join("; ", b.statusLines());
		log.info("MejtaDiscord: {}", status);
		if (lifecycleBridge != null) {
			lifecycleBridge.onServerStarted(started);
		}
	}

	private static void serverStopping(MinecraftServer stopping) {
		if (lifecycleBridge != null) {
			lifecycleBridge.onServerStopping(stopping);
		}
		server = null;
	}

	private static void logStartupIntentRequirements(Bridge.Config cfg) {
		if (cfg == null || !cfg.enabled() || cfg.token().isEmpty()) {
			return;
		}
		boolean chatIn = cfg.chatToMinecraft() && !cfg.channelId().isEmpty();
		boolean sync = cfg.syncEnabled();
		if (chatIn && sync) {
			log.info("MejtaDiscord requires Discord Privileged Gateway Intents: Message Content Intent (Discord->MC chat) and Server Members Intent (live GUILD_MEMBER_UPDATE role sync) — {}",
					GatewayClient.DEVELOPER_PORTAL_INTENTS_PATH);
		} else if (chatIn) {
			log.info("MejtaDiscord requires Discord Privileged Gateway Intent: Message Content Intent (Discord->MC chat) — {}",
					GatewayClient.DEVELOPER_PORTAL_INTENTS_PATH);
		} else if (sync) {
			log.info("MejtaDiscord requires Discord Privileged Gateway Intent: Server Members Intent (live GUILD_MEMBER_UPDATE role sync) — {}",
					GatewayClient.DEVELOPER_PORTAL_INTENTS_PATH);
		}
	}

	private static void stopBridge() {
		if (roleSync != null) {
			roleSync.stop();
		}
		if (slashCommands != null) {
			slashCommands.stop();
		}
		Bridge b = bridge;
		bridge = null;
		if (b != null) {
			b.close(Duration.ofSeconds(3)); // gives the last alerts (for example kicks during shutdown) a moment to go out
		}
		restClient = null;
		HttpClient client = http;
		http = null;
		if (client != null) {
			client.shutdownNow(); // after the bridge: anything still in flight has had its chance
		}
	}

	private static void settingsChanged() {
		snapshot = readSnapshot();
		NOTIFICATIONS.settingsChanged();
		Bridge b = bridge;
		if (b != null) {
			b.apply(bridgeConfig());
		}
		if (roleSync != null && server != null) {
			roleSync.reschedulePeriodic();
		}
	}

	private static Snapshot readSnapshot() {
		ConfigHandle c = config;
		RoleSyncService.SyncConfig syncCfg = new RoleSyncService.SyncConfig(
				c.get(DiscordSettings.SYNC_ENABLED),
				c.get(DiscordSettings.SYNC_GUILD_ID),
				c.get(DiscordSettings.SYNC_BOOSTER_ROLE_ID),
				c.get(DiscordSettings.SYNC_BOOSTER_RANK),
				RoleSyncService.mergeMappings(
						c.get(DiscordSettings.SYNC_ROLE_MAPPINGS),
						c.raw(DiscordSettings.SYNC_ROLE_MAP_SECTION)),
				c.get(DiscordSettings.SYNC_INTERVAL_MINUTES));
		GrimAcBridge.Config grimCfg = new GrimAcBridge.Config(
				c.get(DiscordSettings.GRIMAC_ENABLED),
				c.get(DiscordSettings.GRIMAC_WEBHOOK),
				c.get(DiscordSettings.GRIMAC_MIN_VL),
				c.get(DiscordSettings.GRIMAC_COOLDOWN_SECONDS),
				c.get(DiscordSettings.NOTIFY_USERNAME),
				c.get(DiscordSettings.NOTIFY_AVATAR));
		LifecycleBridge.Config lifecycleCfg = new LifecycleBridge.Config(
				c.get(DiscordSettings.LIFECYCLE_ENABLED),
				c.get(DiscordSettings.LIFECYCLE_WEBHOOK),
				c.get(DiscordSettings.LIFECYCLE_CRASH_DETECTION),
				c.get(DiscordSettings.NOTIFY_USERNAME),
				c.get(DiscordSettings.NOTIFY_AVATAR));
		return new Snapshot(
				c.get(DiscordSettings.ENABLED),
				Routing.parse(c.get(DiscordSettings.NOTIFY_ROUTING)),
				c.get(DiscordSettings.NOTIFY_MIN_SEVERITY),
				c.get(DiscordSettings.NOTIFY_USERNAME),
				c.get(DiscordSettings.NOTIFY_AVATAR),
				c.get(DiscordSettings.CHAT_TO_DISCORD),
				c.get(DiscordSettings.CHAT_USERNAME),
				c.get(DiscordSettings.CHAT_AVATAR),
				c.get(DiscordSettings.CHAT_JOIN_LEAVE),
				c.get(DiscordSettings.CHAT_DEATHS),
				c.get(DiscordSettings.CHAT_ADVANCEMENTS),
				c.get(DiscordSettings.CHAT_TO_MINECRAFT),
				c.get(DiscordSettings.CHAT_FORMAT),
				c.get(DiscordSettings.CHAT_MAX_LENGTH),
				c.get(DiscordSettings.CHAT_RATE),
				c.get(DiscordSettings.CHAT_GLOBAL_RATE),
				Sanitizer.words(c.get(DiscordSettings.CHAT_WORD_FILTER)),
				c.get(DiscordSettings.SLASH_COMMANDS_ENABLED),
				c.get(DiscordSettings.BOT_APPLICATION_ID),
				c.get(DiscordSettings.CHAT_CHANNEL),
				syncCfg,
				grimCfg,
				lifecycleCfg,
				c.get(DiscordSettings.EVENTS_CRATE_WINS),
				c.get(DiscordSettings.EVENTS_COMMUNITY_QUESTS));
	}

	private static Bridge.Config bridgeConfig() {
		ConfigHandle c = config;
		Map<String, String> webhooks = new LinkedHashMap<>();
		webhooks.put("default", c.get(DiscordSettings.WEBHOOK_DEFAULT));
		webhooks.put("alerts", c.get(DiscordSettings.WEBHOOK_ALERTS));
		webhooks.put("staff", c.get(DiscordSettings.WEBHOOK_STAFF));
		// The chat webhook is passed even when chat.to_discord is off, so it is still redacted from logs.
		return new Bridge.Config(c.get(DiscordSettings.ENABLED), webhooks, c.get(DiscordSettings.CHAT_WEBHOOK),
				c.get(DiscordSettings.CHAT_TO_DISCORD), c.get(DiscordSettings.CHAT_TO_MINECRAFT), c.get(DiscordSettings.BOT_TOKEN),
				c.get(DiscordSettings.CHAT_CHANNEL), c.get(DiscordSettings.MAX_ATTEMPTS), c.get(DiscordSettings.QUEUE_SIZE),
				c.get(DiscordSettings.SLASH_COMMANDS_ENABLED), c.get(DiscordSettings.SYNC_ENABLED));
	}

	// ---------------------------------------------------------------- cross-component hooks

	/** Called by {@link com.mejta.mejtadiscord.mixin.PlayerAdvancementsMixin} on the server thread. */
	public static void onAdvancement(ServerPlayer player, DisplayInfo display) {
		RELAY.onAdvancement(player, display);
	}

	/** Handles {@code !link <CODE>} sent in the bridged Discord chat channel. */
	static void handleChatLink(String discordId, String discordName, String code) {
		LinkManager lm = linkManager;
		if (lm == null) {
			return;
		}
		LinkManager.LinkResult result = lm.completeLink(code, discordId, discordName);
		if (result.success() && result.record() != null) {
			onAccountLinked(result.record());
		}
		Snapshot s = snapshot;
		DiscordRestClient rest = restClient;
		if (rest != null && s != null && !s.chatChannelId().isEmpty()) {
			// Reply off the gateway thread so we never block WebSocket dispatch.
			Thread reply = new Thread(() -> rest.sendChannelMessage(s.chatChannelId(), result.message()), "MejtaDiscord-LinkReply");
			reply.setDaemon(true);
			reply.start();
		}
	}

	private static void onAccountLinked(LinkStore.LinkRecord record) {
		MejtaCoreAPI.audit().record(AuditEntry.builder(ID, "discord.link")
				.actor(com.mejta.mejtacore.api.audit.AuditActor.player(record.mcName(), record.mcUuid()))
				.target(record.discordId())
				.outcome(AuditOutcome.SUCCESS)
				.build());
		MinecraftServer srv = server;
		if (srv != null) {
			srv.execute(() -> {
				ServerPlayer player = srv.getPlayerList().getPlayer(record.mcUuid());
				if (player != null) {
					String who = record.discordName().isEmpty() ? record.discordId() : record.discordName();
					player.sendSystemMessage(Component.literal("[Discord] ").withStyle(ChatFormatting.BLUE)
							.append(Component.literal("Successfully linked to Discord user ").withStyle(ChatFormatting.GREEN))
							.append(Component.literal(who).withStyle(ChatFormatting.WHITE))
							.append(Component.literal("!").withStyle(ChatFormatting.GREEN)));
				}
			});
		}
		if (roleSync != null) {
			roleSync.syncPlayerAsync(record);
		}
	}

	private static SlashCommands.ServerStats collectServerStats() {
		MinecraftServer srv = server;
		if (srv == null) {
			return null;
		}
		try {
			return srv.submit(() -> {
				List<String> visible = MejtaCoreAPI.presence().publiclyOnline(srv).stream()
						.map(p -> p.getGameProfile().name())
						.sorted(String.CASE_INSENSITIVE_ORDER)
						.toList();
				long avgNanos = srv.getAverageTickTimeNanos();
				Runtime rt = Runtime.getRuntime();
				long usedMb = (rt.totalMemory() - rt.freeMemory()) / (1024L * 1024L);
				long maxMb = rt.maxMemory() / (1024L * 1024L);
				return new SlashCommands.ServerStats(visible, srv.getMaxPlayers(),
						computeTps(avgNanos), computeMspt(avgNanos), usedMb, maxMb);
			}).get(3, TimeUnit.SECONDS);
		} catch (Exception e) {
			return null;
		}
	}

	/** Converts Minecraft's average tick duration in nanoseconds to MSPT. */
	public static double computeMspt(long averageTickTimeNanos) {
		return averageTickTimeNanos <= 0L ? 0.0 : averageTickTimeNanos / 1_000_000.0;
	}

	/** Converts Minecraft's average tick duration in nanoseconds to live TPS (capped at 20.0). */
	public static double computeTps(long averageTickTimeNanos) {
		double mspt = computeMspt(averageTickTimeNanos);
		return mspt <= 0.0 ? 20.0 : Math.min(20.0, 1000.0 / mspt);
	}

	/** Runs on MejtaDiscord's threads. Problems reach admins in game and in the log, never in Discord itself. */
	private static final class BridgeEvents implements Bridge.Events {
		@Override
		public void inbound(Inbound message) {
			RELAY.toMinecraft(message);
		}

		@Override
		public void webhookDisabled(String webhook, int httpStatus) {
			String key = webhook.equals(Bridge.CHAT) ? "chat.webhook.url" : "webhook." + webhook + ".url";
			warnAdmins("Discord webhook '" + webhook + "' stopped",
					"Discord answered " + httpStatus + ": the webhook was deleted or its URL is wrong. Set a new one with "
							+ "/mejtaadmin config set " + ID + " " + key + " <url>, or, if the problem was fixed in Discord, run /mejtaadmin "
							+ ID + " reconnect.");
		}

		@Override
		public void dropped(String webhook, long total) {
			log.warn("{} message(s) for Discord webhook '{}' were dropped so far (queue full or Discord unreachable)", total, webhook);
		}

		@Override
		public void gatewayState(GatewayClient.State state, String detail) {
			if (state == GatewayClient.State.FAILED) {
				String title = detail != null && detail.contains("4014")
						? "Discord bot stopped (4014: Disallowed Privileged Intents)"
						: "Discord bot stopped";
				warnAdmins(title, "Discord gateway stopped: " + detail
						+ ". Fix the setting, then run /mejtaadmin " + ID + " reconnect.");
			}
		}

		@Override
		public void gatewayReady(String botUserId, String learnedAppId) {
			Snapshot s = snapshot;
			SlashCommands sc = slashCommands;
			if (s == null || sc == null || !s.enabled() || !s.slashCommandsEnabled()) {
				return;
			}
			String appId = !s.applicationId().isEmpty() ? s.applicationId() : learnedAppId;
			if (!appId.isEmpty()) {
				sc.registerCommandsAsync(appId, s.syncConfig().guildId());
			}
		}

		@Override
		public void interaction(JsonObject interaction) {
			Snapshot s = snapshot;
			SlashCommands sc = slashCommands;
			if (s != null && sc != null && s.enabled() && s.slashCommandsEnabled()) {
				sc.handleInteractionAsync(interaction);
			}
		}

		@Override
		public void guildMemberUpdate(JsonObject memberJson) {
			RoleSyncService rs = roleSync;
			if (rs == null || memberJson == null) {
				return;
			}
			String guildId = memberJson.has("guild_id") && memberJson.get("guild_id").isJsonPrimitive()
					? memberJson.get("guild_id").getAsString() : "";
			DiscordRestClient.GuildMember.fromJson(memberJson, "")
					.ifPresent(member -> rs.onGuildMemberUpdate(guildId, member));
		}
	}

	private static void warnAdmins(String title, String message) {
		log.warn("{}: {}", title, message);
		MejtaCoreAPI.notifications().publish(Notification.builder(ID, CHANNEL_STATUS)
				.severity(Severity.WARNING)
				.title(title)
				.message(message)
				.inGameAudience(DiscordPermissions.ADMIN)
				.build());
	}

	// ---------------------------------------------------------------- /mejtaadmin mejtadiscord

	private static void adminCommands(LiteralArgumentBuilder<CommandSourceStack> root, CommandBuildContext buildContext) {
		root.then(Commands.literal("status")
						.requires(MejtaCoreAPI.requires(DiscordPermissions.STATUS))
						.executes(MejtaDiscord::status))
				.then(Commands.literal("test")
						.requires(MejtaCoreAPI.requires(DiscordPermissions.ADMIN))
						.then(Commands.argument("webhook", StringArgumentType.word())
								.suggests((ctx, builder) -> SharedSuggestionProvider.suggest(
										List.of("default", "alerts", "staff", Bridge.CHAT), builder))
								.executes(MejtaDiscord::test)))
				.then(Commands.literal("reconnect")
						.requires(MejtaCoreAPI.requires(DiscordPermissions.ADMIN))
						.executes(MejtaDiscord::reconnect));
		if (linkCommands != null) {
			linkCommands.registerAdminSubcommands(root);
		}
	}

	private static int status(CommandContext<CommandSourceStack> ctx) {
		Bridge b = bridge;
		List<String> lines = b == null ? List.of("Not running.") : b.statusLines();
		ctx.getSource().sendSystemMessage(Component.literal("MejtaDiscord:").withStyle(ChatFormatting.GOLD));
		for (String line : lines) {
			ctx.getSource().sendSystemMessage(Component.literal(" " + line).withStyle(ChatFormatting.GRAY));
		}
		Snapshot s = snapshot;
		if (s != null && linkStore != null) {
			ctx.getSource().sendSystemMessage(Component.literal(" Role sync: "
					+ (s.syncConfig().isActive() ? "active" : s.syncConfig().enabled() ? "needs sync.guild_id" : "off")
					+ ", " + linkStore.count() + " linked account(s)").withStyle(ChatFormatting.GRAY));
		}
		if (grimAcBridge != null) {
			ctx.getSource().sendSystemMessage(Component.literal(" GrimAC bridge: "
					+ (grimAcBridge.isHooked() ? "hooked" : "not detected")).withStyle(ChatFormatting.GRAY));
		}
		return lines.size();
	}

	private static int test(CommandContext<CommandSourceStack> ctx) {
		String webhook = StringArgumentType.getString(ctx, "webhook");
		Bridge b = bridge;
		Snapshot s = snapshot;
		boolean queued = b != null && s != null && b.send(webhook, Embeds.payload(s.notifyUsername(), s.notifyAvatar(),
				"MejtaDiscord test", "Test message requested by " + ctx.getSource().getTextName() + ".", Severity.INFO.name(), Map.of(),
				ID + ".test", Instant.now()), true);
		MejtaCoreAPI.audit().record(AuditEntry.builder(ID, "discord.test")
				.actor(MejtaCoreAPI.actor(ctx.getSource()))
				.target(webhook)
				.outcome(queued ? AuditOutcome.SUCCESS : AuditOutcome.FAILED)
				.build());
		if (!queued) {
			ctx.getSource().sendFailure(Component.literal("Webhook '" + webhook + "' is not set, disabled or busy. See /mejtaadmin " + ID + " status."));
			return 0;
		}
		ctx.getSource().sendSuccess(() -> Component.literal("Test message queued for '" + webhook + "'. Check Discord, or /mejtaadmin "
				+ ID + " status in a few seconds."), false);
		return 1;
	}

	/** Reconnects the bot and gives stopped (refused) webhooks another try. */
	private static int reconnect(CommandContext<CommandSourceStack> ctx) {
		Bridge b = bridge;
		boolean started = b != null && b.reconnectGateway();
		List<String> reenabled = b == null ? List.of() : b.reenableWebhooks();
		boolean done = started || !reenabled.isEmpty();
		MejtaCoreAPI.audit().record(AuditEntry.builder(ID, "discord.reconnect")
				.actor(MejtaCoreAPI.actor(ctx.getSource()))
				.outcome(done ? AuditOutcome.SUCCESS : AuditOutcome.FAILED)
				.build());
		if (!done) {
			ctx.getSource().sendFailure(Component.literal("Nothing to reconnect: the Discord to Minecraft relay is off or not set up "
					+ "(bot.token and chat.to_minecraft.channel_id), and no webhook is stopped."));
			return 0;
		}
		String message = (started ? "Reconnecting the bot to Discord." : "The bot is off or not set up; not reconnected.")
				+ (reenabled.isEmpty() ? " No webhook was stopped." : " Webhooks enabled again: " + String.join(", ", reenabled)
						+ ". If Discord still refuses them, they stop again and you are told.");
		ctx.getSource().sendSuccess(() -> Component.literal(message), true);
		return 1;
	}

	// ---------------------------------------------------------------- accessors

	static Snapshot snapshot() {
		return snapshot;
	}

	static Bridge bridge() {
		return bridge;
	}

	static MinecraftServer server() {
		return server;
	}

	static Logger log() {
		return log;
	}
}
