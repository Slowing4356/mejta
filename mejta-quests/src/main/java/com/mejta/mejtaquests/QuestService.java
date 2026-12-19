package com.mejta.mejtaquests;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.util.function.ToIntBiFunction;
import java.util.stream.Collectors;

import org.slf4j.Logger;

import com.google.gson.JsonElement;

import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.ServerStatsCounter;
import net.minecraft.stats.Stats;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import com.mejta.mejtacore.api.MejtaCoreAPI;
import com.mejta.mejtacore.api.audit.AuditEntry;
import com.mejta.mejtacore.api.audit.AuditOutcome;
import com.mejta.mejtacore.api.config.ConfigHandle;
import com.mejta.mejtacore.api.economy.EconomyResult;
import com.mejta.mejtacore.api.economy.EconomyService;
import com.mejta.mejtaquests.data.PlayerQuestData;
import com.mejta.mejtaquests.data.QuestCycle;
import com.mejta.mejtaquests.data.QuestDefaults;
import com.mejta.mejtaquests.data.QuestDefinition;
import com.mejta.mejtaquests.data.QuestDifficulty;
import com.mejta.mejtaquests.data.QuestPeriod;
import com.mejta.mejtaquests.data.QuestSelector;
import com.mejta.mejtaquests.data.QuestType;

/**
 * Core quest lifecycle service: loads the quest pool from config, rotates active daily/weekly quests
 * deterministically, tracks player progress, handles daily streaks and rerolls, and executes idempotent
 * write-ahead reward claims.
 */
public final class QuestService {
	public enum ClaimOutcome {
		CLAIMED,
		NOT_ACTIVE,
		NOT_COMPLETED,
		ALREADY_CLAIMED,
		SAVE_FAILED,
		DISABLED
	}

	public enum RerollOutcome {
		REROLLED,
		NO_REROLLS_LEFT,
		NOT_DAILY,
		NOT_ACTIVE,
		ALREADY_COMPLETED,
		NO_ALTERNATIVES,
		SAVE_FAILED,
		DISABLED
	}

	public record RerollResult(
			RerollOutcome outcome,
			QuestDefinition replaced,
			QuestDefinition replacement,
			int remainingRerolls,
			int maxRerolls) {
	}

	/** Abstraction over reward delivery so unit tests can verify claims without a live MinecraftServer. */
	@FunctionalInterface
	public interface RewardExecutor {
		void deliver(QuestDefinition quest, UUID playerId, String playerName, boolean cratesActive);
	}

	/** Callback invoked when a daily quest claim completes all active daily quests and advances the streak. */
	@FunctionalInterface
	public interface StreakExecutor {
		void onStreakMilestone(int newStreak, Optional<String> bonusCrate, UUID playerId, String playerName, boolean cratesActive);
	}

	/** Bridge over MejtaCore's optional economy service so coin bonuses work with zero hard dependency. */
	public interface EconomyBridge {
		boolean isAvailable();

		boolean depositCoins(UUID playerId, long wholeCoins, String reason);
	}

	public static final String PERM_DAILY_EXTRA = "mejtaquests.daily.extra";
	public static final String PERM_WEEKLY_EXTRA = "mejtaquests.weekly.extra";
	public static final String PERM_REROLL = "mejtaquests.reroll";
	public static final String FISH_CAUGHT_TARGET = "minecraft:fish_caught";

	private static final StreakExecutor NO_OP_STREAK = (streak, crate, id, name, crates) -> {
	};

	private static final EconomyBridge NO_ECONOMY = new EconomyBridge() {
		@Override
		public boolean isAvailable() {
			return false;
		}

		@Override
		public boolean depositCoins(UUID playerId, long wholeCoins, String reason) {
			return false;
		}
	};

	private static final EconomyBridge MEJTACORE_ECONOMY = new EconomyBridge() {
		@Override
		public boolean isAvailable() {
			return MejtaCoreAPI.economy().isAvailable();
		}

		@Override
		public boolean depositCoins(UUID playerId, long wholeCoins, String reason) {
			if (wholeCoins <= 0) {
				return false;
			}
			EconomyService eco = MejtaCoreAPI.economy();
			if (!eco.isAvailable()) {
				return false;
			}
			long minor = toMinorUnits(wholeCoins, eco.fractionDigits());
			if (minor <= 0) {
				return false;
			}
			EconomyResult res = eco.deposit(playerId, minor, MejtaQuests.ID, reason);
			return res.success();
		}
	};

	private final QuestStore store;
	private final ConfigHandle config;
	private final Logger log;
	private final Clock clock;
	private final BooleanSupplier cratesActiveSupplier;
	private final Supplier<Path> cratesDirSupplier;
	private final ToIntBiFunction<UUID, String> permIntLookup;
	private final EconomyBridge economyBridge;
	private final CommunityGoalService communityGoal;

	private volatile List<QuestDefinition> pool = List.of();
	/** Per-player baseline snapshots of crafted/used stat counters for CRAFT_OR_COOK delta tracking. */
	private final Map<UUID, Map<String, Integer>> statSnapshots = new ConcurrentHashMap<>();
	/** Per-player baseline snapshots of Stats.FISH_CAUGHT for FISH_CAUGHT delta tracking. */
	private final Map<UUID, Integer> fishSnapshots = new ConcurrentHashMap<>();
	/** Per-player baseline snapshots for breeding, villager trading and enchanting stats. */
	private final Map<UUID, Map<String, Integer>> counterSnapshots = new ConcurrentHashMap<>();
	/** Per-player baseline snapshot (in cm) for travel distance deltas. */
	private final Map<UUID, Integer> travelSnapshots = new ConcurrentHashMap<>();

	public QuestService(QuestStore store, ConfigHandle config, Logger log) {
		this(store, config, log, Clock.systemUTC(),
				() -> MejtaCoreAPI.isAddonActive("mejtacrates"),
				() -> MejtaCoreAPI.dataDirectory("mejtacrates").resolve("store").resolve("crates"),
				(playerId, prefix) -> Math.max(0, MejtaCoreAPI.permissions().getInt(playerId, prefix, 0)),
				MEJTACORE_ECONOMY,
				new CommunityGoalService(store.raw(), config, log));
	}

	public QuestService(QuestStore store, ConfigHandle config, Logger log, Clock clock, BooleanSupplier cratesActiveSupplier) {
		this(store, config, log, clock, cratesActiveSupplier, () -> null, (playerId, prefix) -> 0, NO_ECONOMY, null);
	}

	public QuestService(
			QuestStore store,
			ConfigHandle config,
			Logger log,
			Clock clock,
			BooleanSupplier cratesActiveSupplier,
			Supplier<Path> cratesDirSupplier,
			ToIntBiFunction<UUID, String> permIntLookup) {
		this(store, config, log, clock, cratesActiveSupplier, cratesDirSupplier, permIntLookup, NO_ECONOMY, null);
	}

