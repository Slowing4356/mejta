package com.mejta.mejtaquests;

import java.io.IOException;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.time.temporal.IsoFields;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.slf4j.Logger;

import com.google.gson.JsonObject;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.BossEvent;

import com.mejta.mejtacore.api.MejtaCoreAPI;
import com.mejta.mejtacore.api.config.ConfigHandle;
import com.mejta.mejtacore.api.notify.Notification;
import com.mejta.mejtacore.api.notify.Severity;
import com.mejta.mejtacore.api.storage.DataStore;
import com.mejta.mejtaquests.data.QuestDefinition;
import com.mejta.mejtaquests.data.QuestPeriod;
import com.mejta.mejtaquests.data.QuestType;

/**
 * Manages the server-wide co-op weekly Community Goal, persisted at {@code community/current}.
 * Uses {@link DataStore#writeNow} upon completion so the key-all reward and Discord notification can
 * never double-trigger across restarts or crashes.
 */
public final class CommunityGoalService {
	public static final String STORE_KEY = "community/current";
	public static final String BOSSBAR_ID = "mejtaquests:community";
	public static final String NOTIFY_CHANNEL = "mejtaquests.community";

	private static final Pattern WEEK_KEY_PATTERN = Pattern.compile("(\\d{4})-W(\\d{2})");
	private static final LocalDate EPOCH_MONDAY = LocalDate.of(2026, 1, 5);

	public record GoalTemplate(String goalId, String title, QuestType type, String targetFilter, int targetAmount) {
	}

	public record GoalState(
			String weekKey,
			String goalId,
			String title,
			QuestType type,
			String targetFilter,
			int progress,
			int targetAmount,
			boolean completed) {

		public GoalState {
			weekKey = weekKey == null ? "" : weekKey;
			goalId = goalId == null ? "" : goalId;
			title = title == null ? "" : title;
			Objects.requireNonNull(type, "type");
			targetFilter = targetFilter == null ? "any" : targetFilter;
			targetAmount = Math.max(1, targetAmount);
			progress = Math.max(0, Math.min(progress, targetAmount));
		}

		public boolean matchesTarget(String candidateId) {
			if (candidateId == null || candidateId.isBlank()) {
				return false;
			}
			String normalized = candidateId.trim().toLowerCase(Locale.ROOT);
			for (String rawPattern : targetFilter.split(",")) {
				String pattern = rawPattern.trim();
				if (!pattern.isEmpty() && QuestDefinition.matchesPattern(pattern, normalized)) {
					return true;
				}
			}
			return false;
		}

		public float fraction() {
			return Math.max(0.0f, Math.min(1.0f, (float) progress / (float) targetAmount));
		}

		public GoalState withProgress(int nextProgress, boolean nextCompleted) {
			return new GoalState(weekKey, goalId, title, type, targetFilter, nextProgress, targetAmount, nextCompleted);
		}

		public JsonObject toJson() {
			JsonObject obj = new JsonObject();
			obj.addProperty("weekKey", weekKey);
			obj.addProperty("goalId", goalId);
			obj.addProperty("title", title);
			obj.addProperty("type", type.name());
			obj.addProperty("targetFilter", targetFilter);
			obj.addProperty("progress", progress);
			obj.addProperty("targetAmount", targetAmount);
			obj.addProperty("completed", completed);
			return obj;
		}

		public static GoalState fromJson(JsonObject obj) {
			if (obj == null) {
				return null;
			}
			String weekKey = str(obj, "weekKey");
			String goalId = str(obj, "goalId");
			String title = str(obj, "title");
			QuestType type = QuestType.parse(str(obj, "type")).orElse(null);
			String targetFilter = str(obj, "targetFilter");
			int progress = obj.has("progress") && obj.get("progress").isJsonPrimitive() ? obj.get("progress").getAsInt() : 0;
			int targetAmount = obj.has("targetAmount") && obj.get("targetAmount").isJsonPrimitive() ? obj.get("targetAmount").getAsInt() : 1;
			boolean completed = obj.has("completed") && obj.get("completed").isJsonPrimitive() && obj.get("completed").getAsBoolean();
			if (weekKey.isEmpty() || goalId.isEmpty() || type == null) {
				return null;
			}
			return new GoalState(weekKey, goalId, title, type, targetFilter, progress, targetAmount, completed);
		}

		private static String str(JsonObject obj, String key) {
			return obj.has(key) && obj.get(key).isJsonPrimitive() ? obj.get(key).getAsString() : "";
		}
	}

