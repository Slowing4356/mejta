package com.mejta.mejtacore.permissions;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import net.minecraft.server.permissions.Permission;
import net.minecraft.server.permissions.PermissionLevel;
import net.minecraft.server.permissions.PermissionSet;

import com.mejta.mejtacore.api.addon.AddonInfo;
import com.mejta.mejtacore.api.config.ConfigHandle;
import com.mejta.mejtacore.api.config.ConfigSpec;
import com.mejta.mejtacore.api.config.Setting;
import com.mejta.mejtacore.api.permission.MejtaPermission;
import com.mejta.mejtacore.config.ConfigManager;
import com.mejta.mejtacore.logging.MejtaLog;
import com.mejta.mejtacore.ranks.Ranks;

/**
 * Resolves {@link MejtaPermission}s against Minecraft's operator levels, {@code mejtacore.rankperms.json}, and
 * configurable rank permission lists in {@code mejtacore.json}.
 *
 * <p>Core's administrative nodes ({@code mejtacore.admin}, {@code mejtacore.config.*}, {@code mejtacore.ranks.manage})
 * are NEVER granted by rank.
 */
public final class PermissionRegistry {
	public static final String CONFIG_ID = "mejtacore.permissions";
	public static final String RANK_CONFIG_ID = "mejtacore.rankperms";

	/** Core's administrative nodes (never grantable by rank). */
	public static final MejtaPermission ADMIN = MejtaPermission.of("mejtacore.admin", PermissionLevel.GAMEMASTERS)
			.describedAs("Use /mejtaadmin addons and /mejtaadmin config reload");
	public static final MejtaPermission CONFIG_EDIT = MejtaPermission.of("mejtacore.config.edit", PermissionLevel.ADMINS)
			.describedAs("View and change the server's settings from the MejtaCore menu or /mejtaadmin config");
	public static final MejtaPermission CONFIG_PERMISSIONS = MejtaPermission.of("mejtacore.config.permissions", PermissionLevel.OWNERS)
			.describedAs("Also change these permission levels remotely (needs mejtacore.config.edit too)");
	public static final MejtaPermission CONFIG_SECRETS = MejtaPermission.of("mejtacore.config.secrets", PermissionLevel.OWNERS)
			.describedAs("Change secret settings (tokens, webhook URLs) with /mejtaadmin config set (needs mejtacore.config.edit too)");
	public static final MejtaPermission RANKS_MANAGE = MejtaPermission.of("mejtacore.ranks.manage", PermissionLevel.ADMINS)
			.describedAs("See and set players' ranks with /mejtaadmin rank");

	/** Core's supporter/perk nodes (grantable by rank in mejtacore.json or mejtacore.rankperms.json). */
	public static final MejtaPermission CHAT_COLOR = MejtaPermission.of("mejtacore.chat.color", PermissionLevel.MODERATORS)
			.describedAs("Use legacy & color/formatting codes in chat");
	public static final MejtaPermission CHAT_HEX = MejtaPermission.of("mejtacore.chat.hex", PermissionLevel.MODERATORS)
			.describedAs("Use hex colors (&#RRGGBB / <#RRGGBB>) in chat");
	public static final MejtaPermission CHAT_GRADIENT = MejtaPermission.of("mejtacore.chat.gradient", PermissionLevel.MODERATORS)
			.describedAs("Use <gradient:#RRGGBB:#RRGGBB>text</gradient> in chat");
	public static final MejtaPermission JOIN_MSG = MejtaPermission.of("mejtacore.joinmsg", PermissionLevel.MODERATORS)
			.describedAs("Set custom join and leave messages with /joinmsg");
	public static final MejtaPermission QUEUE_PRIORITY = MejtaPermission.of("mejtacore.queue.priority", PermissionLevel.MODERATORS)
			.describedAs("Join using reserved priority queue slots above max-players");

	private static final Set<String> NON_RANKABLE_NODES = Set.of(
			ADMIN.node(), CONFIG_EDIT.node(), CONFIG_PERMISSIONS.node(), CONFIG_SECRETS.node(), RANKS_MANAGE.node());

	private static final Map<String, MejtaPermission> REGISTERED = new LinkedHashMap<>();
	private static final Map<String, Setting<PermissionLevel>> SETTINGS = new LinkedHashMap<>();
	private static final Map<String, Setting<String>> RANK_SETTINGS = new LinkedHashMap<>();
	private static volatile ConfigHandle config;
	private static volatile ConfigHandle rankConfig;

	private PermissionRegistry() {
	}

