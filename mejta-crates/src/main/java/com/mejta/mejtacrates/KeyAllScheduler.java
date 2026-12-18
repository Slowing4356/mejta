package com.mejta.mejtacrates;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.TreeSet;
import java.util.function.LongSupplier;

import org.slf4j.Logger;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.BossEvent;

import com.mejta.mejtacore.api.MejtaCoreAPI;
import com.mejta.mejtacore.api.audit.AuditActor;
import com.mejta.mejtacore.api.audit.AuditEntry;
import com.mejta.mejtacore.api.audit.AuditOutcome;
import com.mejta.mejtacore.api.config.ConfigHandle;
import com.mejta.mejtacore.api.server.Scheduler;
import com.mejta.mejtacrates.data.ClaimRecord;
import com.mejta.mejtacrates.data.Crate;

/**
 * Runs scheduled and admin-triggered key-all events with countdown announcements using
 * {@link MejtaCoreAPI#scheduler()}.
 */
public final class KeyAllScheduler {
	public static final String BOSS_BAR_ID = "mejtacrates:keyall";
	private static final int[] FIXED_MILESTONES = {60, 30, 10, 5, 4, 3, 2, 1};

	private final CrateService crateService;
	private final ConfigHandle config;
	private final Logger log;
	private final LongSupplier clock;

	private MinecraftServer server;
	private Scheduler.Task task;
	private long nextKeyAllMillis;
	private int activeCountdownWindowSeconds;
	private boolean manual;
	private int lastAnnouncedMilestone = Integer.MAX_VALUE;
	private boolean lastEnabled;
	private int lastIntervalMinutes;

	public KeyAllScheduler(CrateService crateService, ConfigHandle config, Logger log) {
		this(crateService, config, log, System::currentTimeMillis);
	}

	public KeyAllScheduler(CrateService crateService, ConfigHandle config, Logger log, LongSupplier clock) {
		this.crateService = crateService;
		this.config = config;
		this.log = log;
		this.clock = clock;
	}

	public void start(MinecraftServer server) {
		this.server = server;
		syncAutomaticSchedule(clock.getAsLong());
		if (task != null) {
			task.cancel();
		}
		task = MejtaCoreAPI.scheduler().runEvery(20, this::tick);
	}

	public void stop() {
		if (task != null) {
			task.cancel();
			task = null;
		}
		removeBossBar();
		server = null;
		nextKeyAllMillis = 0L;
		manual = false;
		lastAnnouncedMilestone = Integer.MAX_VALUE;
	}

	/** Starts a manual countdown immediately (or triggers at once if {@code countdownSeconds == 0}). */
	public boolean startManual(int countdownSeconds) {
		if (server == null) {
			return false;
		}
		int clamped = Math.max(0, countdownSeconds);
		long now = clock.getAsLong();
		manual = true;
		activeCountdownWindowSeconds = clamped;
		lastAnnouncedMilestone = Integer.MAX_VALUE;
		if (clamped == 0) {
			nextKeyAllMillis = now;
			executeKeyAll(now);
			return true;
		}
		nextKeyAllMillis = now + clamped * 1000L;
		OptionalInt initial = nextMilestoneToAnnounce(clamped, activeCountdownWindowSeconds, lastAnnouncedMilestone);
		if (initial.isPresent()) {
			lastAnnouncedMilestone = initial.getAsInt();
			broadcastCountdown(initial.getAsInt());
		}
		updateBossBar(clamped, activeCountdownWindowSeconds);
		return true;
	}

	/**
	 * Cancels an active countdown. If a manual countdown is running, it is stopped (and automatic
	 * scheduling resumes if enabled). If an automatic key-all is inside its countdown window, its
	 * timer is reset to a fresh full interval.
	 *
	 * @return whether there was an active countdown to cancel
	 */
	public boolean cancelCountdown() {
		long now = clock.getAsLong();
		if (manual && nextKeyAllMillis > 0L) {
			manual = false;
			nextKeyAllMillis = 0L;
			lastAnnouncedMilestone = Integer.MAX_VALUE;
			if (config.get(CrateSettings.KEYALL_ENABLED)) {
				scheduleNextAutomatic(now);
			}
			removeBossBar();
			broadcastCancelled();
			return true;
		}
		if (nextKeyAllMillis > 0L) {
			int remaining = remainingSeconds(now);
			int window = config.get(CrateSettings.KEYALL_COUNTDOWN_MINUTES) * 60;
			if (isCountdownActive(remaining, window)) {
				scheduleNextAutomatic(now);
				removeBossBar();
				broadcastCancelled();
				return true;
			}
		}
		return false;
	}

	public boolean isManualActive() {
		return manual && nextKeyAllMillis > 0L;
	}

	public long remainingMillis() {
		return nextKeyAllMillis <= 0L ? 0L : Math.max(0L, nextKeyAllMillis - clock.getAsLong());
	}