	@FunctionalInterface
	public interface CompletionDispatcher {
		void onComplete(String command, GoalState goal, String crateId, MinecraftServer server);
	}

	public interface BossBarBridge {
		void show(MinecraftServer server, String id, Component title, float progress, BossEvent.BossBarColor color);

		void remove(String id);
	}

	public static final List<GoalTemplate> TEMPLATES = List.of(
			new GoalTemplate(
					"community_mine_ores",
					"Mine 5,000 Ores Together",
					QuestType.MINING,
					"*_ore,minecraft:ancient_debris",
					5000),
			new GoalTemplate(
					"community_cook_meals",
					"Cook 500 Farmer's Delight Meals",
					QuestType.CRAFT_OR_COOK,
					"farmersdelight:*,streams_reflowing:*,minecraft:cooked_*,minecraft:bread,minecraft:pumpkin_pie,minecraft:mushroom_stew,minecraft:rabbit_stew,minecraft:cake",
					500),
			new GoalTemplate(
					"community_explore_biomes",
					"Explore 300 Biomes Together",
					QuestType.BIOME_EXPLORE,
					"any",
					300),
			new GoalTemplate(
					"community_catch_fish",
					"Catch 400 Fish Together",
					QuestType.FISH_CAUGHT,
					"any",
					400),
			new GoalTemplate(
					"community_hunt_mobs",
					"Defeat 2,000 Hostile Mobs Together",
					QuestType.MOB_KILL,
					"minecraft:zombie,minecraft:skeleton,minecraft:creeper,minecraft:spider,minecraft:enderman,minecraft:blaze,minecraft:wither_skeleton,minecraft:drowned,minecraft:husk,minecraft:stray,minecraft:pillager,minecraft:witch",
					2000));

	private final DataStore dataStore;
	private final ConfigHandle config;
	private final Logger log;
	private final Clock clock;
	private final CompletionDispatcher completionDispatcher;
	private final Consumer<Notification> notificationPublisher;
	private final BossBarBridge bossBarBridge;

	private GoalState cachedState;
	private String trackedBiomeWeek = "";
	private final Map<UUID, Set<String>> weeklyVisitedBiomes = new ConcurrentHashMap<>();

	public CommunityGoalService(DataStore dataStore, ConfigHandle config, Logger log) {
		this(dataStore, config, log, Clock.systemUTC(),
				CommunityGoalService::defaultDispatch,
				n -> MejtaCoreAPI.notifications().publish(n),
				new BossBarBridge() {
					@Override
					public void show(MinecraftServer server, String id, Component title, float progress, BossEvent.BossBarColor color) {
						MejtaCoreAPI.bossBars().show(server, id, title, progress, color);
					}

					@Override
					public void remove(String id) {
						MejtaCoreAPI.bossBars().remove(id);
					}
				});
	}

	public CommunityGoalService(
			DataStore dataStore,
			ConfigHandle config,
			Logger log,
			Clock clock,
			CompletionDispatcher completionDispatcher,
			Consumer<Notification> notificationPublisher,
			BossBarBridge bossBarBridge) {
		this.dataStore = Objects.requireNonNull(dataStore, "dataStore");
		this.config = Objects.requireNonNull(config, "config");
		this.log = Objects.requireNonNull(log, "log");
		this.clock = Objects.requireNonNull(clock, "clock");
		this.completionDispatcher = Objects.requireNonNull(completionDispatcher, "completionDispatcher");
		this.notificationPublisher = Objects.requireNonNull(notificationPublisher, "notificationPublisher");
		this.bossBarBridge = Objects.requireNonNull(bossBarBridge, "bossBarBridge");
	}