	/** Builds the permissions config from core's nodes plus every addon's declared nodes. */
	public static synchronized void initialize(ConfigManager configs, Collection<AddonInfo> addons) {
		if (config != null) {
			return;
		}
		add(ADMIN, false);
		add(CONFIG_EDIT, false);
		add(CONFIG_PERMISSIONS, false);
		add(CONFIG_SECRETS, false);
		add(RANKS_MANAGE, false);

		add(CHAT_COLOR, true);
		add(CHAT_HEX, true);
		add(CHAT_GRADIENT, true);
		add(JOIN_MSG, true);
		add(QUEUE_PRIORITY, true);

		for (AddonInfo addon : addons) {
			for (MejtaPermission permission : addon.definition().permissions()) {
				add(permission, true);
			}
		}
		ConfigSpec.Builder spec = ConfigSpec.builder(1);
		SETTINGS.values().forEach(spec::add);
		config = configs.open(CONFIG_ID, spec.build());

		ConfigSpec.Builder rankSpec = ConfigSpec.builder(2)
				.migration(1, data -> {
					// Migrate legacy enum names (OFF, BRONZE, SILVER, GOLD) to lowercase rank IDs
					for (String key : List.copyOf(RANK_SETTINGS.keySet())) {
						data.get(key).ifPresent(raw -> {
							String val = String.valueOf(raw);
							String mapped = switch (val.trim().toUpperCase(Locale.ROOT)) {
								case "BRONZE" -> "basic";
								case "SILVER" -> "plus";
								case "GOLD" -> "nitro";
								case "OFF", "" -> "off";
								default -> val.trim().toLowerCase(Locale.ROOT);
							};
							data.set(key, mapped);
						});
					}
				});
		RANK_SETTINGS.values().forEach(rankSpec::add);
		rankConfig = configs.open(RANK_CONFIG_ID, rankSpec.build());
		syncFromRanksConfig();
		ConfigHandle core = com.mejta.mejtacore.core.MejtaCore.coreConfig();
		if (core != null) {
			core.addChangeListener(PermissionRegistry::syncFromRanksConfig);
		}
		MejtaLog.debug("Registered {} permission node(s)", SETTINGS.size());
	}

	/**
	 * Synchronizes {@code mejtacore.rankperms.json} from {@code ranks[].permissions} in {@code mejtacore.json} so
	 * admins only have to edit {@code mejtacore.json} as a single source of truth.
	 */
	public static void syncFromRanksConfig() {
		ConfigHandle core = com.mejta.mejtacore.core.MejtaCore.coreConfig();
		ConfigHandle handle = rankConfig;
		if (handle == null || (core != null && !core.get(com.mejta.mejtacore.core.CoreSettings.RANKS_SYNC_RANKPERMS))) {
			return;
		}
		List<com.mejta.mejtacore.api.rank.Rank> allRanks = Ranks.get().ranks();
		if (allRanks.isEmpty()) {
			return;
		}
		synchronized (PermissionRegistry.class) {
			for (Map.Entry<String, Setting<String>> entry : RANK_SETTINGS.entrySet()) {
				String node = entry.getKey();
				String lowestRankId = null;
				// allRanks is ordered by weight ascending: the first rank whose effective perms grant node is lowest
				for (com.mejta.mejtacore.api.rank.Rank rank : allRanks) {
					Boolean match = Permissions.matchRankNode(Ranks.get().inheritanceChain(rank), node);
					if (Boolean.TRUE.equals(match)) {
						lowestRankId = rank.id();
						break;
					}
				}
				if (lowestRankId != null) {
					handle.trySet(entry.getValue(), lowestRankId);
				}
			}
		}
		if (handle.isDirty()) {
			handle.save();
		}
	}

	/** Whether the config may only be edited remotely with {@link #CONFIG_PERMISSIONS}. */
	public static boolean isPermissionsConfig(String configId) {
		return CONFIG_ID.equals(configId) || RANK_CONFIG_ID.equals(configId);
	}

	/** Whether {@code node} is a core admin node that ranks may never grant. */
	public static boolean isProtectedCoreNode(String node) {
		return node != null && NON_RANKABLE_NODES.contains(node.toLowerCase(Locale.ROOT));
	}

