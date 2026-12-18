package com.mejta.mejtaquests.data;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * Per-player quest progress for the current daily and weekly periods. Immutable value object
 * persisted to {@code mejta-data/mejtaquests/store/players/<uuid>.json}.
 */
public record PlayerQuestData(
		String name,
		String dailyPeriod,
		Map<String, QuestEntry> daily,
		String weeklyPeriod,
		Map<String, QuestEntry> weekly) {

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

	public PlayerQuestData {
		name = name == null ? "" : name;
		dailyPeriod = dailyPeriod == null ? "" : dailyPeriod;
		daily = daily == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(daily));
		weeklyPeriod = weeklyPeriod == null ? "" : weeklyPeriod;
		weekly = weekly == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(weekly));
	}

	public static PlayerQuestData empty(String name, String dailyPeriod, String weeklyPeriod) {
		return new PlayerQuestData(name, dailyPeriod, Map.of(), weeklyPeriod, Map.of());
	}

	/** Ensures daily and weekly maps match the current periods, resetting stale periods cleanly. */
	public PlayerQuestData forPeriods(String currentName, String currentDaily, String currentWeekly) {
		String resolvedName = currentName != null && !currentName.isEmpty() ? currentName : name;
		boolean dailyMatch = Objects.equals(dailyPeriod, currentDaily);
		boolean weeklyMatch = Objects.equals(weeklyPeriod, currentWeekly);
		if (dailyMatch && weeklyMatch && resolvedName.equals(name)) {
			return this;
		}
		return new PlayerQuestData(
				resolvedName,
				currentDaily,
				dailyMatch ? daily : Map.of(),
				currentWeekly,
				weeklyMatch ? weekly : Map.of());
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

	private Map<String, QuestEntry> mapFor(QuestCycle cycle) {
		return cycle == QuestCycle.DAILY ? daily : weekly;
	}

	private PlayerQuestData withEntry(QuestCycle cycle, String questId, QuestEntry entry) {
		Map<String, QuestEntry> copy = new LinkedHashMap<>(mapFor(cycle));
		copy.put(questId, entry);
		return cycle == QuestCycle.DAILY
				? new PlayerQuestData(name, dailyPeriod, copy, weeklyPeriod, weekly)
				: new PlayerQuestData(name, dailyPeriod, daily, weeklyPeriod, copy);
	}

	public JsonObject toJson() {
		JsonObject obj = new JsonObject();
		obj.addProperty("name", name);
		obj.addProperty("daily_period", dailyPeriod);
		obj.add("daily", encodeMap(daily));
		obj.addProperty("weekly_period", weeklyPeriod);
		obj.add("weekly", encodeMap(weekly));
		return obj;
	}

	public static PlayerQuestData fromJson(JsonObject obj, String fallbackName) {
		if (obj == null) {
			return empty(fallbackName, "", "");
		}
		String name = obj.has("name") && obj.get("name").isJsonPrimitive() ? obj.get("name").getAsString() : fallbackName;
		String dailyPeriod = obj.has("daily_period") && obj.get("daily_period").isJsonPrimitive() ? obj.get("daily_period").getAsString() : "";
		String weeklyPeriod = obj.has("weekly_period") && obj.get("weekly_period").isJsonPrimitive() ? obj.get("weekly_period").getAsString() : "";
		Map<String, QuestEntry> daily = decodeMap(obj.has("daily") && obj.get("daily").isJsonObject() ? obj.getAsJsonObject("daily") : null);
		Map<String, QuestEntry> weekly = decodeMap(obj.has("weekly") && obj.get("weekly").isJsonObject() ? obj.getAsJsonObject("weekly") : null);
		return new PlayerQuestData(name, dailyPeriod, daily, weeklyPeriod, weekly);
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