	public int remainingSeconds() {
		return remainingSeconds(clock.getAsLong());
	}

	private int remainingSeconds(long now) {
		if (nextKeyAllMillis <= 0L) {
			return 0;
		}
		long diff = nextKeyAllMillis - now;
		return diff <= 0L ? 0 : (int) ((diff + 999L) / 1000L);
	}

	public boolean hasScheduledEvent() {
		return nextKeyAllMillis > 0L;
	}

	private void tick() {
		if (server == null) {
			return;
		}
		long now = clock.getAsLong();
		if (!manual) {
			syncAutomaticSchedule(now);
		}
		if (nextKeyAllMillis <= 0L) {
			removeBossBar();
			return;
		}
		int remaining = remainingSeconds(now);
		if (remaining <= 0) {
			executeKeyAll(now);
			return;
		}
		int window = manual ? activeCountdownWindowSeconds : config.get(CrateSettings.KEYALL_COUNTDOWN_MINUTES) * 60;
		OptionalInt milestone = nextMilestoneToAnnounce(remaining, window, lastAnnouncedMilestone);
		if (milestone.isPresent()) {
			lastAnnouncedMilestone = milestone.getAsInt();
			broadcastCountdown(milestone.getAsInt());
		}
		if (isCountdownActive(remaining, window)) {
			updateBossBar(remaining, window);
		} else {
			removeBossBar();
		}
	}

	private void syncAutomaticSchedule(long now) {
		boolean enabled = config.get(CrateSettings.KEYALL_ENABLED);
		int intervalMinutes = config.get(CrateSettings.KEYALL_INTERVAL_MINUTES);
		if (!enabled) {
			if (lastEnabled || nextKeyAllMillis > 0L) {
				nextKeyAllMillis = 0L;
				lastAnnouncedMilestone = Integer.MAX_VALUE;
				removeBossBar();
			}
			lastEnabled = false;
			lastIntervalMinutes = intervalMinutes;
			return;
		}
		if (!lastEnabled || lastIntervalMinutes != intervalMinutes || nextKeyAllMillis <= 0L) {
			scheduleNextAutomatic(now);
		}
		lastEnabled = true;
		lastIntervalMinutes = intervalMinutes;
	}

	private void scheduleNextAutomatic(long now) {
		int intervalMinutes = config.get(CrateSettings.KEYALL_INTERVAL_MINUTES);
		nextKeyAllMillis = now + intervalMinutes * 60_000L;
		activeCountdownWindowSeconds = config.get(CrateSettings.KEYALL_COUNTDOWN_MINUTES) * 60;
		lastAnnouncedMilestone = Integer.MAX_VALUE;
	}

