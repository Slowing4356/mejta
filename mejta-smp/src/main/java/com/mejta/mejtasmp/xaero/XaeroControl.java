package com.mejta.mejtasmp.xaero;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import com.mejta.mejtacore.api.MejtaCoreAPI;
import com.mejta.mejtacore.api.config.ConfigHandle;
import com.mejta.mejtacore.api.permission.PermissionService;
import com.mejta.mejtasmp.SmpPermissions;
import com.mejta.mejtasmp.SmpSettings;

/**
 * Per-player Xaero's Minimap and Xaero's World Map server control via Xaero's silent system-message
 * control codes. Server-side only; clients without Xaero's mods simply ignore the formatting-only lines,
 * while Xaero's clients intercept and hide them.
 */
public final class XaeroControl {
	/** Resets all previously sent Xaero's Minimap and World Map server rules. */
	public static final String RESET = "\u00a7r\u00a7e\u00a7s\u00a7e\u00a7t\u00a7x\u00a7a\u00a7e\u00a7r\u00a7o";
	/** Xaero's Fair-Play mode: locks entity radar and cave mode while keeping surface maps usable. */
	public static final String FAIRPLAY = "\u00a7f\u00a7a\u00a7i\u00a7r\u00a7x\u00a7a\u00a7e\u00a7r\u00a7o";
	/** Completely disables Xaero's Minimap. */
	public static final String NO_MINIMAP = "\u00a7n\u00a7o\u00a7m\u00a7i\u00a7n\u00a7i\u00a7m\u00a7a\u00a7p";
	/** Disables Xaero's World Map. */
	public static final String NO_WORLDMAP = "\u00a7n\u00a7o\u00a7w\u00a7o\u00a7r\u00a7l\u00a7d\u00a7m\u00a7a\u00a7p";
	/** Disables cave mode on Xaero's Minimap. */
	public static final String MINIMAP_NO_CAVE = "\u00a7n\u00a7o\u00a7m\u00a7i\u00a7n\u00a7i\u00a7m\u00a7a\u00a7p\u00a7c\u00a7a\u00a7v\u00a7e";
	/** Disables all entity radar on Xaero's Minimap. */
	public static final String MINIMAP_NO_RADAR = "\u00a7n\u00a7o\u00a7m\u00a7i\u00a7n\u00a7i\u00a7m\u00a7a\u00a7p\u00a7r\u00a7a\u00a7d\u00a7a\u00a7r";
	/** Disables player radar on Xaero's Minimap while leaving mob/entity radar enabled. */
	public static final String MINIMAP_NO_PLAYER_RADAR = "\u00a7n\u00a7o\u00a7m\u00a7i\u00a7n\u00a7i\u00a7m\u00a7a\u00a7p\u00a7p\u00a7l\u00a7a\u00a7y\u00a7e\u00a7r\u00a7r\u00a7a\u00a7d\u00a7a\u00a7r";
	/** Disables cave mode on Xaero's World Map. */
	public static final String WORLDMAP_NO_CAVE = "\u00a7x\u00a7a\u00a7e\u00a7r\u00a7o\u00a7w\u00a7m\u00a7n\u00a7o\u00a7c\u00a7a\u00a7v\u00a7e";

	/** Resolved Xaero permission flags for a player. */
	public record XaeroPerms(
			boolean fairplay,
			boolean minimap,
			boolean worldmap,
			boolean radarMobs,
			boolean radarAll,
			boolean caveMode) {
	}

	private static volatile boolean lastEnabled = true;

	private XaeroControl() {
	}

	/** Records the initial {@code xaero.enabled} state at startup. */
	public static void init(ConfigHandle config) {
		lastEnabled = config != null && config.get(SmpSettings.XAERO_ENABLED);
	}

