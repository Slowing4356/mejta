package com.mejta.mejtacore.ranks;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.ServerScoreboard;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.scores.PlayerTeam;

import com.mejta.mejtacore.api.chat.TextFormatter;
import com.mejta.mejtacore.api.config.ConfigHandle;
import com.mejta.mejtacore.api.rank.Rank;
import com.mejta.mejtacore.core.CoreSettings;
import com.mejta.mejtacore.core.ServerHolder;

/**
 * Shows rank prefixes before names in the tab list and above heads, sorting the tab list by each rank's configured
 * {@link Rank#weight()} descending (higher weight sorts first). Players already in a non-MejtaCore scoreboard team
 * keep their team.
 */
public final class RankTeams {
	private static final String PREFIX = "mejta_rank_";

	private RankTeams() {
	}

	public static void register(ConfigHandle coreConfig) {
		ServerLifecycleEvents.SERVER_STARTED.register(server -> refreshAll(server, coreConfig));
		ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> apply(server, coreConfig, handler.player));
		coreConfig.addChangeListener(() -> ServerHolder.current().ifPresent(server -> server.execute(() -> refreshAll(server, coreConfig))));
		Ranks.get().addRankListener((player, before, after) -> ServerHolder.current().ifPresent(server -> {
			ServerPlayer online = server.getPlayerList().getPlayer(player);
			if (online != null) {
				apply(server, coreConfig, online);
			}
		}));
	}

	/**
	 * Tablist-sortable scoreboard team name: higher {@link Rank#weight()} gets a smaller inverted 5-digit prefix
	 * so it sorts earlier alphabetically in Minecraft's tab list.
	 */
	public static String teamName(Rank rank) {
		int clamped = Math.max(-50_000, Math.min(99_999, rank.weight()));
		int sortKey = Math.max(0, 99_999 - clamped);
		return String.format(Locale.ROOT, "%s%05d_%s", PREFIX, sortKey, rank.id());
	}

	private static void refreshAll(MinecraftServer server, ConfigHandle config) {
		ServerScoreboard scoreboard = server.getScoreboard();
		boolean show = config.get(CoreSettings.RANKS_SHOW_PREFIX);
		Set<String> validTeams = new HashSet<>();
		if (show) {
			for (Rank rank : Ranks.get().ranks()) {
				String name = teamName(rank);
				validTeams.add(name);
				PlayerTeam team = scoreboard.getPlayerTeam(name);
				if (team == null) {
					team = scoreboard.addPlayerTeam(name);
				}
				configureTeam(team, rank);
			}
		}
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			apply(server, config, player);
		}
		// Remove stale rank teams left over after weight or rank-list changes
		for (PlayerTeam team : java.util.List.copyOf(scoreboard.getPlayerTeams())) {
			if (team.getName().startsWith(PREFIX) && !validTeams.contains(team.getName())) {
				scoreboard.removePlayerTeam(team);
			}
		}
	}

	private static void configureTeam(PlayerTeam team, Rank rank) {
		Component prefixComp = Ranks.get().prefix(rank);
		team.setPlayerPrefix(prefixComp.getString().isEmpty()
				? Component.empty()
				: prefixComp.copy().append(Component.literal(" ")));
		if (rank.hasColor()) {
			team.setColor(TextFormatter.nearestChatColor(rank.colorRgb()));
		}
		team.setSeeFriendlyInvisibles(false);
	}

	static void apply(MinecraftServer server, ConfigHandle config, ServerPlayer player) {
		ServerScoreboard scoreboard = server.getScoreboard();
		String name = player.getScoreboardName();
		PlayerTeam current = scoreboard.getPlayersTeam(name);
		if (current != null && !current.getName().startsWith(PREFIX)) {
			return;
		}
		Rank rank = Ranks.get().rank(player.getUUID());
		PlayerTeam target = null;
		if (config.get(CoreSettings.RANKS_SHOW_PREFIX)) {
			String tName = teamName(rank);
			target = scoreboard.getPlayerTeam(tName);
			if (target == null) {
				target = scoreboard.addPlayerTeam(tName);
				configureTeam(target, rank);
			}
		}
		if (current == target) {
			return;
		}
		if (current != null) {
			scoreboard.removePlayerFromTeam(name, current);
		}
		if (target != null) {
			scoreboard.addPlayerToTeam(name, target);
		}
	}
}