	public QuestService(
			QuestStore store,
			ConfigHandle config,
			Logger log,
			Clock clock,
			BooleanSupplier cratesActiveSupplier,
			Supplier<Path> cratesDirSupplier,
			ToIntBiFunction<UUID, String> permIntLookup,
			EconomyBridge economyBridge,
			CommunityGoalService communityGoal) {
		this.store = Objects.requireNonNull(store, "store");
		this.config = Objects.requireNonNull(config, "config");
		this.log = Objects.requireNonNull(log, "log");
		this.clock = Objects.requireNonNull(clock, "clock");
		this.cratesActiveSupplier = Objects.requireNonNull(cratesActiveSupplier, "cratesActiveSupplier");
		this.cratesDirSupplier = Objects.requireNonNull(cratesDirSupplier, "cratesDirSupplier");
		this.permIntLookup = Objects.requireNonNull(permIntLookup, "permIntLookup");
		this.economyBridge = economyBridge == null ? NO_ECONOMY : economyBridge;
		this.communityGoal = communityGoal != null ? communityGoal : new CommunityGoalService(
				store.raw(), config, log, clock, (cmd, g, crate, s) -> {}, n -> {}, new CommunityGoalService.BossBarBridge() {
					@Override
					public void show(MinecraftServer s, String id, Component t, float p, net.minecraft.world.BossEvent.BossBarColor c) {
					}

					@Override
					public void remove(String id) {
					}
				});
		reloadPool();
	}

	public QuestStore store() {
		return store;
	}

	public ConfigHandle config() {
		return config;
	}

	public CommunityGoalService communityGoal() {
		return communityGoal;
	}

	public Instant now() {
		return clock.instant();
	}

	public boolean isEnabled() {
		return config.get(QuestSettings.ENABLED);
	}

	public boolean isCratesActive() {
		return cratesActiveSupplier.getAsBoolean();
	}

	public boolean isEconomyAvailable() {
		return economyBridge.isAvailable();
	}

	/** Parses the {@code "quests"} raw JSON section from config into the active quest pool. */
	public int reloadPool() {
		Optional<JsonElement> raw = config.raw(QuestSettings.QUESTS_SECTION);
		if (raw.isEmpty() || !raw.get().isJsonArray()) {
			pool = QuestDefaults.defaultPool();
			log.warn("MejtaQuests 'quests' section missing or not an array; using {} built-in quests", pool.size());
			return pool.size();
		}
		Map<String, QuestDefinition> loaded = new LinkedHashMap<>();
		int skipped = 0;
		for (JsonElement el : raw.get().getAsJsonArray()) {
			if (!el.isJsonObject()) {
				skipped++;
				continue;
			}
			Optional<QuestDefinition> parsed = QuestDefinition.fromJson(el.getAsJsonObject());
			if (parsed.isEmpty()) {
				skipped++;
				continue;
			}
			QuestDefinition q = parsed.get();
			if (loaded.putIfAbsent(q.id(), q) != null) {
				log.warn("Duplicate quest id '{}' in config; keeping first definition", q.id());
			}
		}
		if (loaded.isEmpty()) {
			pool = QuestDefaults.defaultPool();
			log.warn("No valid quests found in config (skipped {}); falling back to {} built-in quests", skipped, pool.size());
		} else {
			pool = List.copyOf(loaded.values());
			if (skipped > 0) {
				log.warn("Loaded {} quest(s) from config ({} invalid entry/entries skipped)", pool.size(), skipped);
			}
		}
		return pool.size();
	}

	// ---------------------------------------------------------------- crate & coin reward resolution

	/** Returns the configured MejtaCrates crate ID for {@code difficulty}. */
	public String crateForDifficulty(QuestDifficulty difficulty) {
		String raw = switch (Objects.requireNonNull(difficulty, "difficulty")) {
			case EASY -> config.get(QuestSettings.REWARD_EASY_CRATE);
			case MEDIUM -> config.get(QuestSettings.REWARD_MEDIUM_CRATE);
			case HARD -> config.get(QuestSettings.REWARD_HARD_CRATE);
		};
		String fallback = switch (difficulty) {
			case EASY -> "common";
			case MEDIUM -> "adventurer";
			case HARD -> "explorer";
		};
		return raw == null || raw.isBlank() ? fallback : raw.trim().toLowerCase(Locale.ROOT);
	}

	/**
	 * Resolves the MejtaCrates crate ID for {@code quest}: explicit {@code reward_crate}, crate parsed
	 * from {@code reward_command}, or the difficulty tier crate when both are blank.
	 */
	public Optional<String> resolveCrateId(QuestDefinition quest) {
		if (quest.hasRewardCrate()) {
			return Optional.of(quest.rewardCrate());
		}
		Optional<String> fromCmd = quest.referencedCrateId();
		if (fromCmd.isPresent()) {
			return fromCmd;
		}
		if (quest.rewardCommand().isEmpty()) {
			return Optional.of(crateForDifficulty(quest.difficulty()));
		}
		return Optional.empty();
	}

	/** Formats the console reward command for {@code quest}, resolving blank crate to the difficulty tier crate. */
	public String resolveRewardCommand(QuestDefinition quest, String playerName, String playerUuid) {
		if (quest.hasRewardCrate() || !quest.rewardCommand().isEmpty()) {
			return quest.formatRewardCommand(playerName, playerUuid);
		}
		String crateId = crateForDifficulty(quest.difficulty());
		return "crates give " + playerName + " " + crateId + " " + quest.rewardAmount();
	}

	/** Returns the configured whole-coin bonus for {@code difficulty} (0 = disabled). */
	public int coinBonusForDifficulty(QuestDifficulty difficulty) {
		return switch (Objects.requireNonNull(difficulty, "difficulty")) {
			case EASY -> Math.max(0, config.get(QuestSettings.REWARD_COIN_BONUS_EASY));
			case MEDIUM -> Math.max(0, config.get(QuestSettings.REWARD_COIN_BONUS_MEDIUM));
			case HARD -> Math.max(0, config.get(QuestSettings.REWARD_COIN_BONUS_HARD));
		};
	}

	/** Converts whole currency units to MejtaCore minor units for the given {@code fractionDigits}. */
	public static long toMinorUnits(long wholeCoins, int fractionDigits) {
		if (wholeCoins <= 0) {
			return 0L;
		}
		int digits = Math.max(0, Math.min(fractionDigits, 6));
		long scale = 1L;
		for (int i = 0; i < digits; i++) {
			scale *= 10L;
		}
		try {
			return Math.multiplyExact(wholeCoins, scale);
		} catch (ArithmeticException e) {
			return Long.MAX_VALUE;
		}
	}

	/** Deposits the configured coin bonus for {@code quest} if economy is available and bonus > 0. */
	public boolean depositCoinBonus(QuestDefinition quest, UUID playerId) {
		if (playerId == null || !economyBridge.isAvailable()) {
			return false;
		}
		int coins = coinBonusForDifficulty(quest.difficulty());
		if (coins <= 0) {
			return false;
		}
		return economyBridge.depositCoins(playerId, coins, "quest reward: " + quest.id());
	}

