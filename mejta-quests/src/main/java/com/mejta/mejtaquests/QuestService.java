package com.mejta.mejtaquests;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.util.function.ToIntBiFunction;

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

import com.mejta.mejtacore.api.MejtaCoreAPI;
import com.mejta.mejtacore.api.audit.AuditEntry;
import com.mejta.mejtacore.api.audit.AuditOutcome;
import com.mejta.mejtacore.api.config.ConfigHandle;
import com.mejta.mejtaquests.data.PlayerQuestData;
import com.mejta.mejtaquests.data.QuestCycle;
import com.mejta.mejtaquests.data.QuestDefaults;
import com.mejta.mejtaquests.data.QuestDefinition;
import com.mejta.mejtaquests.data.QuestPeriod;
import com.mejta.mejtaquests.data.QuestSelector;
import com.mejta.mejtaquests.data.QuestType;

/**
 * Core quest lifecycle service: loads the quest pool from config, rotates active daily/weekly quests
 * deterministically, tracks player progress, and executes idempotent write-ahead reward claims.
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

	/** Abstraction over reward delivery so unit tests can verify claims without a live MinecraftServer. */
	@FunctionalInterface
	public interface RewardExecutor {
		void deliver(QuestDefinition quest, UUID playerId, String playerName, boolean cratesActive);
	}

	public static final String PERM_DAILY_EXTRA = "mejtaquests.daily.extra";
	public static final String PERM_WEEKLY_EXTRA = "mejtaquests.weekly.extra";
	public static final String FISH_CAUGHT_TARGET = "minecraft:fish_caught";

	private final QuestStore store;
	private final ConfigHandle config;
	private final Logger log;
	private final Clock clock;
	private final BooleanSupplier cratesActiveSupplier;
	private final Supplier<Path> cratesDirSupplier;
	private final ToIntBiFunction<UUID, String> extraSlotsLookup;

	private volatile List<QuestDefinition> pool = List.of();
	/** Per-player baseline snapshots of crafted/used stat counters for CRAFT_OR_COOK delta tracking. */
	private final Map<UUID, Map<String, Integer>> statSnapshots = new ConcurrentHashMap<>();
	/** Per-player baseline snapshots of Stats.FISH_CAUGHT for FISH_CAUGHT delta tracking. */
	private final Map<UUID, Integer> fishSnapshots = new ConcurrentHashMap<>();

	public QuestService(QuestStore store, ConfigHandle config, Logger log) {
		this(store, config, log, Clock.systemUTC(),
				() -> MejtaCoreAPI.isAddonActive("mejtacrates"),
				() -> MejtaCoreAPI.dataDirectory("mejtacrates").resolve("store").resolve("crates"),
				(playerId, prefix) -> Math.max(0, MejtaCoreAPI.permissions().getInt(playerId, prefix, 0)));
	}

	public QuestService(QuestStore store, ConfigHandle config, Logger log, Clock clock, BooleanSupplier cratesActiveSupplier) {
		this(store, config, log, clock, cratesActiveSupplier, () -> null, (playerId, prefix) -> 0);
	}

	public QuestService(
			QuestStore store,
			ConfigHandle config,
			Logger log,
			Clock clock,
			BooleanSupplier cratesActiveSupplier,
			Supplier<Path> cratesDirSupplier,
			ToIntBiFunction<UUID, String> extraSlotsLookup) {
		this.store = Objects.requireNonNull(store, "store");
		this.config = Objects.requireNonNull(config, "config");
		this.log = Objects.requireNonNull(log, "log");
		this.clock = Objects.requireNonNull(clock, "clock");
		this.cratesActiveSupplier = Objects.requireNonNull(cratesActiveSupplier, "cratesActiveSupplier");
		this.cratesDirSupplier = Objects.requireNonNull(cratesDirSupplier, "cratesDirSupplier");
		this.extraSlotsLookup = Objects.requireNonNull(extraSlotsLookup, "extraSlotsLookup");
		reloadPool();
	}

	public QuestStore store() {
		return store;
	}

	public ConfigHandle config() {
		return config;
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

	/**
	 * Validates every quest in the loaded pool that references a MejtaCrates crate (via {@code reward_crate}
	 * or {@code crates give <player> <crateId> ...}) against existing crate JSON files in MejtaCrates' data store.
	 * Does nothing if MejtaCrates is not active. Returns a list of missing crate warnings (empty if all valid).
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
			Optional<String> crateIdOpt = quest.referencedCrateId();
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
		return playerId == null ? 0 : Math.max(0, extraSlotsLookup.applyAsInt(playerId, PERM_DAILY_EXTRA));
	}

	public int extraWeeklySlots(UUID playerId) {
		return playerId == null ? 0 : Math.max(0, extraSlotsLookup.applyAsInt(playerId, PERM_WEEKLY_EXTRA));
	}

	public List<QuestDefinition> activeDaily() {
		return QuestSelector.select(pool, QuestCycle.DAILY, currentDailyPeriod(), config.get(QuestSettings.DAILY_COUNT));
	}

	public List<QuestDefinition> activeWeekly() {
		return QuestSelector.select(pool, QuestCycle.WEEKLY, currentWeeklyPeriod(), config.get(QuestSettings.WEEKLY_COUNT));
	}

	/** Active daily quests for {@code playerId}, including any rank bonus slots ({@code mejtaquests.daily.extra.<n>}). */
	public List<QuestDefinition> activeDailyFor(UUID playerId) {
		int count = config.get(QuestSettings.DAILY_COUNT) + extraDailySlots(playerId);
		return QuestSelector.select(pool, QuestCycle.DAILY, currentDailyPeriod(), count);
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

	public List<QuestDefinition> activeQuestsFor(UUID playerId) {
		List<QuestDefinition> all = new ArrayList<>();
		all.addAll(activeDailyFor(playerId));
		all.addAll(activeWeeklyFor(playerId));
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
	}

	public void onMobKilled(ServerPlayer player, String entityId) {
		if (!isEnabled() || !MejtaCoreAPI.hasPermission(player, QuestPermissions.USE)) {
			return;
		}
		recordCountable(player, QuestType.MOB_KILL, entityId, 1);
	}

	public void onBiomeVisited(ServerPlayer player, String biomeId) {
		if (!isEnabled() || !MejtaCoreAPI.hasPermission(player, QuestPermissions.USE)) {
			return;
		}
		recordBiome(player.getUUID(), player.getGameProfile().name(), biomeId, player);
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
		statSnapshots.put(player.getUUID(), captureCookCraftStats(player));
		fishSnapshots.put(player.getUUID(), captureFishCaughtStat(player));
		// Remind if they have unclaimed rewards.
		if (isEnabled() && MejtaCoreAPI.hasPermission(player, QuestPermissions.USE)) {
			long ready = countClaimable(player);
			if (ready > 0) {
				player.sendSystemMessage(Component.literal("[Quests] ").withStyle(ChatFormatting.GOLD)
						.append(Component.literal("You have " + ready + " completed quest reward" + (ready == 1 ? "" : "s")
								+ " ready to claim! Run /quests.").withStyle(ChatFormatting.GREEN)));
			}
		}
	}

	public void onPlayerDisconnect(UUID playerId) {
		statSnapshots.remove(playerId);
		fishSnapshots.remove(playerId);
	}

	public void clearSnapshots() {
		statSnapshots.clear();
		fishSnapshots.clear();
	}

	/** Samples every online player's current biome, CRAFT_OR_COOK, and FISH_CAUGHT stat deltas (called every 40 ticks). */
	public void sampleOnlinePlayers(MinecraftServer server) {
		if (!isEnabled() || server == null) {
			return;
		}
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			if (!MejtaCoreAPI.hasPermission(player, QuestPermissions.USE)) {
				continue;
			}
			List<QuestDefinition> active = activeQuestsFor(player);
			boolean hasBiomeQuests = active.stream().anyMatch(q -> q.type() == QuestType.BIOME_EXPLORE);
			boolean hasCookQuests = active.stream().anyMatch(q -> q.type() == QuestType.CRAFT_OR_COOK);
			boolean hasFishQuests = active.stream().anyMatch(q -> q.type() == QuestType.FISH_CAUGHT);
			if (hasBiomeQuests) {
				player.level().getBiome(player.blockPosition()).unwrapKey()
						.map(k -> k.identifier().toString())
						.ifPresent(biomeId -> onBiomeVisited(player, biomeId));
			}
			if (hasCookQuests) {
				pollCookCraftDeltas(player);
			}
			if (hasFishQuests) {
				pollFishDeltas(player);
			}
		}
	}

	private void pollFishDeltas(ServerPlayer player) {
		int current = captureFishCaughtStat(player);
		Integer previous = fishSnapshots.put(player.getUUID(), current);
		if (previous == null) {
			return;
		}
		int delta = current - previous;
		if (delta > 0) {
			recordCountable(player, QuestType.FISH_CAUGHT, FISH_CAUGHT_TARGET, delta);
		}
	}

	private static int captureFishCaughtStat(ServerPlayer player) {
		return player.getStats().getValue(Stats.CUSTOM.get(Stats.FISH_CAUGHT));
	}

	private void pollCookCraftDeltas(ServerPlayer player) {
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
			}
		}
	}

	/**
	 * Reads current crafted/cooked stat counters for all registered items matching active {@link QuestType#CRAFT_OR_COOK}
	 * quests. Uses {@code Stats.ITEM_CRAFTED} (which vanilla updates for crafting tables, furnaces, smokers, and
	 * campfires) plus {@code Stats.ITEM_USED} for modded {@code farmersdelight:*} meals in case a modded cooking pot
	 * bypasses vanilla crafted stats.
	 */
	private Map<String, Integer> captureCookCraftStats(ServerPlayer player) {
		List<QuestDefinition> cookQuests = activeQuestsFor(player).stream()
				.filter(q -> q.type() == QuestType.CRAFT_OR_COOK)
				.toList();
		if (cookQuests.isEmpty()) {
			return Map.of();
		}
		ServerStatsCounter stats = player.getStats();
		Map<String, Integer> snapshot = new HashMap<>();
		for (Identifier key : BuiltInRegistries.ITEM.keySet()) {
			String id = key.toString();
			boolean matched = false;
			for (QuestDefinition q : cookQuests) {
				if (q.matchesTarget(id)) {
					matched = true;
					break;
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
	 * Claims the reward for {@code questId} for a live player. Persists the claimed flag synchronously via
	 * {@link QuestStore#saveNow} BEFORE executing any reward command or handing out fallback items.
	 */
	public ClaimOutcome claim(ServerPlayer player, String questId) {
		return claim(player.getUUID(), player.getGameProfile().name(), questId, (quest, uuid, name, cratesActive) ->
				deliverReward(player, quest, cratesActive));
	}

	/** Testable claim implementation using a write-ahead durable save before invoking {@code executor}. */
	public ClaimOutcome claim(UUID playerId, String playerName, String questId, RewardExecutor executor) {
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
		Optional<PlayerQuestData> updated = current.markClaimed(quest);
		if (updated.isEmpty()) {
			return ClaimOutcome.ALREADY_CLAIMED;
		}
		try {
			store.saveNow(playerId, updated.get());
		} catch (IOException e) {
			log.error("Failed to durably save quest claim '{}' for {}; reward withheld to prevent duplication", questId, playerName, e);
			return ClaimOutcome.SAVE_FAILED;
		}
		executor.deliver(quest, playerId, playerName, isCratesActive());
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

		if (quest.targetsMejtaCrates() && !cratesActive && quest.hasFallbackItem()) {
			Optional<ItemStack> fallback = resolveFallbackStack(quest);
			if (fallback.isPresent()) {
				handOut(player, fallback.get());
				deliveredDetail = "fallback item " + quest.fallbackItem() + " x" + quest.fallbackCount();
				player.sendSystemMessage(Component.literal("[Quests] ").withStyle(ChatFormatting.GOLD)
						.append(Component.literal("Claimed ").withStyle(ChatFormatting.GREEN))
						.append(Component.literal(quest.title()).withStyle(ChatFormatting.AQUA))
						.append(Component.literal(" -> " + quest.fallbackCount() + "x " + fallback.get().getHoverName().getString()
								+ " (MejtaCrates fallback).").withStyle(ChatFormatting.GREEN)));
			} else {
				ok = false;
				deliveredDetail = "invalid fallback item " + quest.fallbackItem();
				log.warn("Quest '{}' fallback item '{}' could not be resolved", quest.id(), quest.fallbackItem());
				player.sendSystemMessage(Component.literal("[Quests] Reward could not be delivered (invalid fallback item). Please inform staff.")
						.withStyle(ChatFormatting.RED));
			}
		} else {
			String command = quest.formatRewardCommand(playerName, uuid);
			deliveredDetail = "command /" + command;
			if (!command.isEmpty()) {
				try {
					server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), command);
				} catch (RuntimeException e) {
					ok = false;
					deliveredDetail = "command failed: /" + command + " (" + e + ")";
					log.error("Quest '{}' reward command failed for {}: /{}", quest.id(), playerName, command, e);
				}
			}
			player.sendSystemMessage(Component.literal("[Quests] ").withStyle(ChatFormatting.GOLD)
					.append(Component.literal("Claimed ").withStyle(ChatFormatting.GREEN))
					.append(Component.literal(quest.title()).withStyle(ChatFormatting.AQUA))
					.append(Component.literal(" -> " + quest.rewardLabel() + "!").withStyle(ChatFormatting.GREEN)));
		}

		if (config.get(QuestSettings.AUDIT_CLAIMS)) {
			MejtaCoreAPI.audit().record(AuditEntry.builder(MejtaQuests.ID, "quest.claim")
					.actor(MejtaCoreAPI.actor(player))
					.target(player.getUUID(), playerName)
					.outcome(ok ? AuditOutcome.SUCCESS : AuditOutcome.FAILED)
					.detail("quest", quest.id())
					.detail("cycle", quest.cycle().name())
					.detail("reward", quest.rewardLabel())
					.detail("delivery", deliveredDetail)
					.build());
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