	/**
	 * Pure computation of the Xaero control codes to send for the given permission flags and
	 * {@code xaero.default_fairplay} setting. Always begins with {@link #RESET}.
	 */
	public static List<String> computeCodes(XaeroPerms perms, boolean defaultFairplay) {
		Objects.requireNonNull(perms, "perms");
		List<String> codes = new ArrayList<>();
		codes.add(RESET);

		boolean fullAccess = perms.radarAll() && perms.caveMode();
		boolean hasMinimap = perms.minimap() || perms.fairplay() || perms.radarMobs() || perms.radarAll() || perms.caveMode();
		boolean hasWorldmap = perms.worldmap() || fullAccess;

		if (!hasMinimap && !hasWorldmap) {
			codes.add(NO_MINIMAP);
			codes.add(NO_WORLDMAP);
			if (defaultFairplay) {
				codes.add(FAIRPLAY);
				codes.add(WORLDMAP_NO_CAVE);
			}
			return List.copyOf(codes);
		}

		if (fullAccess) {
			return List.copyOf(codes);
		}

		if (!hasMinimap) {
			codes.add(NO_MINIMAP);
		}
		if (!hasWorldmap) {
			codes.add(NO_WORLDMAP);
		}

		if (defaultFairplay) {
			if (!perms.caveMode() && !perms.radarAll() && !perms.radarMobs()) {
				codes.add(FAIRPLAY);
				codes.add(WORLDMAP_NO_CAVE);
			} else if (!perms.caveMode()) {
				if (perms.radarMobs() && !perms.radarAll()) {
					codes.add(MINIMAP_NO_PLAYER_RADAR);
				}
				codes.add(MINIMAP_NO_CAVE);
				codes.add(WORLDMAP_NO_CAVE);
			} else {
				// caveMode is true; radarAll is false (fullAccess handled above)
				if (perms.radarMobs()) {
					codes.add(MINIMAP_NO_PLAYER_RADAR);
				} else {
					codes.add(MINIMAP_NO_RADAR);
				}
			}
		}

		return List.copyOf(codes);
	}

	/** Reads a player's resolved Xaero permissions from MejtaCore's PermissionService. */
	public static XaeroPerms readPerms(ServerPlayer player) {
		PermissionService perms = MejtaCoreAPI.permissions();
		return new XaeroPerms(
				perms.has(player, SmpPermissions.XAERO_FAIRPLAY),
				perms.has(player, SmpPermissions.XAERO_MINIMAP),
				perms.has(player, SmpPermissions.XAERO_WORLDMAP),
				perms.has(player, SmpPermissions.XAERO_RADAR_MOBS),
				perms.has(player, SmpPermissions.XAERO_RADAR_ALL),
				perms.has(player, SmpPermissions.XAERO_CAVEMODE)
		);
	}

	/** Sends the computed Xaero control codes to {@code player} if {@code xaero.enabled} is on. */
	public static void apply(ServerPlayer player, ConfigHandle config) {
		if (player == null || player.hasDisconnected() || config == null || !config.get(SmpSettings.XAERO_ENABLED)) {
			return;
		}
		List<String> codes = computeCodes(readPerms(player), config.get(SmpSettings.XAERO_DEFAULT_FAIRPLAY));
		sendCodes(player, codes);
	}

	/**
	 * Applies Xaero rules to all online players. When {@code xaero.enabled} transitions from on to off,
	 * sends a single {@link #RESET} so online clients are not left with stale restrictions.
	 */
	public static void applyAll(MinecraftServer server, ConfigHandle config) {
		if (server == null || config == null) {
			return;
		}
		boolean enabled = config.get(SmpSettings.XAERO_ENABLED);
		boolean wasEnabled = lastEnabled;
		lastEnabled = enabled;
		if (enabled) {
			for (ServerPlayer player : server.getPlayerList().getPlayers()) {
				apply(player, config);
			}
		} else if (wasEnabled) {
			for (ServerPlayer player : server.getPlayerList().getPlayers()) {
				if (!player.hasDisconnected()) {
					sendCodes(player, List.of(RESET));
				}
			}
		}
	}

	private static void sendCodes(ServerPlayer player, List<String> codes) {
		for (String code : codes) {
			player.sendSystemMessage(Component.literal(code), false);
		}
	}

	/** Human-readable summary of the effective rules for admin commands. */
	public static String describe(XaeroPerms perms, boolean defaultFairplay) {
		List<String> codes = computeCodes(perms, defaultFairplay);
		if (codes.size() == 1 && RESET.equals(codes.get(0))) {
			return "full access (minimap, world map, full radar, cave mode)";
		}
		List<String> restrictions = new ArrayList<>();
		if (codes.contains(NO_MINIMAP)) {
			restrictions.add("no minimap");
		}
		if (codes.contains(NO_WORLDMAP)) {
			restrictions.add("no world map");
		}
		if (codes.contains(FAIRPLAY)) {
			restrictions.add("fair-play (no radar, no cave mode)");
		} else {
			if (codes.contains(MINIMAP_NO_RADAR)) {
				restrictions.add("no radar");
			} else if (codes.contains(MINIMAP_NO_PLAYER_RADAR)) {
				restrictions.add("mob radar only (no player radar)");
			}
			if (codes.contains(MINIMAP_NO_CAVE) || codes.contains(WORLDMAP_NO_CAVE)) {
				restrictions.add("no cave mode");
			}
		}
		return restrictions.isEmpty() ? "full access" : String.join(", ", restrictions);
	}
}