	public boolean isEnabled() {
		return config.get(QuestSettings.ENABLED) && config.get(QuestSettings.COMMUNITY_ENABLED);
	}

	public boolean isBossBarEnabled() {
		return isEnabled() && config.get(QuestSettings.COMMUNITY_BOSSBAR);
	}

	public String currentWeekKey() {
		return QuestPeriod.weeklyKey(clock.instant());
	}

	/** Selects the weekly community goal template deterministically for {@code weekKey}. */
	public static GoalTemplate templateForWeek(String weekKey) {
		Objects.requireNonNull(weekKey, "weekKey");
		Matcher matcher = WEEK_KEY_PATTERN.matcher(weekKey.trim());
		int index;
		if (matcher.matches()) {
			int weekYear = Integer.parseInt(matcher.group(1));
			int week = Integer.parseInt(matcher.group(2));
			LocalDate monday = LocalDate.of(weekYear, 1, 4)
					.with(IsoFields.WEEK_OF_WEEK_BASED_YEAR, week)
					.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
			long diff = ChronoUnit.WEEKS.between(EPOCH_MONDAY, monday);
			index = Math.floorMod((int) diff, TEMPLATES.size());
		} else {
			index = Math.floorMod(weekKey.hashCode(), TEMPLATES.size());
		}
		return TEMPLATES.get(index);
	}

	/** Returns the current weekly community goal state, initializing or rotating it if the week changed. */
	public synchronized GoalState currentGoal() {
		String weekKey = currentWeekKey();
		if (cachedState == null) {
			cachedState = dataStore.read(STORE_KEY)
					.map(GoalState::fromJson)
					.orElse(null);
		}
		if (cachedState == null || !weekKey.equals(cachedState.weekKey())) {
			GoalTemplate template = templateForWeek(weekKey);
			cachedState = new GoalState(
					weekKey,
					template.goalId(),
					template.title(),
					template.type(),
					template.targetFilter(),
					0,
					template.targetAmount(),
					false);
			dataStore.write(STORE_KEY, cachedState.toJson());
			weeklyVisitedBiomes.clear();
			trackedBiomeWeek = weekKey;
		}
		return cachedState;
	}

	/** Records a unique-per-player-per-week biome visit toward a {@link QuestType#BIOME_EXPLORE} community goal. */
	public synchronized boolean recordBiomeVisit(UUID playerId, String biomeId, MinecraftServer server) {
		if (!isEnabled() || playerId == null || biomeId == null || biomeId.isBlank()) {
			return false;
		}
		GoalState state = currentGoal();
		if (state.completed() || state.type() != QuestType.BIOME_EXPLORE || !state.matchesTarget(biomeId)) {
			return false;
		}
		if (!state.weekKey().equals(trackedBiomeWeek)) {
			weeklyVisitedBiomes.clear();
			trackedBiomeWeek = state.weekKey();
		}
		String normalized = biomeId.trim().toLowerCase(Locale.ROOT);
		Set<String> seen = weeklyVisitedBiomes.computeIfAbsent(playerId, id -> ConcurrentHashMap.newKeySet());
		if (!seen.add(normalized)) {
			return false;
		}
		return recordProgress(QuestType.BIOME_EXPLORE, normalized, 1, server);
	}

	/**
	 * Advances the active weekly community goal if {@code type} and {@code targetId} match.
	 * Returns {@code true} if this call completed the goal for the first time.
	 */
	public synchronized boolean recordProgress(QuestType type, String targetId, int delta, MinecraftServer server) {
		if (!isEnabled() || type == null || delta <= 0 || targetId == null || targetId.isBlank()) {
			return false;
		}
		GoalState state = currentGoal();
		if (state.completed() || state.type() != type || !state.matchesTarget(targetId)) {
			return false;
		}
		int nextProgress = Math.min(state.targetAmount(), state.progress() + delta);
		if (nextProgress == state.progress()) {
			return false;
		}
		boolean completedNow = nextProgress >= state.targetAmount();
		GoalState nextState = state.withProgress(nextProgress, completedNow);
		if (completedNow) {
			try {
				dataStore.writeNow(STORE_KEY, nextState.toJson());
			} catch (IOException e) {
				log.error("Failed to durably persist community goal completion '{}'; reward withheld to prevent duplication",
						state.goalId(), e);
				return false;
			}
			cachedState = nextState;
			triggerCompletionRewards(nextState, server);
			syncBossBar(server);
			return true;
		}
		cachedState = nextState;
		dataStore.write(STORE_KEY, nextState.toJson());
		syncBossBar(server);
		return false;
	}

