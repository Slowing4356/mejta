package com.mejta.mejtacore.ranks;

import java.util.Locale;
import java.util.Optional;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import com.mejta.mejtacore.api.rank.Rank;

/**
 * A stored player rank, {@code mejta-data/mejtacore/store/ranks/<uuid>.json}. {@code source} is {@code staff},
 * {@code playtime}, {@code discord}, etc.
 */
public record RankRecord(String rankId, String name, String source, long sinceMillis) {
	public static final String STAFF = "staff";
	public static final String PLAYTIME = "playtime";
	public static final String DISCORD = "discord";

	public RankRecord {
		rankId = rankId == null ? "" : rankId.trim().toLowerCase(Locale.ROOT);
		name = name == null ? "" : name;
		source = (source == null || source.isBlank()) ? STAFF : source;
	}

	public JsonObject toJson() {
		JsonObject json = new JsonObject();
		json.addProperty("rank", rankId);
		json.addProperty("name", name);
		json.addProperty("source", source);
		json.addProperty("since", sinceMillis);
		return json;
	}

	/** Empty if the document has no valid rank ID. */
	public static Optional<RankRecord> fromJson(JsonObject json) {
		if (json == null) {
			return Optional.empty();
		}
		String id = string(json, "rank").trim().toLowerCase(Locale.ROOT);
		if (id.isEmpty() || !Rank.ID_PATTERN.matcher(id).matches()) {
			return Optional.empty();
		}
		JsonElement since = json.get("since");
		long millis = since != null && since.isJsonPrimitive() && since.getAsJsonPrimitive().isNumber() ? since.getAsLong() : 0;
		String source = string(json, "source");
		return Optional.of(new RankRecord(id, string(json, "name"), source.isEmpty() ? STAFF : source, millis));
	}

	/** Maps v1.10 legacy rank IDs ({@code member/bronze/silver/gold}) when they are not defined in the current config. */
	public static String mapLegacyId(String id, String defaultRankId) {
		return switch (id) {
			case "member" -> defaultRankId;
			case "bronze" -> "basic";
			case "silver" -> "plus";
			case "gold" -> "nitro";
			default -> id;
		};
	}

	private static String string(JsonObject json, String key) {
		JsonElement value = json.get(key);
		return value != null && value.isJsonPrimitive() ? value.getAsString() : "";
	}

	/** Whether a player with this record (or none) may still earn the playtime rank: only if nothing is stored yet. */
	public static boolean mayEarn(Optional<RankRecord> record) {
		return record.isEmpty();
	}

	/** Playtime in ticks at which the playtime rank is earned; {@code 0} hours: never. */
	public static long earnTicks(int hours) {
		return hours <= 0 ? Long.MAX_VALUE : hours * 72_000L;
	}
}
