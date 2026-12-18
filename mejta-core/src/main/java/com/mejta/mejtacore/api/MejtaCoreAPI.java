package com.mejta.mejtacore.api;

import java.nio.file.Path;
import java.util.Collection;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;

import org.slf4j.Logger;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.NameAndId;

import com.mejta.mejtacore.addons.AddonRegistry;
import com.mejta.mejtacore.audit.AuditTrail;
import com.mejta.mejtacore.api.addon.AddonDefinition;
import com.mejta.mejtacore.api.addon.AddonInfo;
import com.mejta.mejtacore.api.audit.AuditActor;
import com.mejta.mejtacore.api.audit.AuditService;
import com.mejta.mejtacore.api.bossbar.BossBarService;
import com.mejta.mejtacore.api.chat.ChatService;
import com.mejta.mejtacore.api.economy.EconomyService;
import com.mejta.mejtacore.api.enderchest.EnderChestService;
import com.mejta.mejtacore.api.metrics.Metrics;
import com.mejta.mejtacore.api.notify.NotificationService;
import com.mejta.mejtacore.api.permission.MejtaPermission;
import com.mejta.mejtacore.api.permission.PermissionService;
import com.mejta.mejtacore.api.rank.RankService;
import com.mejta.mejtacore.api.presence.PresenceService;
import com.mejta.mejtacore.api.server.Scheduler;
import com.mejta.mejtacore.api.status.PlayerStatusService;
import com.mejta.mejtacore.api.server.ServerCommandProvider;
import com.mejta.mejtacore.api.storage.DataStore;
import com.mejta.mejtacore.api.storage.RecordLog;
import com.mejta.mejtacore.api.storage.RecordLogOptions;
import com.mejta.mejtacore.bossbar.BossBars;
import com.mejta.mejtacore.chat.ChatManager;
import com.mejta.mejtacore.commands.ServerCommands;
import com.mejta.mejtacore.core.MejtaCore;
import com.mejta.mejtacore.core.TickScheduler;
import com.mejta.mejtacore.economy.Economy;
import com.mejta.mejtacore.enderchest.EnderChests;
import com.mejta.mejtacore.logging.MejtaLog;
import com.mejta.mejtacore.metrics.MetricRegistry;
import com.mejta.mejtacore.notify.NotificationBus;
import com.mejta.mejtacore.permissions.PermissionRegistry;
import com.mejta.mejtacore.permissions.Permissions;
import com.mejta.mejtacore.ranks.Ranks;
import com.mejta.mejtacore.presence.Presence;
import com.mejta.mejtacore.status.PlayerStatus;
import com.mejta.mejtacore.storage.RecordLogs;

/**
 * Entry point of the MejtaCore public API (common side: works on client and dedicated server).
 *
 * <h2>Registering an addon</h2>
 * Either declare a {@code "mejtacore"} entrypoint implementing {@link MejtaAddon} in your
 * {@code fabric.mod.json} (recommended), or call {@link #registerAddon(AddonDefinition)} from your
 * own {@code ModInitializer#onInitialize()}. Both ways work regardless of mod load order: MejtaCore
 * collects every registration made during the {@code main} initialization phase and resolves them
 * (dependency ordering, configuration loading, init callbacks) once that phase is over.
 *
 * <p>Client-only features (menu entries, client commands) are registered through
 * {@code com.mejta.mejtacore.api.client.MejtaCoreClientAPI}.
 *
 * <h2>Server features (API version 2)</h2>
 * Server commands under {@code /mejtaadmin}, permissions based on operator levels, notifications
 * and size-bounded record logs. They work on dedicated and integrated servers.
 *
 * <h2>API version 4 (MejtaCore 1.3.0)</h2>
 * Top-level commands ({@link #registerRootCommand}), a JSON data store ({@link #dataStore}), the
 * shared audit log ({@link #audit()}), presence for vanish-aware addons ({@link #presence()}), a
 * server-thread scheduler ({@link #scheduler()}), metrics ({@link #metrics()}), server-side menus
 * ({@code com.mejta.mejtacore.api.menu.ServerMenu}), and secret and experimental settings.
 *
 * <h2>API version 5 (MejtaCore 1.5.0)</h2>
 * Shared player status ({@link #status()}): who is AFK and who is in combat, tracked by MejtaCore so
 * every addon agrees.
 *
 * <h2>API version 6 (MejtaCore 1.8.0)</h2>
 * One shared economy ({@link #economy()}), like Vault: an economy addon provides the accounts, and
 * shops, crates and auction houses use them without depending on it.
 *
 * <h2>API version 7 (MejtaCore 1.9.0)</h2>
 * A shared look for chest menus: {@code PagedMenu} lists any number of entries over pages with a Back,
 * page, info and Close bar; {@code ServerMenu.Builder} gains {@code backButton}, {@code closeButton} and
 * {@code fillEmpty}; {@code MenuIcons} gains {@code filler}, {@code back}, {@code close} and {@code page}.
 *
 * <h2>API version 8 (MejtaCore 1.10.0)</h2>
 * Per-player ranks ({@link #ranks()}).
 *
 * <h2>API version 9 (MejtaCore 2.0.0)</h2>
 * Custom named ranks with inheritance, hex colors, gradients and tablist weights; the Permission Sync API
 * ({@link #permissions()}, {@code getInt}); per-rank view distance; chat formatting and custom join/leave messages
 * ({@link #chat()}); and priority queue soft slots.
 *
 * <h2>API version 10 (MejtaCore 2.1.0)</h2>
 * Decimal permission scaling ({@code getDouble}/{@code getMinDouble}), unified rank permissions sync, automatic
 * legacy rank file migration, and shared expanded Ender Chest service ({@link #enderChests()}).
 *
 * <h2>API version 11 (MejtaCore 2.2.0)</h2>
 * Shared server-wide Boss-Bar Event service ({@link #bossBars()}) and unlockable chat tags ({@link ChatService#chatTag}).
 *
 * <h2>API version 12 (MejtaCore 2.3.0)</h2>
 * Player balance convenience helpers ({@link #playerBalance(UUID)}, {@link #playerBalance(ServerPlayer)},
 * {@link EconomyService#formattedBalance}) for sidebar/HUD balance showcases.
 */