	/** Crisp reward summary shown in menus and chat, e.g. {@code "1x Heroic Key + 150 Coins"}. */
	public String formatRewardDisplay(QuestDefinition quest) {
		String base;
		if (quest.targetsMejtaCrates() && !isCratesActive() && quest.hasFallbackItem()) {
			base = quest.fallbackCount() + "x " + prettyName(quest.fallbackItem());
		} else {
			Optional<String> crateId = resolveCrateId(quest);
			if (crateId.isPresent()) {
				int amount = quest.rewardAmount();
				base = amount + "x " + prettyName(crateId.get()) + (amount == 1 ? " Key" : " Keys");
			} else {
				base = quest.rewardLabel();
			}
		}
		int coins = coinBonusForDifficulty(quest.difficulty());
		if (isEconomyAvailable() && coins > 0) {
			base = base + " + " + coins + " Coins";
		}
		if (quest.hasFinaleReward()) {
			String finale = quest.hasFinaleRewardCrate()
					? quest.finaleRewardAmount() + "x " + prettyName(quest.finaleRewardCrate()) + " Key"
					: quest.finaleRewardLabel();
			base = base + " + Finale: " + finale;
		}
		return base;
	}

	/** Returns the bonus crate ID for {@code streak} (day 3 and every 7-day milestone), or empty. */
	public Optional<String> streakRewardCrate(int streak) {
		if (streak == 3) {
			String crate = config.get(QuestSettings.STREAK_DAY3_CRATE);
			return crate == null || crate.isBlank() ? Optional.empty() : Optional.of(crate.trim().toLowerCase(Locale.ROOT));
		}
		if (streak > 0 && streak % 7 == 0) {
			String crate = config.get(QuestSettings.STREAK_DAY7_CRATE);
			return crate == null || crate.isBlank() ? Optional.empty() : Optional.of(crate.trim().toLowerCase(Locale.ROOT));
		}
		return Optional.empty();
	}

	/**
	 * Validates every quest in the loaded pool that references a MejtaCrates crate against existing crate
	 * JSON files in MejtaCrates' data store. Does nothing if MejtaCrates is not active.
	 */
	public List<String> validateCrates() {
		if (!isCratesActive()) {
			return List.of();
		}
		Path cratesDir;
		try {
			cratesDir = cratesDirSupplier.get();
		} catch (RuntimeException e) {
			log.debug("Could not resolve MejtaCrates directory for validation: {}", e.getMessage());
			return List.of();
		}
		if (cratesDir == null) {
			return List.of();
		}
		List<String> missing = new ArrayList<>();
		for (QuestDefinition quest : pool) {
			Optional<String> crateIdOpt = resolveCrateId(quest);
			if (crateIdOpt.isEmpty()) {
				continue;
			}
			String crateId = crateIdOpt.get();
			Path expectedFile = cratesDir.resolve(crateId + ".json");
			if (!Files.isRegularFile(expectedFile)) {
				String warning = "Quest '" + quest.id() + "' references missing MejtaCrates crate '" + crateId
						+ "' (expected file: " + expectedFile + ")";
				log.warn("{} — check for typos or create the crate in MejtaCrates", warning);
				missing.add(warning);
			}
		}
		return List.copyOf(missing);
	}

	public List<QuestDefinition> pool() {
		return pool;
	}

	public String currentDailyPeriod() {
		return QuestPeriod.dailyKey(now());
	}

	public String currentWeeklyPeriod() {
		return QuestPeriod.weeklyKey(now());
	}

	public int extraDailySlots(UUID playerId) {
		return playerId == null ? 0 : Math.max(0, permIntLookup.applyAsInt(playerId, PERM_DAILY_EXTRA));
	}

	public int extraWeeklySlots(UUID playerId) {
		return playerId == null ? 0 : Math.max(0, permIntLookup.applyAsInt(playerId, PERM_WEEKLY_EXTRA));
	}

	public int maxRerolls(UUID playerId) {
		return playerId == null ? 0 : Math.max(0, permIntLookup.applyAsInt(playerId, PERM_REROLL));
	}

	public int remainingRerolls(UUID playerId) {
		int max = maxRerolls(playerId);
		if (playerId == null || max <= 0) {
			return 0;
		}
		String today = currentDailyPeriod();
		PlayerQuestData data = store.peek(playerId, today, currentWeeklyPeriod());
		int used = today.equals(data.rerollDay()) ? data.rerollsUsed() : 0;
		return Math.max(0, max - used);
	}

	public List<QuestDefinition> activeDaily() {
		return QuestSelector.select(pool, QuestCycle.DAILY, currentDailyPeriod(), config.get(QuestSettings.DAILY_COUNT));
	}

	public List<QuestDefinition> activeWeekly() {
		return QuestSelector.select(pool, QuestCycle.WEEKLY, currentWeeklyPeriod(), config.get(QuestSettings.WEEKLY_COUNT));
	}

	/** Active daily quests for {@code playerId}, applying rank bonus slots and any daily rerolls. */
	public List<QuestDefinition> activeDailyFor(UUID playerId) {
		String dailyPeriod = currentDailyPeriod();
		int baseCount = config.get(QuestSettings.DAILY_COUNT) + extraDailySlots(playerId);
		List<QuestDefinition> ordered = QuestSelector.select(pool, QuestCycle.DAILY, dailyPeriod, pool.size());
		if (ordered.isEmpty() || baseCount <= 0) {
			return List.of();
		}
		int count = Math.min(baseCount, ordered.size());
		List<QuestDefinition> active = new ArrayList<>(ordered.subList(0, count));
		if (playerId == null) {
			return List.copyOf(active);
		}
		PlayerQuestData data = store.peek(playerId, dailyPeriod, currentWeeklyPeriod());
		if (!dailyPeriod.equals(data.rerollDay()) || data.rerolledIds().isEmpty()) {
			return List.copyOf(active);
		}
		Set<String> excluded = new HashSet<>(data.rerolledIds());
		Set<String> activeIds = active.stream().map(QuestDefinition::id).collect(Collectors.toSet());
		int nextCandidateIdx = count;
		for (String replacedId : data.rerolledIds()) {
			int slotIdx = -1;
			for (int i = 0; i < active.size(); i++) {
				if (active.get(i).id().equals(replacedId)) {
					slotIdx = i;
					break;
				}
			}
			if (slotIdx < 0) {
				continue;
			}
			QuestDefinition replacement = null;
			while (nextCandidateIdx < ordered.size()) {
				QuestDefinition candidate = ordered.get(nextCandidateIdx++);
				if (!activeIds.contains(candidate.id()) && !excluded.contains(candidate.id())) {
					replacement = candidate;
					break;
				}
			}
			if (replacement == null) {
				break;
			}
			activeIds.remove(replacedId);
			activeIds.add(replacement.id());
			active.set(slotIdx, replacement);
		}
		return List.copyOf(active);
	}

	/** Active weekly quests for {@code playerId}, including any rank bonus slots ({@code mejtaquests.weekly.extra.<n>}). */
	public List<QuestDefinition> activeWeeklyFor(UUID playerId) {
		int count = config.get(QuestSettings.WEEKLY_COUNT) + extraWeeklySlots(playerId);
		return QuestSelector.select(pool, QuestCycle.WEEKLY, currentWeeklyPeriod(), count);
	}

	public List<QuestDefinition> activeDailyFor(ServerPlayer player) {
		return activeDailyFor(player.getUUID());
	}

	public List<QuestDefinition> activeWeeklyFor(ServerPlayer player) {
		return activeWeeklyFor(player.getUUID());
	}

	public List<QuestDefinition> activeQuests() {
		List<QuestDefinition> all = new ArrayList<>();
		all.addAll(activeDaily());
		all.addAll(activeWeekly());
		return List.copyOf(all);
	}