	/** Formats the configured reward command with {@code {crate}} replaced. */
	public String formattedRewardCommand() {
		String crate = configuredCrate();
		String cmd = config.get(QuestSettings.COMMUNITY_REWARD_COMMAND);
		if (cmd == null) {
			return "";
		}
		String trimmed = cmd.trim();
		while (trimmed.startsWith("/")) {
			trimmed = trimmed.substring(1).trim();
		}
		return trimmed.replace("{crate}", crate);
	}

	public String configuredCrate() {
		String crate = config.get(QuestSettings.COMMUNITY_REWARD_CRATE);
		return crate == null || crate.isBlank() ? "mythic" : crate.trim().toLowerCase(Locale.ROOT);
	}

	public void syncBossBar(MinecraftServer server) {
		if (!isBossBarEnabled() || server == null) {
			bossBarBridge.remove(BOSSBAR_ID);
			return;
		}
		GoalState state = currentGoal();
		Component title = state.completed()
				? Component.literal("Community Goal Complete: ").withStyle(ChatFormatting.GREEN)
						.append(Component.literal(state.title()).withStyle(ChatFormatting.GOLD))
						.append(Component.literal(" (" + state.progress() + "/" + state.targetAmount() + ")").withStyle(ChatFormatting.AQUA))
				: Component.literal("Community Goal: ").withStyle(ChatFormatting.AQUA)
						.append(Component.literal(state.title()).withStyle(ChatFormatting.GOLD))
						.append(Component.literal(" [" + state.progress() + "/" + state.targetAmount() + "]").withStyle(ChatFormatting.WHITE));
		BossEvent.BossBarColor color = state.completed() ? BossEvent.BossBarColor.GREEN : BossEvent.BossBarColor.BLUE;
		bossBarBridge.show(server, BOSSBAR_ID, title, state.fraction(), color);
	}

	public void clearBossBar() {
		bossBarBridge.remove(BOSSBAR_ID);
	}

	public void onConfigReload(MinecraftServer server) {
		syncBossBar(server);
	}

	private void triggerCompletionRewards(GoalState completedGoal, MinecraftServer server) {
		String crateId = configuredCrate();
		String command = formattedRewardCommand();
		completionDispatcher.onComplete(command, completedGoal, crateId, server);
		notificationPublisher.accept(Notification.builder(MejtaQuests.ID, NOTIFY_CHANNEL)
				.severity(Severity.INFO)
				.title("Weekly Community Goal Completed!")
				.message(completedGoal.title() + " (" + completedGoal.progress() + "/" + completedGoal.targetAmount() + ")")
				.field("week", completedGoal.weekKey())
				.field("goal", completedGoal.title())
				.field("reward", crateId)
				.build());
	}

	private static void defaultDispatch(String command, GoalState goal, String crateId, MinecraftServer server) {
		if (server == null) {
			return;
		}
		if (!command.isEmpty()) {
			try {
				server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), command);
			} catch (RuntimeException e) {
				MejtaQuests.log().error("Community goal reward command failed: /{}", command, e);
			}
		}
		server.getPlayerList().broadcastSystemMessage(
				Component.literal("[Quests] ").withStyle(ChatFormatting.GOLD)
						.append(Component.literal("Community Goal Completed! ").withStyle(ChatFormatting.GREEN))
						.append(Component.literal(goal.title()).withStyle(ChatFormatting.AQUA))
						.append(Component.literal(" — everyone receives a ").withStyle(ChatFormatting.GREEN))
						.append(Component.literal(QuestService.prettyName(crateId) + " Key").withStyle(ChatFormatting.YELLOW))
						.append(Component.literal("!").withStyle(ChatFormatting.GREEN)),
				false);
	}
}
