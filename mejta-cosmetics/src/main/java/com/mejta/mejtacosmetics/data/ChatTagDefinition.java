package com.mejta.mejtacosmetics.data;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * Definition of an unlockable chat tag loaded from {@code config/mejta/mejtacosmetics.json} ({@code "tags"} section).
 */
public record ChatTagDefinition(String id, String label, String permission, String description) {
	public ChatTagDefinition {
		id = id == null ? "" : id.trim().toLowerCase(Locale.ROOT);
		label = label == null ? "" : label.trim();
		permission = permission == null ? "" : permission.trim().toLowerCase(Locale.ROOT);
		description = description == null ? "" : description.trim();
	}

	public boolean isValid() {
		return !id.isEmpty() && !label.isEmpty();
	}

	public JsonObject toJson() {
		JsonObject o = new JsonObject();
		o.addProperty("id", id);
		o.addProperty("label", label);
		o.addProperty("permission", permission);
		o.addProperty("description", description);
		return o;
	}

	public static List<ChatTagDefinition> defaultTags() {
		return List.of(
				new ChatTagDefinition("builder", "&#55FF55[Builder]", "mejtacosmetics.tag.builder",
						"Awarded to talented server builders"),
				new ChatTagDefinition("chef", "&#FFAA00[Chef]", "mejtacosmetics.tag.chef",
						"Awarded for culinary mastery"),
				new ChatTagDefinition("explorer", "&#55FFFF[Explorer]", "mejtacosmetics.tag.explorer",
						"Awarded for discovering distant biomes"),
				new ChatTagDefinition("holiday", "<gradient:#FF5555:#55FF55>[Holiday]</gradient>", "mejtacosmetics.tag.holiday",
						"Unlocked during seasonal holiday events"));
	}

	public static JsonElement defaultTagsJson() {
		JsonArray array = new JsonArray();
		for (ChatTagDefinition tag : defaultTags()) {
			array.add(tag.toJson());
		}
		return array;
	}

	/**
	 * Parses configured chat tags from the {@code "tags"} JSON section.
	 * Falls back to {@link #defaultTags()} if {@code raw} is null or contains no valid entries.
	 */
	public static List<ChatTagDefinition> parseTags(JsonElement raw) {
		if (raw == null || !raw.isJsonArray()) {
			return defaultTags();
		}
		Map<String, ChatTagDefinition> parsed = new LinkedHashMap<>();
		for (JsonElement el : raw.getAsJsonArray()) {
			if (!el.isJsonObject()) {
				continue;
			}
			JsonObject obj = el.getAsJsonObject();
			ChatTagDefinition def = new ChatTagDefinition(
					str(obj, "id"),
					str(obj, "label"),
					str(obj, "permission"),
					str(obj, "description"));
			if (def.isValid()) {
				parsed.putIfAbsent(def.id(), def);
			}
		}
		return parsed.isEmpty() ? defaultTags() : List.copyOf(parsed.values());
	}

	private static String str(JsonObject obj, String key) {
		JsonElement el = obj.get(key);
		return el != null && el.isJsonPrimitive() ? el.getAsString() : "";
	}
}