	public List<QuestDefinition> activeChainFor(UUID playerId) {
		PlayerQuestData data = store.peek(playerId, currentDailyPeriod(), currentWeeklyPeriod());
		List<QuestDefinition> out = new ArrayList<>();
		for (QuestDefinition q : pool) {
			if (q.cycle() == QuestCycle.CHAIN && (!q.hasRequires() || data.chainClaimed(q.requires()))) {
				out.add(q);
			}
		}
		return List.copyOf(out);
	}

	public List<QuestDefinition> activeQuestsFor(UUID playerId) {
		List<QuestDefinition> all = new ArrayList<>();
		all.addAll(activeDailyFor(playerId));
		all.addAll(activeWeeklyFor(playerId));
		all.addAll(activeChainFor(playerId));
		return List.copyOf(all);
	}

	public List<QuestDefinition> activeQuestsFor(ServerPlayer player) {
		return activeQuestsFor(player.getUUID());
	}

	public Optional<QuestDefinition> findActive(String questId) {
		for (QuestDefinition q : activeQuests()) {
			if (q.id().equals(questId)) {
				return Optional.of(q);
			}
		}
		return Optional.empty();
	}

	public Optional<QuestDefinition> findActiveFor(UUID playerId, String questId) {
		for (QuestDefinition q : activeQuestsFor(playerId)) {
			if (q.id().equals(questId)) {
				return Optional.of(q);
			}
		}
		return Optional.empty();
	}

	public PlayerQuestData playerData(UUID playerId, String playerName) {
		return store.get(playerId, playerName, currentDailyPeriod(), currentWeeklyPeriod());
	}

	public PlayerQuestData playerData(ServerPlayer player) {
		return playerData(player.getUUID(), player.getGameProfile().name());
	}

	// ---------------------------------------------------------------- progress tracking

	public void onBlockBroken(ServerPlayer player, String blockId) {
		if (!isEnabled() || !MejtaCoreAPI.hasPermission(player, QuestPermissions.USE)) {
			return;
		}
		recordCountable(player, QuestType.MINING, blockId, 1);
		communityGoal.recordProgress(player.getUUID(), player.getGameProfile().name(), QuestType.MINING, blockId, 1,
				player.level().getServer());
	}

	public void onMobKilled(ServerPlayer player, String entityId) {
		if (!isEnabled() || !MejtaCoreAPI.hasPermission(player, QuestPermissions.USE)) {
			return;
		}
		recordCountable(player, QuestType.MOB_KILL, entityId, 1);
		recordCountable(player, QuestType.BOSS_KILL, entityId, 1);
		MinecraftServer server = player.level().getServer();
		communityGoal.recordProgress(player.getUUID(), player.getGameProfile().name(), QuestType.MOB_KILL, entityId, 1, server);
		communityGoal.recordProgress(player.getUUID(), player.getGameProfile().name(), QuestType.BOSS_KILL, entityId, 1, server);
	}

	public void onBlockPlaced(ServerPlayer player, String blockId) {
		if (!isEnabled() || !MejtaCoreAPI.hasPermission(player, QuestPermissions.USE)) {
			return;
		}
		recordCountable(player, QuestType.BLOCK_PLACE, blockId, 1);
		communityGoal.recordProgress(player.getUUID(), player.getGameProfile().name(), QuestType.BLOCK_PLACE, blockId, 1,
				player.level().getServer());
	}

	public void onSmelted(ServerPlayer player, String itemId, int count) {
		if (!isEnabled() || count <= 0 || !MejtaCoreAPI.hasPermission(player, QuestPermissions.USE)) {
			return;
		}
		recordCountable(player, QuestType.SMELTING, itemId, count);
		communityGoal.recordProgress(player.getUUID(), player.getGameProfile().name(), QuestType.SMELTING, itemId, count,
				player.level().getServer());
	}

	public void onBrewed(ServerPlayer player, String itemId, int count) {
		if (!isEnabled() || count <= 0 || !MejtaCoreAPI.hasPermission(player, QuestPermissions.USE)) {
			return;
		}
		recordCountable(player, QuestType.ENCHANT_BREW, itemId, count);
		communityGoal.recordProgress(player.getUUID(), player.getGameProfile().name(), QuestType.ENCHANT_BREW, itemId, count,
				player.level().getServer());
	}

	public void onTamed(ServerPlayer player, String entityId) {
		if (!isEnabled() || !MejtaCoreAPI.hasPermission(player, QuestPermissions.USE)) {
			return;
		}
		recordCountable(player, QuestType.BREED_TAME, entityId, 1);
		communityGoal.recordProgress(player.getUUID(), player.getGameProfile().name(), QuestType.BREED_TAME, entityId, 1,
				player.level().getServer());
	}

	public void onCrateOpened(UUID playerId, String playerName, String crateId, MinecraftServer server) {
		if (!isEnabled() || playerId == null) {
			return;
		}
		List<QuestDefinition> completed = recordCountableProgress(playerId, playerName, QuestType.CRATE_OPEN,
				crateId == null ? "any" : crateId, 1);
		notifyCompletedIfOnline(playerId, server, completed);
		communityGoal.recordProgress(playerId, playerName, QuestType.CRATE_OPEN, crateId == null ? "any" : crateId, 1, server);
	}

	public void onMarketSale(UUID playerId, String playerName, String itemId, MinecraftServer server) {
		if (!isEnabled() || playerId == null) {
			return;
		}
		List<QuestDefinition> completed = recordCountableProgress(playerId, playerName, QuestType.MARKET_SALE,
				itemId == null ? "any" : itemId, 1);
		notifyCompletedIfOnline(playerId, server, completed);
		communityGoal.recordProgress(playerId, playerName, QuestType.MARKET_SALE, itemId == null ? "any" : itemId, 1, server);
	}

	private void notifyCompletedIfOnline(UUID playerId, MinecraftServer server, List<QuestDefinition> completed) {
		if (completed.isEmpty() || server == null) {
			return;
		}
		ServerPlayer online = server.getPlayerList().getPlayer(playerId);
		if (online != null) {
			notifyCompleted(online, completed);
		}
	}

	public void onBiomeVisited(ServerPlayer player, String biomeId) {
		if (!isEnabled() || !MejtaCoreAPI.hasPermission(player, QuestPermissions.USE)) {
			return;
		}
		recordBiome(player.getUUID(), player.getGameProfile().name(), biomeId, player);
		communityGoal.recordBiomeVisit(player.getUUID(), player.getGameProfile().name(), biomeId, player.level().getServer());
	}

	/** Pure progress helper for countable events (mining, cooking/crafting, mob hunting, fishing); testable without a live player. */
	public List<QuestDefinition> recordCountableProgress(UUID playerId, String playerName, QuestType type, String targetId, int delta) {
		if (!isEnabled() || delta <= 0 || targetId == null || targetId.isBlank()) {
			return List.of();
		}
		PlayerQuestData data = playerData(playerId, playerName);
		boolean dirty = false;
		List<QuestDefinition> completed = new ArrayList<>();
		for (QuestDefinition quest : activeQuestsFor(playerId)) {
			if (quest.type() != type || !quest.matchesTarget(targetId)) {
				continue;
			}
			PlayerQuestData.ProgressResult res = data.addProgress(quest, delta);
			if (res.changed()) {
				data = res.data();
				dirty = true;
				if (res.justCompleted()) {
					completed.add(quest);
				}
			}
		}
		if (dirty) {
			store.saveAsync(playerId, data);
		}
		return completed;
	}

