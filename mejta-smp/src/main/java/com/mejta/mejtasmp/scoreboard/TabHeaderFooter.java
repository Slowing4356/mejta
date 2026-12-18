package com.mejta.mejtasmp.scoreboard;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundTabListPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import com.mejta.mejtacore.api.MejtaCoreAPI;
import com.mejta.mejtacore.api.chat.TextFormatter;
import com.mejta.mejtacore.api.config.ConfigHandle;
import com.mejta.mejtacore.api.rank.Rank;
import com.mejta.mejtasmp.SmpSettings;

/**
 * Optional player list (Tab) header and footer rendered with MejtaCore's {@link TextFormatter}
 * and per-player placeholders ({@code {online}}, {@code {max}}, {@code {tps}}, {@code {ping}},
 * {@code {rank}}, {@code {player}}, {@code {balance}}, {@code {tip}}).
 */
public final class TabHeaderFooter {
	private static volatile boolean lastEnabled = false;
	private static volatile int lastTipIndex = -1;

	private TabHeaderFooter() {
	}

	/** Records the initial {@code scoreboard.tab_header_footer.enabled} state at startup. */
	public static void init(ConfigHandle config) {
		lastEnabled = config != null && config.get(SmpSettings.TAB_HEADER_FOOTER_ENABLED);
		lastTipIndex = -1;
	}

	/** Advances rotating {@code {tip}} entries when {@code scoreboard.tab_tip_interval_seconds} elapses. */
	public static void tick(MinecraftServer server, ConfigHandle config) {
		if (server == null || config == null || !config.get(SmpSettings.TAB_HEADER_FOOTER_ENABLED)) {
			return;
		}
		if (server.getTickCount() % 20 != 0) {
			return;
		}
		int tipIndex = tipIndexForTick(server.getTickCount(), config.get(SmpSettings.TAB_TIP_INTERVAL_SECONDS));
		if (tipIndex != lastTipIndex) {
			updateAll(server, config);
		}
	}

	/**
	 * Updates the tab header and footer for all online players. When toggled from enabled to
	 * disabled, sends an empty header and footer once so clients clear the old text.
	 */
	public static void updateAll(MinecraftServer server, ConfigHandle config) {
		if (server == null || config == null) {
			return;
		}
		boolean enabled = config.get(SmpSettings.TAB_HEADER_FOOTER_ENABLED);
		boolean wasEnabled = lastEnabled;
		lastEnabled = enabled;
		if (enabled) {
			int online = countVisibleOnline(server);
			int max = server.getMaxPlayers();
			String tps = formatTps(server.getAverageTickTimeNanos());
			String headerTemplate = config.get(SmpSettings.TAB_HEADER);
			String footerTemplate = config.get(SmpSettings.TAB_FOOTER);
			int tipIndex = tipIndexForTick(server.getTickCount(), config.get(SmpSettings.TAB_TIP_INTERVAL_SECONDS));
			lastTipIndex = tipIndex;
			String tip = selectTip(config.get(SmpSettings.TAB_FOOTER_TIPS), tipIndex);
			for (ServerPlayer player : server.getPlayerList().getPlayers()) {
				sendToPlayer(player, headerTemplate, footerTemplate, online, max, tps, tip);
			}
		} else if (wasEnabled) {
			lastTipIndex = -1;
			ClientboundTabListPacket clear = new ClientboundTabListPacket(Component.empty(), Component.empty());
			for (ServerPlayer player : server.getPlayerList().getPlayers()) {
				if (player.connection != null && !player.hasDisconnected()) {
					player.connection.send(clear);
				}
			}
		}
	}

	/** Updates the tab header and footer for a single online player if enabled. */
	public static void updatePlayer(ServerPlayer player, MinecraftServer server, ConfigHandle config) {
		if (player == null || player.hasDisconnected() || player.connection == null
				|| server == null || config == null || !config.get(SmpSettings.TAB_HEADER_FOOTER_ENABLED)) {
			return;
		}
		int online = countVisibleOnline(server);
		int max = server.getMaxPlayers();
		String tps = formatTps(server.getAverageTickTimeNanos());
		String tip = currentTip(server, config);
		sendToPlayer(player, config.get(SmpSettings.TAB_HEADER), config.get(SmpSettings.TAB_FOOTER), online, max, tps, tip);
	}

	private static void sendToPlayer(ServerPlayer player, String headerTemplate, String footerTemplate,
			int online, int max, String tps, String tip) {
		if (player == null || player.hasDisconnected() || player.connection == null) {
			return;
		}
		int ping = Math.max(0, player.connection.latency());
		String rank = rankText(MejtaCoreAPI.ranks().rank(player.getUUID()));
		String name = player.getGameProfile().name();
		String rawBalance = MejtaCoreAPI.playerBalance(player);
		String balance = rawBalance != null && !rawBalance.isEmpty() ? rawBalance : "0";
		Component header = render(headerTemplate, online, max, tps, ping, rank, name, tip, balance);
		Component footer = render(footerTemplate, online, max, tps, ping, rank, name, tip, balance);
		player.connection.send(new ClientboundTabListPacket(header, footer));
	}