public final class MejtaCoreAPI {
	/**
	 * Version of the public API contract. Incremented when the API changes in a way addons may need
	 * to check for. Addons should prefer a {@code fabric.mod.json} version range on {@code mejtacore}.
	 */
	public static final int API_VERSION = 12;

	private MejtaCoreAPI() {
	}

	/**
	 * Registers an addon. Must be called during the {@code main} initialization phase (an addon's
	 * {@code onInitialize()} or a {@code "mejtacore"} entrypoint).
	 *
	 * @return {@code true} if the registration was accepted; {@code false} if it was rejected
	 *         (duplicate ID, registration window closed). The reason is logged and shown in
	 *         {@code /mejtacore addons}.
	 */
	public static boolean registerAddon(AddonDefinition definition) {
		return AddonRegistry.get().register(definition, "MejtaCoreAPI.registerAddon");
	}

	/** Returns the addon with the given ID, if it was registered (in any state). */
	public static Optional<AddonInfo> getAddon(String id) {
		return AddonRegistry.get().find(id);
	}

	/** Returns {@code true} if the addon exists and initialized successfully. */
	public static boolean isAddonActive(String id) {
		return getAddon(id).map(AddonInfo::isActive).orElse(false);
	}

	/** All registered addons (active and failed), sorted by ID. */
	public static Collection<AddonInfo> getAddons() {
		return AddonRegistry.get().all();
	}

	/** {@code true} once registration is closed and addons have been initialized. */
	public static boolean isReady() {
		return AddonRegistry.get().isFinalized();
	}

	/** Returns a logger named {@code MejtaCore/<name>} for use by an addon. */
	public static Logger logger(String name) {
		return MejtaLog.forAddon(name);
	}

	/** The installed MejtaCore mod version, e.g. {@code 1.1.0}. */
	public static String coreVersion() {
		return MejtaCore.version();
	}

	// ---------------------------------------------------------------- server commands (API 2)

	/**
	 * Adds server subcommands under {@code /mejtaadmin <addonId>}. Call during initialization (an
	 * addon's init callback is a good place); takes effect when the server builds its command tree.
	 * Commands of addons that failed to initialize are left out.
	 */
	public static void registerServerCommands(String addonId, ServerCommandProvider provider) {
		ServerCommands.addProvider(addonId, provider);
	}

	/**
	 * Adds a top-level server command such as {@code /invsee}. The provider receives the command's
	 * literal node; gate it with {@code requires(MejtaCoreAPI.requires(permission))}.
	 *
	 * <p>The same command is always also available as {@code /mejtaadmin <addonId> <name>}. The top-level
	 * name is not registered if Minecraft, another mod or another addon already uses it (a warning is
	 * logged), or if the server owner listed it in {@code commands.disabled} in {@code mejtacore.json}.
	 * Note that a mod registering the same name <i>after</i> MejtaCore cannot be detected.
	 *
	 * @param name lowercase letters, digits, {@code _} and {@code -}; at most 32 characters
	 * @since API version 4
	 */
	public static void registerRootCommand(String addonId, String name, ServerCommandProvider provider) {
		ServerCommands.addRootCommand(addonId, name, provider);
	}

	// ---------------------------------------------------------------- permissions (API 2)

	/** Whether the command source has {@code permission} (console and command blocks: per their level). */
	public static boolean hasPermission(CommandSourceStack source, MejtaPermission permission) {
		ServerPlayer player = source.getPlayer();
		return PermissionRegistry.check(source.permissions(), player == null ? null : player.getUUID(), permission);
	}

	/** By operator level, or (since API version 8) by the player's rank. */
	public static boolean hasPermission(ServerPlayer player, MejtaPermission permission) {
		return PermissionRegistry.check(player.permissions(), player.getUUID(), permission);
	}

