package com.mejta.mejtacore.viewdistance;

import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import com.mejta.mejtacore.api.MejtaCoreAPI;
import com.mejta.mejtacore.api.config.ConfigHandle;
import com.mejta.mejtacore.core.CoreSettings;
import com.mejta.mejtacore.core.ServerHolder;
import com.mejta.mejtacore.mixin.ChunkMapAccessor;
import com.mejta.mejtacore.ranks.Ranks;

/**
 * Per-Rank View Distance Controller ({@code mejtacore.viewdistance.<n>}).
 *
 * <p>Caps each player's chunk view distance cleanly inside {@code ChunkMap#getPlayerViewDistance}, which already clamps
 * to {@code [2, serverViewDistance]}. Because ServerCore dynamically adjusts {@code serverViewDistance}, a player's
 * effective view distance NEVER exceeds ServerCore's current dynamic maximum and scales smoothly per player when
 * ServerCore or the player's rank changes.
 */
public final class ViewDistanceController {
	public static final String PERMISSION_PREFIX = "mejtacore.viewdistance";
	public static final int MIN_VIEW_DISTANCE = 2;

	private static volatile ConfigHandle config;

	private ViewDistanceController() {
	}

	public static void register(ConfigHandle coreConfig) {
		config = coreConfig;
		coreConfig.addChangeListener(() -> ServerHolder.current().ifPresent(server -> server.execute(() -> refreshAll(server))));
		Ranks.get().addRankListener((player, before, after) -> ServerHolder.current().ifPresent(server -> {
			ServerPlayer online = server.getPlayerList().getPlayer(player);
			if (online != null) {
				refreshPlayer(online);
			}
		}));
		ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> refreshPlayer(handler.player));
	}

	/**
	 * Computes the effective per-player view distance, never exceeding {@code vanillaClamped} (which is already
	 * clamped to {@code [2, serverViewDistance]} — i.e., ServerCore's current dynamic max and client's requested
	 * render distance).
	 */
	public static int clampForPlayer(ServerPlayer player, int vanillaClamped) {
		ConfigHandle c = config;
		if (c == null || !c.get(CoreSettings.VIEW_DISTANCE_ENABLED) || player == null) {
			return vanillaClamped;
		}
		int rankMax = MejtaCoreAPI.permissions().getInt(player, PERMISSION_PREFIX, -1);
		return clamp(vanillaClamped, rankMax);
	}

	/** Pure clamping helper for unit tests: never exceeds {@code serverDynamicClamped}, never below 2. */
	public static int clamp(int serverDynamicClamped, int rankMax) {
		int base = Math.max(MIN_VIEW_DISTANCE, serverDynamicClamped);
		if (rankMax <= 0) {
			return base;
		}
		return Math.max(MIN_VIEW_DISTANCE, Math.min(base, rankMax));
	}

	/** Recalculates chunk tracking for every online player. */
	public static void refreshAll(MinecraftServer server) {
		if (server == null) {
			return;
		}
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			refreshPlayer(player);
		}
	}

	/** Smoothly updates chunk tracking for one player without disconnecting them. */
	public static void refreshPlayer(ServerPlayer player) {
		if (player == null || player.hasDisconnected()) {
			return;
		}
		ServerLevel level = player.level();
		if (level != null) {
			((ChunkMapAccessor) level.getChunkSource().chunkMap).mejtacore$updateChunkTracking(player);
		}
	}
}