	private static int countVisibleOnline(MinecraftServer server) {
		var presence = MejtaCoreAPI.presence();
		int visible = 0;
		for (ServerPlayer p : server.getPlayerList().getPlayers()) {
			if (!presence.isHidden(p.getUUID())) {
				visible++;
			}
		}
		return visible;
	}

	/** Formats the rank for {@code {rank}}: styled prefix if configured, else colored display name. */
	public static String rankText(Rank rank) {
		if (rank == null) {
			return "";
		}
		if (!rank.prefix().isBlank()) {
			return rank.prefix().trim();
		}
		if (rank.hasColor()) {
			String color = rank.color();
			return (color.startsWith("#") ? "&" + color : "&#" + color) + rank.displayName();
		}
		return rank.displayName();
	}

	/** Formats server average tick time (nanoseconds) into a TPS string clamped to {@code 20.0}. */
	public static String formatTps(long averageTickTimeNanos) {
		if (averageTickTimeNanos <= 0L) {
			return "20.0";
		}
		double mspt = averageTickTimeNanos / 1_000_000.0;
		double tps = Math.min(20.0, 1000.0 / mspt);
		return String.format(Locale.ROOT, "%.1f", tps);
	}

	/** Splits pipe-separated tips, trimming whitespace and dropping blank entries. */
	public static List<String> parseTips(String raw) {
		if (raw == null || raw.isBlank()) {
			return List.of();
		}
		List<String> tips = new ArrayList<>();
		for (String part : raw.split("\\|", -1)) {
			String trimmed = part.trim();
			if (!trimmed.isEmpty()) {
				tips.add(trimmed);
			}
		}
		return List.copyOf(tips);
	}

	/** Computes the tip index for a given server tick and interval in seconds. */
	public static int tipIndexForTick(long tickCount, int intervalSeconds) {
		long intervalTicks = Math.max(1L, intervalSeconds) * 20L;
		return (int) (Math.max(0L, tickCount) / intervalTicks);
	}

	/** Selects the tip at {@code index} (wrapping around), or {@code ""} if none are configured. */
	public static String selectTip(String tipsRaw, int index) {
		List<String> tips = parseTips(tipsRaw);
		if (tips.isEmpty()) {
			return "";
		}
		return tips.get(Math.floorMod(index, tips.size()));
	}

	/** Returns the currently active tip for {@code server}. */
	public static String currentTip(MinecraftServer server, ConfigHandle config) {
		if (server == null || config == null) {
			return "";
		}
		int index = tipIndexForTick(server.getTickCount(), config.get(SmpSettings.TAB_TIP_INTERVAL_SECONDS));
		return selectTip(config.get(SmpSettings.TAB_FOOTER_TIPS), index);
	}

	/**
	 * Expands literal {@code \n} line breaks and placeholders, then formats with
	 * {@link TextFormatter#format(String)}.
	 */
	public static Component render(String template, int online, int max, String tps, int ping,
			String rank, String playerName) {
		return render(template, online, max, tps, ping, rank, playerName, "");
	}

	/**
	 * Expands literal {@code \n} line breaks and placeholders including {@code {tip}}, then formats with
	 * {@link TextFormatter#format(String)}.
	 */
	public static Component render(String template, int online, int max, String tps, int ping,
			String rank, String playerName, String tip) {
		return render(template, online, max, tps, ping, rank, playerName, tip, "");
	}

	/**
	 * Expands literal {@code \n} line breaks and placeholders including {@code {tip}} and {@code {balance}},
	 * then formats with {@link TextFormatter#format(String)}.
	 */
	public static Component render(String template, int online, int max, String tps, int ping,
			String rank, String playerName, String tip, String balance) {
		if (template == null || template.isEmpty()) {
			return Component.empty();
		}
		String resolvedBalance = balance == null || balance.isEmpty() ? "0" : balance;
		String expanded = template
				.replace("\\n", "\n")
				.replace("{online}", Integer.toString(Math.max(0, online)))
				.replace("{max}", Integer.toString(Math.max(0, max)))
				.replace("{tps}", tps == null ? "20.0" : tps)
				.replace("{ping}", Integer.toString(Math.max(0, ping)))
				.replace("{rank}", rank == null ? "" : rank)
				.replace("{player}", playerName == null ? "" : playerName)
				.replace("{balance}", resolvedBalance)
				.replace("{tip}", tip == null ? "" : tip);
		return TextFormatter.format(expanded);
	}
}