	/**
	 * Whether a player who may be offline has {@code permission}, judged by the server's operator list
	 * (the same level they would have when online). Unknown players have level 0.
	 *
	 * @since API version 4
	 */
	public static boolean hasPermission(MinecraftServer server, NameAndId profile, MejtaPermission permission) {
		return PermissionRegistry.checkLevel(server.getProfilePermissions(profile).level(), permission)
				|| PermissionRegistry.byRank(profile.id(), permission);
	}

	/** For Brigadier: {@code Commands.literal("x").requires(MejtaCoreAPI.requires(MY_PERMISSION))}. */
	public static Predicate<CommandSourceStack> requires(MejtaPermission permission) {
		return source -> hasPermission(source, permission);
	}

	// ---------------------------------------------------------------- notifications (API 2)

	public static NotificationService notifications() {
		return NotificationBus.get();
	}

	// ---------------------------------------------------------------- storage (API 2)

	/**
	 * Folder for an addon's runtime data ({@code <game dir>/mejta-data/<addonId>/}). Not created
	 * until something is written to it.
	 *
	 * @throws IllegalArgumentException if no addon with that ID is registered
	 */
	public static Path dataDirectory(String addonId) {
		return RecordLogs.dataDirectory(addonId);
	}

	/**
	 * Opens (or returns the already open) record log {@code <name>.jsonl} in the addon's data
	 * folder.
	 *
	 * @param name lowercase letters, digits, {@code _} and {@code -}
	 * @throws IllegalArgumentException if no addon with that ID is registered or the name is invalid
	 */
	public static RecordLog recordLog(String addonId, String name, RecordLogOptions options) {
		return RecordLogs.open(addonId, name, options);
	}

	/**
	 * The addon's JSON data store, {@code mejta-data/<addonId>/store/}.
	 *
	 * @throws IllegalArgumentException if no addon with that ID is registered
	 * @since API version 4
	 */
	public static DataStore dataStore(String addonId) {
		return RecordLogs.dataStore(addonId);
	}

	// ---------------------------------------------------------------- audit, presence, scheduler (API 4)

	/** @since API version 4 */
	public static AuditService audit() {
		return AuditTrail.get();
	}

	/** The actor behind a command: the player, or the console/command block by its name. @since API version 4 */
	public static AuditActor actor(CommandSourceStack source) {
		ServerPlayer player = source.getPlayer();
		return player != null ? actor(player) : AuditActor.server(source.getTextName());
	}

	/** @since API version 4 */
	public static AuditActor actor(ServerPlayer player) {
		return AuditActor.player(player.getGameProfile().name(), player.getUUID());
	}

	/** @since API version 4 */
	public static PresenceService presence() {
		return Presence.get();
	}

	/** @since API version 4 */
	public static Scheduler scheduler() {
		return TickScheduler.get();
	}

	/** Timers, counters and gauges for performance tools such as MejtaPerf. @since API version 4 */
	public static Metrics metrics() {
		return MetricRegistry.get();
	}

	/** Who is AFK and who is in combat. @since API version 5 */
	public static PlayerStatusService status() {
		return PlayerStatus.get();
	}

	/**
	 * The shared economy: balances, payments and formatting. An economy addon such as MejtaEconomy
	 * provides it; check {@link EconomyService#isAvailable()} first.
	 *
	 * @since API version 6
	 */
	public static EconomyService economy() {
		return Economy.get();
	}

	/**
	 * Formatted economy balance for {@code player} (e.g. {@code "$12.50"}), or empty string if no economy addon
	 * is installed.
	 *
	 * @since API version 12
	 */
	public static String playerBalance(UUID player) {
		return economy().formattedBalance(player);
	}

	/**
	 * Formatted economy balance for {@code player}, or empty string if no economy addon is installed.
	 *
	 * @since API version 12
	 */
	public static String playerBalance(ServerPlayer player) {
		return economy().formattedBalance(player);
	}

	/**
	 * Players' configurable ranks, inheritance, prefixes and rank management.
	 *
	 * @since API version 8 (custom named ranks in API version 9)
	 */
	public static RankService ranks() {
		return Ranks.get();
	}

	/**
	 * Permission Sync API: check string nodes and read numeric/string perks ({@code getInt}, {@code getMinInt})
	 * scaled automatically from the player's rank inheritance chain.
	 *
	 * @since API version 9
	 */
	public static PermissionService permissions() {
		return Permissions.get();
	}

	/**
	 * Shared chat formatting, nicknames, and custom join/leave messages.
	 *
	 * @since API version 9
	 */
	public static ChatService chat() {
		return ChatManager.get();
	}

	/**
	 * Shared expanded Ender Chest service (3–6 rows) so addons such as MejtaQoL and MejtaUtils interoperate
	 * without depending on each other directly.
	 *
	 * @since API version 10
	 */
	public static EnderChestService enderChests() {
		return EnderChests.get();
	}

	/**
	 * Shared server-wide Boss-Bar Event service for key-alls, community goals, and server restarts.
	 *
	 * @since API version 11
	 */
	public static BossBarService bossBars() {
		return BossBars.get();
	}
}
