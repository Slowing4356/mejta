package com.mejta.mejtasmp.world;

import java.util.Locale;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.BossEvent;

import com.mejta.mejtacore.api.MejtaCoreAPI;
import com.mejta.mejtacore.api.notify.Notification;
import com.mejta.mejtacore.api.notify.Severity;
import com.mejta.mejtacore.api.server.Scheduler;
import com.mejta.mejtasmp.MejtaSMP;
import com.mejta.mejtasmp.SmpPermissions;

/**
 * Server restart countdown displayed via MejtaCore's shared boss-bar service ({@code "mejtasmp:restart"})
 * and published to {@code "mejtasmp.restart"} notifications. Invokes {@code server.halt(false)} at zero.
 */
public final class RestartCountdown {
	public static final String BOSS_BAR_ID = "mejtasmp:restart";
	public static final String NOTIFICATION_CHANNEL = "mejtasmp.restart";

	private static Scheduler.Task task;
	private static int totalSeconds;
	private static int remainingSeconds;
	private static String activeReason = "";

	private RestartCountdown() {
	}

	/** Starts (or replaces) a server restart countdown for {@code seconds} with an optional {@code reason}. */
	public static void start(MinecraftServer server, int seconds, String reason, String actorName) {
		if (server == null || seconds <= 0) {
			return;
		}
		cancelTaskOnly();
		String normalizedReason = normalizeReason(reason);
		totalSeconds = seconds;
		remainingSeconds = seconds;
		activeReason = normalizedReason;

		showBar(server);

		Notification.Builder nb = Notification.builder(MejtaSMP.ID, NOTIFICATION_CHANNEL)
				.severity(Severity.WARNING)
				.title("Server restart scheduled")
				.message(formatTitle(seconds, normalizedReason))
				.field("seconds", seconds)
				.field("actor", actorName == null ? "console" : actorName)
				.inGameAudience(SmpPermissions.ADMIN);
		if (!normalizedReason.isEmpty()) {
			nb.field("reason", normalizedReason);
		}
		MejtaCoreAPI.notifications().publish(nb.build());

		task = MejtaCoreAPI.scheduler().runEvery(20, () -> tick(server));
	}

	/** Cancels an active restart countdown. Returns {@code true} if a countdown was active. */
	public static boolean cancel(MinecraftServer server, String actorName) {
		if (!isActive()) {
			return false;
		}
		String previousReason = activeReason;
		reset();
		Notification.Builder nb = Notification.builder(MejtaSMP.ID, NOTIFICATION_CHANNEL)
				.severity(Severity.INFO)
				.title("Server restart cancelled")
				.message("Server restart countdown cancelled by " + (actorName == null ? "console" : actorName) + ".")
				.field("actor", actorName == null ? "console" : actorName)
				.inGameAudience(SmpPermissions.ADMIN);
		if (!previousReason.isEmpty()) {
			nb.field("reason", previousReason);
		}
		MejtaCoreAPI.notifications().publish(nb.build());
		return true;
	}

	public static boolean isActive() {
		return task != null && !task.isCancelled();
	}

	/** Clears any active countdown and removes its boss bar (e.g. on server stop). */
	public static void reset() {
		cancelTaskOnly();
		totalSeconds = 0;
		remainingSeconds = 0;
		activeReason = "";
		MejtaCoreAPI.bossBars().remove(BOSS_BAR_ID);
	}

	private static void cancelTaskOnly() {
		if (task != null) {
			task.cancel();
			task = null;
		}
	}

	private static void tick(MinecraftServer server) {
		remainingSeconds--;
		if (remainingSeconds <= 0) {
			reset();
			server.halt(false);
			return;
		}
		showBar(server);
	}

	private static void showBar(MinecraftServer server) {
		BossEvent.BossBarColor color = remainingSeconds <= 10
				? BossEvent.BossBarColor.RED
				: BossEvent.BossBarColor.YELLOW;
		ChatFormatting textColor = remainingSeconds <= 10 ? ChatFormatting.RED : ChatFormatting.GOLD;
		Component title = Component.literal(formatTitle(remainingSeconds, activeReason)).withStyle(textColor);
		MejtaCoreAPI.bossBars().show(server, BOSS_BAR_ID, title, progress(remainingSeconds, totalSeconds), color);
	}

	/** Formats seconds as {@code MM:SS} (or {@code HH:MM:SS} for 1 hour or longer). */
	public static String formatDuration(int seconds) {
		int clamped = Math.max(0, seconds);
		int hours = clamped / 3600;
		int minutes = (clamped % 3600) / 60;
		int secs = clamped % 60;
		if (hours > 0) {
			return String.format(Locale.ROOT, "%02d:%02d:%02d", hours, minutes, secs);
		}
		return String.format(Locale.ROOT, "%02d:%02d", minutes, secs);
	}

	/** Builds the boss-bar title, e.g. {@code "Server restarting in 01:30 — Applying updates"}. */
	public static String formatTitle(int remainingSeconds, String reason) {
		String base = "Server restarting in " + formatDuration(remainingSeconds);
		String normalized = normalizeReason(reason);
		return normalized.isEmpty() ? base : base + " \u2014 " + normalized;
	}

	/** Computes clamped boss-bar progress in {@code [0.0f, 1.0f]}. */
	public static float progress(int remainingSeconds, int totalSeconds) {
		if (totalSeconds <= 0) {
			return 0.0f;
		}
		return Math.clamp((float) remainingSeconds / (float) totalSeconds, 0.0f, 1.0f);
	}

	private static String normalizeReason(String reason) {
		return reason == null ? "" : reason.trim();
	}
}
