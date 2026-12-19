package com.mejta.mejtaquests.data;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * Per-player quest progress, daily streak, and daily reroll state. Immutable value object
 * persisted to {@code mejta-data/mejtaquests/store/players/<uuid>.json}.
 */
public record PlayerQuestData(
		String name,
		String dailyPeriod,
		Map<String, QuestEntry> daily,
		String weeklyPeriod,
		Map<String, QuestEntry> weekly,
		int dailyStreak,
		String lastCompletedDay,
		String rerollDay,
		int rerollsUsed,
		List<String> rerolledIds,
		int extraPoolOffset,
		Map<String, QuestEntry> chain) {

	public record QuestEntry(int progress, boolean claimed, Set<String> visited) {
		public static final QuestEntry EMPTY = new QuestEntry(0, false, Set.of());

		public QuestEntry {
			progress = Math.max(0, progress);
			visited = visited == null || visited.isEmpty() ? Set.of() : Collections.unmodifiableSet(new LinkedHashSet<>(visited));
		}

		public boolean isCompleted(int required) {
			return progress >= required;
		}

		public boolean isClaimable(int required) {
			return !claimed && progress >= required;
		}

		public JsonObject toJson() {
			JsonObject obj = new JsonObject();
			obj.addProperty("progress", progress);
			obj.addProperty("claimed", claimed);
			if (!visited.isEmpty()) {
				JsonArray arr = new JsonArray();
				for (String v : visited) {
					arr.add(v);
				}
				obj.add("visited", arr);
			}
			return obj;
		}

		public static QuestEntry fromJson(JsonObject obj) {
			if (obj == null) {
				return EMPTY;
			}
			int progress = obj.has("progress") && obj.get("progress").isJsonPrimitive() ? obj.get("progress").getAsInt() : 0;
			boolean claimed = obj.has("claimed") && obj.get("claimed").isJsonPrimitive() && obj.get("claimed").getAsBoolean();
			Set<String> visited = new LinkedHashSet<>();
			if (obj.has("visited") && obj.get("visited").isJsonArray()) {
				for (JsonElement el : obj.getAsJsonArray("visited")) {
					if (el.isJsonPrimitive() && el.getAsJsonPrimitive().isString()) {
						visited.add(el.getAsString());
					}
				}
			}
			return new QuestEntry(progress, claimed, visited);
		}
	}

	public record ProgressResult(PlayerQuestData data, int before, int after, boolean changed, boolean justCompleted) {
	}

	public PlayerQuestData(
			String name,
			String dailyPeriod,
			Map<String, QuestEntry> daily,
			String weeklyPeriod,
			Map<String, QuestEntry> weekly) {
		this(name, dailyPeriod, daily, weeklyPeriod, weekly, 0, "", "", 0, List.of(), 0, Map.of());
	}

	public PlayerQuestData(
			String name,
			String dailyPeriod,
			Map<String, QuestEntry> daily,
			String weeklyPeriod,
			Map<String, QuestEntry> weekly,
			int dailyStreak,
			String lastCompletedDay,
			String rerollDay,
			int rerollsUsed,
			List<String> rerolledIds,
			int extraPoolOffset) {
		this(name, dailyPeriod, daily, weeklyPeriod, weekly, dailyStreak, lastCompletedDay, rerollDay, rerollsUsed, rerolledIds,
				extraPoolOffset, Map.of());
	}

	public PlayerQuestData {
		name = name == null ? "" : name;
		dailyPeriod = dailyPeriod == null ? "" : dailyPeriod;
		daily = daily == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(daily));
		weeklyPeriod = weeklyPeriod == null ? "" : weeklyPeriod;
		weekly = weekly == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(weekly));
		dailyStreak = Math.max(0, dailyStreak);
		lastCompletedDay = lastCompletedDay == null ? "" : lastCompletedDay;
		rerollDay = rerollDay == null ? "" : rerollDay;
		rerollsUsed = Math.max(0, rerollsUsed);
		rerolledIds = rerolledIds == null || rerolledIds.isEmpty() ? List.of() : List.copyOf(rerolledIds);
		extraPoolOffset = Math.max(0, extraPoolOffset);
		chain = chain == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(chain));
	}

	public static PlayerQuestData empty(String name, String dailyPeriod, String weeklyPeriod) {
		return new PlayerQuestData(name, dailyPeriod, Map.of(), weeklyPeriod, Map.of(),
				0, "", dailyPeriod == null ? "" : dailyPeriod, 0, List.of(), 0, Map.of());
	}

	/** Whether the chain quest {@code questId} has been claimed by this player. */
	public boolean chainClaimed(String questId) {
		QuestEntry e = chain.get(questId);
		return e != null && e.claimed();
	}

	/** Ensures daily and weekly maps match the current periods, resetting stale periods cleanly while preserving streak. */
	public PlayerQuestData forPeriods(String currentName, String currentDaily, String currentWeekly) {
		String resolvedName = currentName != null && !currentName.isEmpty() ? currentName : name;
		boolean dailyMatch = Objects.equals(dailyPeriod, currentDaily);
		boolean weeklyMatch = Objects.equals(weeklyPeriod, currentWeekly);
		boolean rerollMatch = Objects.equals(rerollDay, currentDaily);
		if (dailyMatch && weeklyMatch && rerollMatch && resolvedName.equals(name)) {
			return this;
		}
		return new PlayerQuestData(
				resolvedName,
				currentDaily,
				dailyMatch ? daily : Map.of(),
				currentWeekly,
				weeklyMatch ? weekly : Map.of(),
				dailyStreak,
				lastCompletedDay,
				currentDaily,
				rerollMatch ? rerollsUsed : 0,
				rerollMatch ? rerolledIds : List.of(),
				rerollMatch ? extraPoolOffset : 0,
				chain);
	}

	public QuestEntry entry(QuestDefinition quest) {
		return mapFor(quest.cycle()).getOrDefault(quest.id(), QuestEntry.EMPTY);
	}

	/** Adds {@code delta} progress to a countable quest (mining, crafting/cooking, mob hunting). */
	public ProgressResult addProgress(QuestDefinition quest, int delta) {
		if (delta <= 0) {
			QuestEntry cur = entry(quest);
			return new ProgressResult(this, cur.progress(), cur.progress(), false, false);
		}
		QuestEntry cur = entry(quest);
		if (cur.claimed() || cur.progress() >= quest.required()) {
			return new ProgressResult(this, cur.progress(), cur.progress(), false, false);
		}
		int next = Math.min(quest.required(), cur.progress() + delta);
		if (next == cur.progress()) {
			return new ProgressResult(this, cur.progress(), next, false, false);
		}
		QuestEntry updatedEntry = new QuestEntry(next, false, cur.visited());
		boolean justCompleted = cur.progress() < quest.required() && next >= quest.required();
		return new ProgressResult(withEntry(quest.cycle(), quest.id(), updatedEntry), cur.progress(), next, true, justCompleted);
	}

	/** Records a unique target visit (e.g. exploring a distinct biome); duplicates do not advance progress. */
	public ProgressResult recordUniqueTarget(QuestDefinition quest, String targetId) {
		QuestEntry cur = entry(quest);
		if (targetId == null || targetId.isBlank() || cur.claimed() || cur.progress() >= quest.required()) {
			return new ProgressResult(this, cur.progress(), cur.progress(), false, false);
		}
		String normalized = targetId.trim().toLowerCase(Locale.ROOT);
		if (cur.visited().contains(normalized)) {
			return new ProgressResult(this, cur.progress(), cur.progress(), false, false);
		}
		Set<String> nextVisited = new LinkedHashSet<>(cur.visited());
		nextVisited.add(normalized);
		int next = Math.min(quest.required(), cur.progress() + 1);
		QuestEntry updatedEntry = new QuestEntry(next, false, nextVisited);
		boolean justCompleted = cur.progress() < quest.required() && next >= quest.required();
		return new ProgressResult(withEntry(quest.cycle(), quest.id(), updatedEntry), cur.progress(), next, true, justCompleted);
	}

	/**
	 * Marks a completed, unclaimed quest as claimed. Returns empty if not completed or already claimed
	 * so rewards can never be claimed twice.
	 */
	public Optional<PlayerQuestData> markClaimed(QuestDefinition quest) {
		QuestEntry cur = entry(quest);
		if (!cur.isClaimable(quest.required())) {
			return Optional.empty();
		}
		QuestEntry claimedEntry = new QuestEntry(cur.progress(), true, cur.visited());
		return Optional.of(withEntry(quest.cycle(), quest.id(), claimedEntry));
	}

	/**
	 * Records completion of all active daily quests for {@code currentDailyDay}, incrementing the streak
	 * if {@code lastCompletedDay} was yesterday, or resetting to 1 otherwise. No-op if already recorded today.
	 */
	public Optional<PlayerQuestData> advanceDailyStreak(String currentDailyDay) {
		if (currentDailyDay == null || currentDailyDay.isBlank() || currentDailyDay.equals(lastCompletedDay)) {
			return Optional.empty();
		}
		int nextStreak = isYesterday(lastCompletedDay, currentDailyDay) ? dailyStreak + 1 : 1;
		return Optional.of(new PlayerQuestData(
				name, dailyPeriod, daily, weeklyPeriod, weekly,
				nextStreak, currentDailyDay,
				rerollDay, rerollsUsed, rerolledIds, extraPoolOffset, chain));
	}

	/** Active streak count for display (0 if neither today nor yesterday was completed). */
	public int effectiveDailyStreak(String currentDailyDay) {
		if (dailyStreak <= 0 || currentDailyDay == null || currentDailyDay.isBlank() || lastCompletedDay.isBlank()) {
			return 0;
		}
		if (currentDailyDay.equals(lastCompletedDay) || isYesterday(lastCompletedDay, currentDailyDay)) {
			return dailyStreak;
		}
		return 0;
	}

	/** Records a daily quest reroll for {@code day}, clearing partial progress on {@code replacedId}. */
	public PlayerQuestData withReroll(String day, String replacedId, int offsetStep) {
		boolean sameDay = Objects.equals(day, rerollDay);
		Map<String, QuestEntry> nextDaily = new LinkedHashMap<>(daily);
		nextDaily.remove(replacedId);
		List<String> nextRerolled = new ArrayList<>(sameDay ? rerolledIds : List.of());
		nextRerolled.add(replacedId);
		int nextUsed = (sameDay ? rerollsUsed : 0) + 1;
		int nextOffset = (sameDay ? extraPoolOffset : 0) + Math.max(1, offsetStep);
		return new PlayerQuestData(
				name, dailyPeriod, nextDaily, weeklyPeriod, weekly,
				dailyStreak, lastCompletedDay,
				day, nextUsed, nextRerolled, nextOffset, chain);
	}

	private static boolean isYesterday(String candidateDay, String today) {
		if (candidateDay == null || candidateDay.isBlank() || today == null || today.isBlank()) {
			return false;
		}
		try {
			LocalDate prev = LocalDate.parse(candidateDay);
			LocalDate cur = LocalDate.parse(today);
			return prev.plusDays(1).equals(cur);
		} catch (DateTimeParseException e) {
			return false;
		}
	}

	private Map<String, QuestEntry> mapFor(QuestCycle cycle) {
		return switch (cycle) {
			case DAILY -> daily;
			case WEEKLY -> weekly;
			case CHAIN -> chain;
		};
	}

	private PlayerQuestData withEntry(QuestCycle cycle, String questId, QuestEntry entry) {
		Map<String, QuestEntry> copy = new LinkedHashMap<>(mapFor(cycle));
		copy.put(questId, entry);
		return switch (cycle) {
			case DAILY -> new PlayerQuestData(name, dailyPeriod, copy, weeklyPeriod, weekly,
					dailyStreak, lastCompletedDay, rerollDay, rerollsUsed, rerolledIds, extraPoolOffset, chain);
			case WEEKLY -> new PlayerQuestData(name, dailyPeriod, daily, weeklyPeriod, copy,
					dailyStreak, lastCompletedDay, rerollDay, rerollsUsed, rerolledIds, extraPoolOffset, chain);
			case CHAIN -> new PlayerQuestData(name, dailyPeriod, daily, weeklyPeriod, weekly,
					dailyStreak, lastCompletedDay, rerollDay, rerollsUsed, rerolledIds, extraPoolOffset, copy);
		};
	}

	public JsonObject toJson() {
		JsonObject obj = new JsonObject();
		obj.addProperty("name", name);
		obj.addProperty("daily_period", dailyPeriod);
		obj.add("daily", encodeMap(daily));
		obj.addProperty("weekly_period", weeklyPeriod);
		obj.add("weekly", encodeMap(weekly));
		obj.addProperty("daily_streak", dailyStreak);
		if (!lastCompletedDay.isEmpty()) {
			obj.addProperty("last_completed_day", lastCompletedDay);
		}
		if (!rerollDay.isEmpty()) {
			obj.addProperty("reroll_day", rerollDay);
		}
		obj.addProperty("rerolls_used", rerollsUsed);
		if (!rerolledIds.isEmpty()) {
			JsonArray arr = new JsonArray();
			for (String id : rerolledIds) {
				arr.add(id);
			}
			obj.add("rerolled_ids", arr);
		}
		obj.addProperty("extra_pool_offset", extraPoolOffset);
		if (!chain.isEmpty()) {
			obj.add("chain", encodeMap(chain));
		}
		return obj;
	}

	public static PlayerQuestData fromJson(JsonObject obj, String fallbackName) {
		if (obj == null) {
			return empty(fallbackName, "", "");
		}
		String name = str(obj, "name", fallbackName);
		String dailyPeriod = str(obj, "daily_period", "");
		String weeklyPeriod = str(obj, "weekly_period", "");
		Map<String, QuestEntry> daily = decodeMap(obj.has("daily") && obj.get("daily").isJsonObject() ? obj.getAsJsonObject("daily") : null);
		Map<String, QuestEntry> weekly = decodeMap(obj.has("weekly") && obj.get("weekly").isJsonObject() ? obj.getAsJsonObject("weekly") : null);
		int dailyStreak = intVal(obj, "daily_streak", intVal(obj, "dailyStreak", 0));
		String lastCompletedDay = str(obj, "last_completed_day", str(obj, "lastCompletedDay", ""));
		String rerollDay = str(obj, "reroll_day", str(obj, "rerollDay", dailyPeriod));
		int rerollsUsed = intVal(obj, "rerolls_used", intVal(obj, "rerollsUsed", 0));
		List<String> rerolledIds = decodeStringList(obj.has("rerolled_ids") ? obj.get("rerolled_ids") : obj.get("rerolledIds"));
		int extraPoolOffset = intVal(obj, "extra_pool_offset", intVal(obj, "extraPoolOffset", rerolledIds.size()));
		Map<String, QuestEntry> chain = decodeMap(obj.has("chain") && obj.get("chain").isJsonObject() ? obj.getAsJsonObject("chain") : null);
		return new PlayerQuestData(
				name, dailyPeriod, daily, weeklyPeriod, weekly,
				dailyStreak, lastCompletedDay, rerollDay, rerollsUsed, rerolledIds, extraPoolOffset, chain);
	}

	private static String str(JsonObject obj, String key, String fallback) {
		return obj.has(key) && obj.get(key).isJsonPrimitive() ? obj.get(key).getAsString() : fallback;
	}

	private static int intVal(JsonObject obj, String key, int fallback) {
		return obj.has(key) && obj.get(key).isJsonPrimitive() && obj.get(key).getAsJsonPrimitive().isNumber()
				? obj.get(key).getAsInt() : fallback;
	}

	private static List<String> decodeStringList(JsonElement el) {
		if (el == null || !el.isJsonArray()) {
			return List.of();
		}
		List<String> out = new ArrayList<>();
		for (JsonElement item : el.getAsJsonArray()) {
			if (item.isJsonPrimitive() && item.getAsJsonPrimitive().isString()) {
				String s = item.getAsString();
				if (!s.isBlank()) {
					out.add(s);
				}
			}
		}
		return out;
	}

	private static JsonObject encodeMap(Map<String, QuestEntry> map) {
		JsonObject obj = new JsonObject();
		for (Map.Entry<String, QuestEntry> e : map.entrySet()) {
			obj.add(e.getKey(), e.getValue().toJson());
		}
		return obj;
	}

	private static Map<String, QuestEntry> decodeMap(JsonObject obj) {
		if (obj == null) {
			return Map.of();
		}
		Map<String, QuestEntry> out = new LinkedHashMap<>();
		for (Map.Entry<String, JsonElement> e : obj.entrySet()) {
			if (e.getValue().isJsonObject()) {
				out.put(e.getKey(), QuestEntry.fromJson(e.getValue().getAsJsonObject()));
			}
		}
		return out;
	}
}