	/** Pure progress helper for fishing catches ({@link QuestType#FISH_CAUGHT}). */
	public List<QuestDefinition> recordFishCaughtProgress(UUID playerId, String playerName, int delta) {
		return recordCountableProgress(playerId, playerName, QuestType.FISH_CAUGHT, FISH_CAUGHT_TARGET, delta);
	}

	/** Pure progress helper for unique biome visits; testable without a live player. */
	public List<QuestDefinition> recordBiomeProgress(UUID playerId, String playerName, String biomeId) {
		if (!isEnabled() || biomeId == null || biomeId.isBlank()) {
			return List.of();
		}
		PlayerQuestData data = playerData(playerId, playerName);
		boolean dirty = false;
		List<QuestDefinition> completed = new ArrayList<>();
		for (QuestDefinition quest : activeQuestsFor(playerId)) {
			if (quest.type() != QuestType.BIOME_EXPLORE || !quest.matchesTarget(biomeId)) {
				continue;
			}
			PlayerQuestData.ProgressResult res = data.recordUniqueTarget(quest, biomeId);
			if (res.changed()) {
				data = res.data();
				dirty = true;
				if (res.justCompleted()) {
					completed.add(quest);
				}
			}
		}
		if (dirty) {
			store.saveAsync(playerId, data);
		}
		return completed;
	}

	private void recordCountable(ServerPlayer player, QuestType type, String targetId, int delta) {
		List<QuestDefinition> completed = recordCountableProgress(player.getUUID(), player.getGameProfile().name(), type, targetId, delta);
		notifyCompleted(player, completed);
	}

	private void recordBiome(UUID playerId, String playerName, String biomeId, ServerPlayer online) {
		List<QuestDefinition> completed = recordBiomeProgress(playerId, playerName, biomeId);
		if (online != null) {
			notifyCompleted(online, completed);
		}
	}

	private void notifyCompleted(ServerPlayer player, List<QuestDefinition> completed) {
		if (completed.isEmpty() || !config.get(QuestSettings.NOTIFY_COMPLETION)) {
			return;
		}
		for (QuestDefinition quest : completed) {
			player.sendSystemMessage(Component.literal("[Quests] ").withStyle(ChatFormatting.GOLD)
					.append(Component.literal("Completed ").withStyle(ChatFormatting.GREEN))
					.append(Component.literal(quest.title()).withStyle(ChatFormatting.AQUA))
					.append(Component.literal("! Claim your reward with ").withStyle(ChatFormatting.GREEN))
					.append(Component.literal("/quests").withStyle(ChatFormatting.YELLOW))
					.append(Component.literal(".").withStyle(ChatFormatting.GREEN)));
		}
	}

	// ---------------------------------------------------------------- periodic sampling (biomes & cooking/crafting stats)

	/** Initializes stat snapshot baseline for a player who just joined so prior lifetime stats don't auto-complete quests. */
	public void onPlayerJoin(ServerPlayer player) {
		UUID id = player.getUUID();
		statSnapshots.put(id, captureCookCraftStats(player));
		fishSnapshots.put(id, captureFishCaughtStat(player));
		counterSnapshots.put(id, captureCounterStats(player));
		travelSnapshots.put(id, captureTravelCm(player));
		if (isEnabled() && MejtaCoreAPI.hasPermission(player, QuestPermissions.USE)) {
			long ready = countClaimable(player);
			if (ready > 0) {
				player.sendSystemMessage(Component.literal("[Quests] ").withStyle(ChatFormatting.GOLD)
						.append(Component.literal("You have " + ready + " completed quest reward" + (ready == 1 ? "" : "s")
								+ " ready to claim! Run /quests.").withStyle(ChatFormatting.GREEN)));
			}
			communityGoal.onPlayerJoin(player);
		}
	}

	public void onPlayerDisconnect(UUID playerId) {
		statSnapshots.remove(playerId);
		fishSnapshots.remove(playerId);
		counterSnapshots.remove(playerId);
		travelSnapshots.remove(playerId);
	}

	public void clearSnapshots() {
		statSnapshots.clear();
		fishSnapshots.clear();
		counterSnapshots.clear();
		travelSnapshots.clear();
	}