	private static void add(MejtaPermission permission, boolean rankable) {
		if (SETTINGS.containsKey(permission.node())) {
			return;
		}
		REGISTERED.put(permission.node(), permission);
		String description = permission.description().isEmpty()
				? "Required operator level"
				: permission.description() + " (required operator level)";
		SETTINGS.put(permission.node(), Setting.enumeration(permission.node(), permission.defaultLevel())
				.describedAs(description)
				.named(permission.node()));
		if (rankable && !isProtectedCoreNode(permission.node())) {
			String defRank = permission.defaultRankId() == null ? "off" : permission.defaultRankId();
			String rankDesc = permission.description().isEmpty()
					? "Lowest rank ID that has this permission (off = no minimum rank grant)"
					: permission.description() + " (lowest rank ID; off = none)";
			RANK_SETTINGS.put(permission.node(), Setting.string(permission.node(), defRank)
					.validatedBy(s -> {
						String clean = s.trim().toLowerCase(Locale.ROOT);
						return clean.equals("off") || com.mejta.mejtacore.api.rank.Rank.ID_PATTERN.matcher(clean).matches();
					})
					.describedAs(rankDesc)
					.named(permission.node()));
		}
	}

	/** Finds a registered {@link MejtaPermission} by node name, if any. */
	public static Optional<MejtaPermission> find(String node) {
		if (node == null) {
			return Optional.empty();
		}
		synchronized (PermissionRegistry.class) {
			return Optional.ofNullable(REGISTERED.get(node.toLowerCase(Locale.ROOT)));
		}
	}

	/** The level currently required for {@code permission}: the configured override, else its default. */
	public static PermissionLevel requiredLevel(MejtaPermission permission) {
		ConfigHandle handle = config;
		Setting<PermissionLevel> setting;
		synchronized (PermissionRegistry.class) {
			setting = SETTINGS.get(permission.node());
		}
		if (handle == null || setting == null) {
			return permission.defaultLevel();
		}
		return handle.get(setting);
	}

	/**
	 * The lowest rank ID that grants {@code permission} via {@code mejtacore.rankperms.json}, or {@code null} if off.
	 */
	public static String requiredRankId(String node) {
		if (node == null || isProtectedCoreNode(node)) {
			return null;
		}
		String key = node.toLowerCase(Locale.ROOT);
		ConfigHandle handle = rankConfig;
		Setting<String> setting;
		MejtaPermission perm;
		synchronized (PermissionRegistry.class) {
			setting = RANK_SETTINGS.get(key);
			perm = REGISTERED.get(key);
		}
		String val;
		if (handle == null || setting == null) {
			val = perm == null ? null : perm.defaultRankId();
		} else {
			val = handle.get(setting);
		}
		if (val == null) {
			return null;
		}
		String clean = val.trim().toLowerCase(Locale.ROOT);
		return clean.isEmpty() || clean.equals("off") ? null : clean;
	}

	/** By operator level only. */
	public static boolean check(PermissionSet permissions, MejtaPermission permission) {
		PermissionLevel level = requiredLevel(permission);
		return level == PermissionLevel.ALL || permissions.hasPermission(new Permission.HasCommandLevel(level));
	}

	/** By operator level, or by the rank/permissions of {@code player} ({@code null}: console, command block). */
	public static boolean check(PermissionSet permissions, UUID player, MejtaPermission permission) {
		return check(permissions, permission) || byRank(player, permission);
	}

	/** Whether the rank of {@code player} grants {@code permission} (via rankperms or rank permissions list). */
	public static boolean byRank(UUID player, MejtaPermission permission) {
		if (player == null || isProtectedCoreNode(permission.node())) {
			return false;
		}
		return byRankNode(player, permission.node());
	}

	/** Whether the rank of {@code player} grants string {@code node} (via rankperms or rank permissions list). */
	public static boolean byRankNode(UUID player, String node) {
		if (player == null || node == null || isProtectedCoreNode(node)) {
			return false;
		}
		String clean = node.toLowerCase(Locale.ROOT);
		// 1. Direct or inherited rank permissions list in mejtacore.json (respecting -node negation)
		Boolean explicit = Permissions.matchRankNode(Ranks.get().inheritanceChain(Ranks.get().rank(player)), clean);
		if (explicit != null) {
			return explicit;
		}
		// 2. Minimum rank grant in mejtacore.rankperms.json
		String required = requiredRankId(clean);
		return required != null && Ranks.get().atLeast(player, required);
	}

	/** Compares a bare operator level (e.g. of an offline player) with the level {@code permission} requires. */
	public static boolean checkLevel(PermissionLevel actual, MejtaPermission permission) {
		PermissionLevel required = requiredLevel(permission);
		return required == PermissionLevel.ALL || actual.ordinal() >= required.ordinal();
	}

	public static synchronized List<String> nodes() {
		return List.copyOf(SETTINGS.keySet());
	}
}