	private void executeKeyAll(long now) {
		removeBossBar();
		MinecraftServer srv = this.server;
		boolean wasManual = this.manual;
		this.manual = false;
		if (config.get(CrateSettings.KEYALL_ENABLED)) {
			scheduleNextAutomatic(now);
		} else {
			nextKeyAllMillis = 0L;
			lastAnnouncedMilestone = Integer.MAX_VALUE;
		}
		if (srv == null) {
			return;
		}
		String crateId = config.get(CrateSettings.KEYALL_CRATE);
		int amount = config.get(CrateSettings.KEYALL_AMOUNT);
		boolean physical = config.get(CrateSettings.KEYALL_PHYSICAL);
		Optional<Crate> crateOpt = crateService.store().crate(crateId);
		if (crateOpt.isEmpty()) {
			log.warn("Scheduled key-all skipped: crate '{}' does not exist", crateId);
			return;
		}
		Crate crate = crateOpt.get();
		AuditActor system = AuditActor.system(MejtaCrates.ID);
		List<ServerPlayer> online = List.copyOf(srv.getPlayerList().getPlayers());
		int given = 0;
		for (ServerPlayer player : online) {
			boolean ok = physical
					? crateService.givePhysical(srv, system, player.getUUID(), player.getGameProfile().name(), crate, amount)
					: crateService.giveVirtual(srv, system, player.getUUID(), player.getGameProfile().name(), crate, amount);
			if (ok) {
				given++;
			}
		}
		MejtaCoreAPI.audit().record(AuditEntry.builder(MejtaCrates.ID, "keyall.run")
				.actor(system)
				.outcome(AuditOutcome.SUCCESS)
				.detail("crate", crate.id())
				.detail("amount", amount)
				.detail("kind", physical ? "physical" : "virtual")
				.detail("players", given)
				.detail("trigger", wasManual ? "manual" : "scheduled")
				.build());
		if (!online.isEmpty()) {
			Component banner = Component.literal("Key-all! ").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)
					.append(Component.literal("Everyone online received " + amount + "x ").withStyle(ChatFormatting.GREEN))
					.append(CrateTexts.name(crate))
					.append(Component.literal(" key" + (amount == 1 ? "" : "s") + "!").withStyle(ChatFormatting.GREEN));
			srv.getPlayerList().broadcastSystemMessage(banner, false);
		}
	}

	private void broadcastCountdown(int seconds) {
		MinecraftServer srv = this.server;
		if (srv == null) {
			return;
		}
		String template = config.get(CrateSettings.KEYALL_BROADCAST_MESSAGE);
		String formatted = formatBroadcast(template, seconds);
		srv.getPlayerList().broadcastSystemMessage(Component.literal(formatted).withStyle(ChatFormatting.GOLD), false);
	}

	private void broadcastCancelled() {
		MinecraftServer srv = this.server;
		if (srv == null) {
			return;
		}
		srv.getPlayerList().broadcastSystemMessage(Component.literal("The key-all countdown was cancelled.").withStyle(ChatFormatting.YELLOW), false);
	}

	private void updateBossBar(int remainingSeconds, int windowSeconds) {
		MinecraftServer srv = this.server;
		if (srv == null) {
			return;
		}
		Optional<Crate> crateOpt = crateService.store().crate(config.get(CrateSettings.KEYALL_CRATE));
		if (crateOpt.isEmpty()) {
			removeBossBar();
			return;
		}
		Crate crate = crateOpt.get();
		float progress = bossBarProgress(remainingSeconds, windowSeconds);
		Component title = Component.literal("Key-All (" + crate.name() + ") in " + formatCountdown(remainingSeconds) + "!")
				.withStyle(ChatFormatting.YELLOW);
		MejtaCoreAPI.bossBars().show(srv, BOSS_BAR_ID, title, progress, BossEvent.BossBarColor.YELLOW);
	}

	private void removeBossBar() {
		if (MejtaCoreAPI.bossBars().isActive(BOSS_BAR_ID)) {
			MejtaCoreAPI.bossBars().remove(BOSS_BAR_ID);
		}
	}

	// ---------------------------------------------------------------- pure countdown milestone logic

	public static boolean isCountdownActive(int remainingSeconds, int windowSeconds) {
		return windowSeconds > 0 && remainingSeconds > 0 && remainingSeconds <= windowSeconds;
	}

	public static float bossBarProgress(int remainingSeconds, int windowSeconds) {
		if (windowSeconds <= 0 || remainingSeconds <= 0) {
			return 0.0f;
		}
		if (remainingSeconds >= windowSeconds) {
			return 1.0f;
		}
		return Math.clamp((float) remainingSeconds / (float) windowSeconds, 0.0f, 1.0f);
	}

	/**
	 * Returns the sorted descending list of countdown milestones (in seconds) for a countdown window:
	 * {@code maxCountdownSeconds} (e.g. 300s = 5m), 60s, 30s, 10s, and 5..1s, keeping only milestones
	 * within {@code 1..maxCountdownSeconds}.
	 */
	public static List<Integer> milestonesForWindow(int maxCountdownSeconds) {
		if (maxCountdownSeconds <= 0) {
			return List.of();
		}
		TreeSet<Integer> set = new TreeSet<>(Comparator.reverseOrder());
		set.add(maxCountdownSeconds);
		for (int m : FIXED_MILESTONES) {
			if (m <= maxCountdownSeconds) {
				set.add(m);
			}
		}
		return new ArrayList<>(set);
	}

	/**
	 * Determines which countdown milestone (in seconds) should be announced when {@code remainingSeconds}
	 * are left, given {@code maxCountdownSeconds} and {@code lastAnnounced} (starts at {@link Integer#MAX_VALUE}).
	 * Picks the lowest eligible milestone that {@code remainingSeconds} has reached without re-announcing.
	 */
	public static OptionalInt nextMilestoneToAnnounce(int remainingSeconds, int maxCountdownSeconds, int lastAnnounced) {
		if (remainingSeconds <= 0 || maxCountdownSeconds <= 0) {
			return OptionalInt.empty();
		}
		int candidate = -1;
		for (int m : milestonesForWindow(maxCountdownSeconds)) {
			if (m < lastAnnounced && remainingSeconds <= m) {
				candidate = m;
			}
		}
		return candidate > 0 ? OptionalInt.of(candidate) : OptionalInt.empty();
	}

	/** Formats countdown seconds cleanly for broadcasts (e.g. {@code 5m}, {@code 1m}, {@code 30s}, {@code 5s}). */
	public static String formatCountdown(int seconds) {
		if (seconds <= 0) {
			return "0s";
		}
		int mins = seconds / 60;
		int secs = seconds % 60;
		if (mins > 0 && secs == 0) {
			return mins + "m";
		}
		if (mins > 0) {
			return mins + "m " + secs + "s";
		}
		return secs + "s";
	}

	public static String formatBroadcast(String template, int seconds) {
		String base = (template == null || template.isBlank()) ? "Key-all in {time}!" : template;
		return base.replace("{time}", formatCountdown(seconds));
	}

	public String formatTimeUntilNext() {
		return ClaimRecord.formatDuration(remainingMillis());
	}
}