	/** Samples every online player's current biome, CRAFT_OR_COOK, FISH_CAUGHT and new stat deltas (called every 40 ticks). */
	public void sampleOnlinePlayers(MinecraftServer server) {
		if (!isEnabled() || server == null) {
			return;
		}
		CommunityGoalService.GoalState goal = communityGoal.isEnabled() ? communityGoal.currentGoal() : null;
		boolean goalActive = goal != null && goal.phase() == CommunityGoalService.Phase.ACTIVE;
		boolean goalBiome = goalActive && goal.type() == QuestType.BIOME_EXPLORE;
		boolean goalCook = goalActive && goal.type() == QuestType.CRAFT_OR_COOK;
		boolean goalFish = goalActive && goal.type() == QuestType.FISH_CAUGHT;

		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			if (!MejtaCoreAPI.hasPermission(player, QuestPermissions.USE)) {
				continue;
			}
			List<QuestDefinition> active = activeQuestsFor(player);
			boolean hasBiomeQuests = goalBiome || active.stream().anyMatch(q -> q.type() == QuestType.BIOME_EXPLORE);
			boolean hasCookQuests = goalCook || active.stream().anyMatch(q -> q.type() == QuestType.CRAFT_OR_COOK);
			boolean hasFishQuests = goalFish || active.stream().anyMatch(q -> q.type() == QuestType.FISH_CAUGHT);
			boolean hasCounterQuests = (goalActive && (goal.type() == QuestType.BREED_TAME || goal.type() == QuestType.VILLAGER_TRADE
					|| goal.type() == QuestType.ENCHANT_BREW))
					|| active.stream().anyMatch(q -> q.type() == QuestType.BREED_TAME || q.type() == QuestType.VILLAGER_TRADE
							|| q.type() == QuestType.ENCHANT_BREW);
			boolean hasTravelQuests = (goalActive && goal.type() == QuestType.TRAVEL_DISTANCE)
					|| active.stream().anyMatch(q -> q.type() == QuestType.TRAVEL_DISTANCE);
			if (hasBiomeQuests) {
				player.level().getBiome(player.blockPosition()).unwrapKey()
						.map(k -> k.identifier().toString())
						.ifPresent(biomeId -> onBiomeVisited(player, biomeId));
			}
			if (hasCookQuests) {
				pollCookCraftDeltas(player, server);
			}
			if (hasFishQuests) {
				pollFishDeltas(player, server);
			}
			if (hasCounterQuests) {
				pollCounterDeltas(player, server);
			}
			if (hasTravelQuests) {
				pollTravelDeltas(player, server);
			}
		}
	}

	private void pollCounterDeltas(ServerPlayer player, MinecraftServer server) {
		Map<String, Integer> current = captureCounterStats(player);
		Map<String, Integer> previous = counterSnapshots.put(player.getUUID(), current);
		if (previous == null) {
			return;
		}
		recordStatDelta(player, QuestType.BREED_TAME, "any", current, previous, "animals_bred", server);
		recordStatDelta(player, QuestType.VILLAGER_TRADE, "any", current, previous, "villager_trades", server);
		recordStatDelta(player, QuestType.ENCHANT_BREW, "enchant", current, previous, "enchanted", server);
	}

	private void recordStatDelta(ServerPlayer player, QuestType type, String targetId, Map<String, Integer> current,
			Map<String, Integer> previous, String key, MinecraftServer server) {
		int delta = current.getOrDefault(key, 0) - previous.getOrDefault(key, 0);
		if (delta <= 0) {
			return;
		}
		recordCountable(player, type, targetId, delta);
		communityGoal.recordProgress(player.getUUID(), player.getGameProfile().name(), type, targetId, delta, server);
	}

	private void pollTravelDeltas(ServerPlayer player, MinecraftServer server) {
		int current = captureTravelCm(player);
		Integer previous = travelSnapshots.get(player.getUUID());
		if (previous == null) {
			travelSnapshots.put(player.getUUID(), current);
			return;
		}
		int delta = current - previous;
		if (delta <= 0) {
			return;
		}
		int blocks = delta / 100;
		int remainder = delta % 100;
		travelSnapshots.put(player.getUUID(), current - remainder);
		if (blocks > 0) {
			recordCountable(player, QuestType.TRAVEL_DISTANCE, "travel", blocks);
			communityGoal.recordProgress(player.getUUID(), player.getGameProfile().name(), QuestType.TRAVEL_DISTANCE, "travel", blocks, server);
		}
	}

	private static Map<String, Integer> captureCounterStats(ServerPlayer player) {
		ServerStatsCounter stats = player.getStats();
		Map<String, Integer> out = new HashMap<>();
		out.put("animals_bred", stats.getValue(Stats.CUSTOM.get(Stats.ANIMALS_BRED)));
		out.put("villager_trades", stats.getValue(Stats.CUSTOM.get(Stats.TRADED_WITH_VILLAGER)));
		out.put("enchanted", stats.getValue(Stats.CUSTOM.get(Stats.ENCHANT_ITEM)));
		return out;
	}

	private static int captureTravelCm(ServerPlayer player) {
		ServerStatsCounter stats = player.getStats();
		List<Identifier> travelStats = List.of(
				Stats.WALK_ONE_CM, Stats.SPRINT_ONE_CM, Stats.CROUCH_ONE_CM, Stats.SWIM_ONE_CM,
				Stats.WALK_ON_WATER_ONE_CM, Stats.WALK_UNDER_WATER_ONE_CM, Stats.FLY_ONE_CM,
				Stats.MINECART_ONE_CM, Stats.BOAT_ONE_CM, Stats.PIG_ONE_CM, Stats.HORSE_ONE_CM,
				Stats.STRIDER_ONE_CM, Stats.NAUTILUS_ONE_CM, Stats.HAPPY_GHAST_ONE_CM);
		long total = 0;
		for (Identifier stat : travelStats) {
			total += stats.getValue(Stats.CUSTOM.get(stat));
		}
		return (int) Math.min(Integer.MAX_VALUE, total);
	}

	private void pollFishDeltas(ServerPlayer player, MinecraftServer server) {
		int current = captureFishCaughtStat(player);
		Integer previous = fishSnapshots.put(player.getUUID(), current);
		if (previous == null) {
			return;
		}
		int delta = current - previous;
		if (delta > 0) {
			recordCountable(player, QuestType.FISH_CAUGHT, FISH_CAUGHT_TARGET, delta);
			communityGoal.recordProgress(player.getUUID(), player.getGameProfile().name(), QuestType.FISH_CAUGHT, FISH_CAUGHT_TARGET, delta, server);
		}
	}

	private static int captureFishCaughtStat(ServerPlayer player) {
		return player.getStats().getValue(Stats.CUSTOM.get(Stats.FISH_CAUGHT));
	}

	private void pollCookCraftDeltas(ServerPlayer player, MinecraftServer server) {
		Map<String, Integer> current = captureCookCraftStats(player);
		Map<String, Integer> previous = statSnapshots.put(player.getUUID(), current);
		if (previous == null) {
			return;
		}
		for (Map.Entry<String, Integer> entry : current.entrySet()) {
			String itemId = entry.getKey();
			int prev = previous.getOrDefault(itemId, 0);
			int delta = entry.getValue() - prev;
			if (delta > 0) {
				recordCountable(player, QuestType.CRAFT_OR_COOK, itemId, delta);
				communityGoal.recordProgress(player.getUUID(), player.getGameProfile().name(), QuestType.CRAFT_OR_COOK, itemId, delta, server);
			}
		}
	}

	/**
	 * Reads current crafted/used stat counters for all registered items matching active {@link QuestType#CRAFT_OR_COOK}
	 * quests or an active {@link QuestType#CRAFT_OR_COOK} community goal.
	 */
	private Map<String, Integer> captureCookCraftStats(ServerPlayer player) {
		List<QuestDefinition> cookQuests = activeQuestsFor(player).stream()
				.filter(q -> q.type() == QuestType.CRAFT_OR_COOK)
				.toList();
		CommunityGoalService.GoalState goal = communityGoal.isEnabled() ? communityGoal.currentGoal() : null;
		boolean matchCommunity = goal != null && !goal.completed() && goal.type() == QuestType.CRAFT_OR_COOK;
		if (cookQuests.isEmpty() && !matchCommunity) {
			return Map.of();
		}
		ServerStatsCounter stats = player.getStats();
		Map<String, Integer> snapshot = new HashMap<>();
		for (Identifier key : BuiltInRegistries.ITEM.keySet()) {
			String id = key.toString();
			boolean matched = matchCommunity && goal.matchesTarget(id);
			if (!matched) {
				for (QuestDefinition q : cookQuests) {
					if (q.matchesTarget(id)) {
						matched = true;
						break;
					}
				}
			}
			if (!matched) {
				continue;
			}
			Item item = BuiltInRegistries.ITEM.getOptional(key).orElse(null);
			if (item == null) {
				continue;
			}
			int crafted = stats.getValue(Stats.ITEM_CRAFTED.get(item));
			int value = crafted;
			if (id.startsWith("farmersdelight:")) {
				int used = stats.getValue(Stats.ITEM_USED.get(item));
				value = Math.max(crafted, used);
			}
			snapshot.put(id, value);
		}
		return snapshot;
	}

	private void refreshStatBaselinesAfterReroll(ServerPlayer player) {
		UUID id = player.getUUID();
		Map<String, Integer> freshCook = captureCookCraftStats(player);
		statSnapshots.compute(id, (k, existing) -> {
			if (existing == null) {
				return freshCook;
			}
			Map<String, Integer> merged = new HashMap<>(existing);
			freshCook.forEach(merged::putIfAbsent);
			return merged;
		});
		fishSnapshots.putIfAbsent(id, captureFishCaughtStat(player));
		counterSnapshots.putIfAbsent(id, captureCounterStats(player));
		travelSnapshots.putIfAbsent(id, captureTravelCm(player));
	}

	// ---------------------------------------------------------------- rerolling daily quests

	/** Rerolls an uncompleted active daily quest for a live player and refreshes stat baselines. */
	public RerollResult reroll(ServerPlayer player, String questId) {
		RerollResult result = reroll(player.getUUID(), player.getGameProfile().name(), questId);
		if (result.outcome() == RerollOutcome.REROLLED) {
			refreshStatBaselinesAfterReroll(player);
		}
		return result;
	}

	/** Testable daily quest reroll using write-ahead durable persistence. */
	public RerollResult reroll(UUID playerId, String playerName, String questId) {
		if (!isEnabled()) {
			return new RerollResult(RerollOutcome.DISABLED, null, null, 0, maxRerolls(playerId));
		}
		String dailyPeriod = currentDailyPeriod();
		List<QuestDefinition> currentDaily = activeDailyFor(playerId);
		int max = maxRerolls(playerId);
		PlayerQuestData data = playerData(playerId, playerName);
		int used = dailyPeriod.equals(data.rerollDay()) ? data.rerollsUsed() : 0;
		int remaining = Math.max(0, max - used);

		int slotIdx = -1;
		QuestDefinition target = null;
		for (int i = 0; i < currentDaily.size(); i++) {
			if (currentDaily.get(i).id().equals(questId)) {
				slotIdx = i;
				target = currentDaily.get(i);
				break;
			}
		}
		if (target == null) {
			boolean isWeekly = activeWeeklyFor(playerId).stream().anyMatch(q -> q.id().equals(questId));
			return new RerollResult(isWeekly ? RerollOutcome.NOT_DAILY : RerollOutcome.NOT_ACTIVE,
					null, null, remaining, max);
		}
		PlayerQuestData.QuestEntry entry = data.entry(target);
		if (entry.claimed() || entry.isCompleted(target.required())) {
			return new RerollResult(RerollOutcome.ALREADY_COMPLETED, target, null, remaining, max);
		}
		if (used >= max) {
			return new RerollResult(RerollOutcome.NO_REROLLS_LEFT, target, null, 0, max);
		}

		// Ensure at least one unused daily quest exists in the pool for today.
		List<QuestDefinition> ordered = QuestSelector.select(pool, QuestCycle.DAILY, dailyPeriod, pool.size());
		Set<String> activeIds = currentDaily.stream().map(QuestDefinition::id).collect(Collectors.toSet());
		Set<String> excluded = new HashSet<>(data.rerolledIds());
		boolean hasAlternative = false;
		for (QuestDefinition candidate : ordered) {
			if (!activeIds.contains(candidate.id()) && !excluded.contains(candidate.id())) {
				hasAlternative = true;
				break;
			}
		}
		if (!hasAlternative) {
			return new RerollResult(RerollOutcome.NO_ALTERNATIVES, target, null, remaining, max);
		}

		PlayerQuestData updated = data.withReroll(dailyPeriod, target.id(), 1);
		try {
			store.saveNow(playerId, updated);
		} catch (IOException e) {
			log.error("Failed to durably save reroll '{}' for {}", questId, playerName, e);
			return new RerollResult(RerollOutcome.SAVE_FAILED, target, null, remaining, max);
		}

		List<QuestDefinition> nextDaily = activeDailyFor(playerId);
		QuestDefinition replacement = slotIdx < nextDaily.size() ? nextDaily.get(slotIdx) : null;
		return new RerollResult(RerollOutcome.REROLLED, target, replacement, Math.max(0, max - (used + 1)), max);
	}

	// ---------------------------------------------------------------- claiming rewards

	public long countClaimable(ServerPlayer player) {
		PlayerQuestData data = playerData(player);
		long count = 0;
		for (QuestDefinition q : activeQuestsFor(player)) {
			if (data.entry(q).isClaimable(q.required())) {
				count++;
			}
		}
		return count;
	}

	/**
	 * Claims the reward for {@code questId} for a live player. Persists the claimed flag (and daily streak
	 * update when applicable) synchronously via {@link QuestStore#saveNow} BEFORE delivering any reward.
	 */
	public ClaimOutcome claim(ServerPlayer player, String questId) {
		return claim(
				player.getUUID(),
				player.getGameProfile().name(),
				questId,
				(quest, uuid, name, cratesActive) -> deliverReward(player, quest, cratesActive),
				(newStreak, bonusCrate, uuid, name, cratesActive) -> deliverStreakReward(player, newStreak, bonusCrate, cratesActive));
	}

	/** Testable claim implementation using a write-ahead durable save before invoking {@code executor}. */
	public ClaimOutcome claim(UUID playerId, String playerName, String questId, RewardExecutor executor) {
		return claim(playerId, playerName, questId, executor, NO_OP_STREAK);
	}

	/** Testable claim implementation that also reports daily streak milestone triggers. */
	public ClaimOutcome claim(
			UUID playerId,
			String playerName,
			String questId,
			RewardExecutor executor,
			StreakExecutor streakExecutor) {
		if (!isEnabled()) {
			return ClaimOutcome.DISABLED;
		}
		Optional<QuestDefinition> optQuest = findActiveFor(playerId, questId);
		if (optQuest.isEmpty()) {
			return ClaimOutcome.NOT_ACTIVE;
		}
		QuestDefinition quest = optQuest.get();
		PlayerQuestData current = playerData(playerId, playerName);
		PlayerQuestData.QuestEntry entry = current.entry(quest);
		if (entry.claimed()) {
			return ClaimOutcome.ALREADY_CLAIMED;
		}
		if (!entry.isCompleted(quest.required())) {
			return ClaimOutcome.NOT_COMPLETED;
		}
		Optional<PlayerQuestData> claimedOpt = current.markClaimed(quest);
		if (claimedOpt.isEmpty()) {
			return ClaimOutcome.ALREADY_CLAIMED;
		}
		PlayerQuestData claimedData = claimedOpt.get();
		PlayerQuestData updated = claimedData;

		int streakAdvancedTo = 0;
		if (quest.cycle() == QuestCycle.DAILY) {
			List<QuestDefinition> dailyQuests = activeDailyFor(playerId);
			boolean allDailyClaimed = !dailyQuests.isEmpty()
					&& dailyQuests.stream().allMatch(q -> claimedData.entry(q).claimed());
			if (allDailyClaimed) {
				Optional<PlayerQuestData> withStreak = claimedData.advanceDailyStreak(currentDailyPeriod());
				if (withStreak.isPresent()) {
					updated = withStreak.get();
					streakAdvancedTo = updated.dailyStreak();
				}
			}
		}

		try {
			store.saveNow(playerId, updated);
		} catch (IOException e) {
			log.error("Failed to durably save quest claim '{}' for {}; reward withheld to prevent duplication", questId, playerName, e);
			return ClaimOutcome.SAVE_FAILED;
		}

		boolean cratesActive = isCratesActive();
		executor.deliver(quest, playerId, playerName, cratesActive);
		if (streakAdvancedTo > 0) {
			Optional<String> bonusCrate = streakRewardCrate(streakAdvancedTo);
			streakExecutor.onStreakMilestone(streakAdvancedTo, bonusCrate, playerId, playerName, cratesActive);
		}
		return ClaimOutcome.CLAIMED;
	}

	/** Claims every currently completed and unclaimed active quest for {@code player}. */
	public int claimAll(ServerPlayer player) {
		int claimed = 0;
		for (QuestDefinition q : activeQuestsFor(player)) {
			if (claim(player, q.id()) == ClaimOutcome.CLAIMED) {
				claimed++;
			}
		}
		return claimed;
	}

	private void deliverReward(ServerPlayer player, QuestDefinition quest, boolean cratesActive) {
		MinecraftServer server = player.level().getServer();
		String playerName = player.getGameProfile().name();
		String uuid = player.getUUID().toString();
		String deliveredDetail;
		boolean ok = true;

		boolean coinsPaid = depositCoinBonus(quest, player.getUUID());
		int coinBonus = coinsPaid ? coinBonusForDifficulty(quest.difficulty()) : 0;
		String coinSuffix = coinBonus > 0 ? " + " + coinBonus + " Coins" : "";

		if (quest.targetsMejtaCrates() && !cratesActive && quest.hasFallbackItem()) {
			Optional<ItemStack> fallback = resolveFallbackStack(quest);
			if (fallback.isPresent()) {
				handOut(player, fallback.get());
				deliveredDetail = "fallback item " + quest.fallbackItem() + " x" + quest.fallbackCount()
						+ (coinBonus > 0 ? " + " + coinBonus + " coins" : "");
				player.sendSystemMessage(Component.literal("[Quests] ").withStyle(ChatFormatting.GOLD)
						.append(Component.literal("Claimed ").withStyle(ChatFormatting.GREEN))
						.append(Component.literal(quest.title()).withStyle(ChatFormatting.AQUA))
						.append(Component.literal(" -> " + quest.fallbackCount() + "x " + fallback.get().getHoverName().getString()
								+ coinSuffix + " (MejtaCrates fallback).").withStyle(ChatFormatting.GREEN)));
			} else {
				ok = false;
				deliveredDetail = "invalid fallback item " + quest.fallbackItem();
				log.warn("Quest '{}' fallback item '{}' could not be resolved", quest.id(), quest.fallbackItem());
				player.sendSystemMessage(Component.literal("[Quests] Reward could not be delivered (invalid fallback item). Please inform staff.")
						.withStyle(ChatFormatting.RED));
			}
		} else {
			String command = resolveRewardCommand(quest, playerName, uuid);
			deliveredDetail = "command /" + command + (coinBonus > 0 ? " + " + coinBonus + " coins" : "");
			if (!command.isEmpty()) {
				try {
					server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), command);
				} catch (RuntimeException e) {
					ok = false;
					deliveredDetail = "command failed: /" + command + " (" + e + ")";
					log.error("Quest '{}' reward command failed for {}: /{}", quest.id(), playerName, command, e);
				}
			}
			if (quest.hasFinaleReward()) {
				String finaleCommand = quest.formatFinaleCommand(playerName, uuid);
				if (!finaleCommand.isEmpty()) {
					try {
						server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), finaleCommand);
					} catch (RuntimeException e) {
						ok = false;
						log.error("Quest '{}' finale reward command failed for {}: /{}", quest.id(), playerName, finaleCommand, e);
					}
				}
			}
			String rewardText = formatRewardDisplay(quest);
			player.sendSystemMessage(Component.literal("[Quests] ").withStyle(ChatFormatting.GOLD)
					.append(Component.literal("Claimed ").withStyle(ChatFormatting.GREEN))
					.append(Component.literal(quest.title()).withStyle(ChatFormatting.AQUA))
					.append(Component.literal(" -> " + rewardText + "!").withStyle(ChatFormatting.GREEN)));
		}

		if (config.get(QuestSettings.AUDIT_CLAIMS)) {
			MejtaCoreAPI.audit().record(AuditEntry.builder(MejtaQuests.ID, "quest.claim")
					.actor(MejtaCoreAPI.actor(player))
					.target(player.getUUID(), playerName)
					.outcome(ok ? AuditOutcome.SUCCESS : AuditOutcome.FAILED)
					.detail("quest", quest.id())
					.detail("cycle", quest.cycle().name())
					.detail("difficulty", quest.difficulty().name())
					.detail("reward", formatRewardDisplay(quest))
					.detail("delivery", deliveredDetail)
					.build());
		}
	}

	private void deliverStreakReward(ServerPlayer player, int newStreak, Optional<String> bonusCrate, boolean cratesActive) {
		MinecraftServer server = player.level().getServer();
		String playerName = player.getGameProfile().name();
		if (bonusCrate.isPresent()) {
			String crateId = bonusCrate.get();
			String bonusLabel;
			if (cratesActive) {
				String cmd = "crates give " + playerName + " " + crateId + " 1";
				try {
					server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), cmd);
				} catch (RuntimeException e) {
					log.error("Daily streak bonus command failed for {}: /{}", playerName, cmd, e);
				}
				bonusLabel = "1x " + prettyName(crateId) + " Key";
			} else {
				int diamonds = newStreak >= 7 ? 3 : 1;
				handOut(player, new ItemStack(Items.DIAMOND, diamonds));
				bonusLabel = diamonds + "x Diamond";
			}
			player.sendSystemMessage(Component.literal("[Quests] ").withStyle(ChatFormatting.GOLD)
					.append(Component.literal("Daily Streak Milestone: ").withStyle(ChatFormatting.YELLOW))
					.append(Component.literal(newStreak + " days! ").withStyle(ChatFormatting.AQUA))
					.append(Component.literal("Bonus reward: " + bonusLabel + "!").withStyle(ChatFormatting.GREEN)));
		} else {
			player.sendSystemMessage(Component.literal("[Quests] ").withStyle(ChatFormatting.GOLD)
					.append(Component.literal("All daily quests completed! Current streak: ").withStyle(ChatFormatting.GREEN))
					.append(Component.literal(newStreak + " day" + (newStreak == 1 ? "" : "s")).withStyle(ChatFormatting.AQUA))
					.append(Component.literal(".").withStyle(ChatFormatting.GREEN)));
		}
	}

	public static Optional<ItemStack> resolveFallbackStack(QuestDefinition quest) {
		if (!quest.hasFallbackItem()) {
			return Optional.empty();
		}
		Identifier id = Identifier.tryParse(quest.fallbackItem());
		if (id == null) {
			return Optional.empty();
		}
		return BuiltInRegistries.ITEM.getOptional(id).map(item -> new ItemStack(item, quest.fallbackCount()));
	}

	private static void handOut(ServerPlayer player, ItemStack stack) {
		ItemStack copy = stack.copy();
		player.getInventory().add(copy);
		if (!copy.isEmpty()) {
			player.drop(copy, false);
		}
	}

	/** Formats a registry or crate ID like {@code "heroic"} or {@code "minecraft:cooked_salmon"} into Title Case. */
	public static String prettyName(String id) {
		if (id == null || id.isBlank()) {
			return "";
		}
		int colon = id.indexOf(':');
		String path = colon >= 0 ? id.substring(colon + 1) : id;
		String[] parts = path.split("[_-]");
		StringBuilder sb = new StringBuilder();
		for (String part : parts) {
			if (part.isEmpty()) {
				continue;
			}
			if (!sb.isEmpty()) {
				sb.append(' ');
			}
			sb.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
		}
		return sb.toString();
	}

	/** Resets a player's quest progress durably. */
	public boolean resetPlayer(UUID playerId, String playerName) {
		try {
			store.reset(playerId, playerName, currentDailyPeriod(), currentWeeklyPeriod());
			return true;
		} catch (IOException e) {
			log.error("Failed to reset quest progress for {}", playerName, e);
			return false;
		}
	}
}
