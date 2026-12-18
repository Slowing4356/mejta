package com.mejta.mejtacore.api.rank;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import com.mejta.mejtacore.api.chat.TextFormatter;

/**
 * A configurable player rank loaded from {@code config/mejta/mejtacore.json}.
 *
 * <p>Ranks form an inheritance chain via {@link #parent()} (e.g. {@code nitro -> plus -> basic -> free}), carry a
 * custom {@link #prefix()} (supporting {@code &} codes, hex {@code &#RRGGBB}, and gradients), a hex {@link #color()},
 * a tablist sorting {@link #weight()} (higher sorts first), and a list of granted {@link #permissions()} (including
 * numeric permission nodes such as {@code mejtacore.viewdistance.12} or {@code mejtaqol.enderchest.rows.6}).
 *
 * @since API version 9
 */
public record Rank(
		String id,
		String displayName,
		String prefix,
		String color,
		int weight,
		String parent,
		List<String> permissions) {

	/** Valid rank IDs: lowercase letters, digits, {@code _} and {@code -}; max 32 chars. */
	public static final Pattern ID_PATTERN = Pattern.compile("[a-z][a-z0-9_-]{0,31}");

	public Rank {
		Objects.requireNonNull(id, "id");
		id = id.trim().toLowerCase(Locale.ROOT);
		if (!ID_PATTERN.matcher(id).matches()) {
			throw new IllegalArgumentException("Invalid rank id '" + id + "': must match " + ID_PATTERN.pattern());
		}
		displayName = (displayName == null || displayName.isBlank()) ? capitalize(id) : displayName.trim();
		prefix = prefix == null ? "" : prefix;
		color = color == null ? "" : color.trim();
		parent = (parent == null || parent.isBlank()) ? null : parent.trim().toLowerCase(Locale.ROOT);
		if (id.equals(parent)) {
			parent = null;
		}
		List<String> cleaned = new ArrayList<>();
		if (permissions != null) {
			for (String perm : permissions) {
				if (perm != null && !perm.isBlank()) {
					cleaned.add(perm.trim().toLowerCase(Locale.ROOT));
				}
			}
		}
		permissions = List.copyOf(cleaned);
	}

	/** RGB color parsed from {@link #color()}, or {@code -1} if not set or invalid. */
	public int colorRgb() {
		return TextFormatter.parseHexColor(color);
	}

	/** Whether this rank has a valid hex color. */
	public boolean hasColor() {
		return colorRgb() >= 0;
	}

	public JsonObject toJson() {
		JsonObject obj = new JsonObject();
		obj.addProperty("id", id);
		obj.addProperty("display_name", displayName);
		obj.addProperty("prefix", prefix);
		obj.addProperty("color", color);
		obj.addProperty("weight", weight);
		if (parent != null) {
			obj.addProperty("parent", parent);
		}
		JsonArray perms = new JsonArray();
		for (String p : permissions) {
			perms.add(p);
		}
		obj.add("permissions", perms);
		return obj;
	}

	public static Optional<Rank> fromJson(JsonElement element) {
		if (element == null || !element.isJsonObject()) {
			return Optional.empty();
		}
		JsonObject obj = element.getAsJsonObject();
		String id = string(obj, "id");
		if (id.isEmpty() || !ID_PATTERN.matcher(id.toLowerCase(Locale.ROOT)).matches()) {
			return Optional.empty();
		}
		String displayName = string(obj, "display_name");
		if (displayName.isEmpty()) {
			displayName = string(obj, "displayName");
		}
		String prefix = string(obj, "prefix");
		String color = string(obj, "color");
		int weight = integer(obj, "weight", 0);
		String parent = string(obj, "parent");
		List<String> perms = new ArrayList<>();
		JsonElement permsEl = obj.get("permissions");
		if (permsEl != null && permsEl.isJsonArray()) {
			for (JsonElement item : permsEl.getAsJsonArray()) {
				if (item != null && item.isJsonPrimitive() && item.getAsJsonPrimitive().isString()) {
					String p = item.getAsString().trim();
					if (!p.isEmpty()) {
						perms.add(p);
					}
				}
			}
		}
		return Optional.of(new Rank(id, displayName, prefix, color, weight, parent.isEmpty() ? null : parent, perms));
	}

	private static String string(JsonObject obj, String key) {
		JsonElement el = obj.get(key);
		return el != null && el.isJsonPrimitive() && el.getAsJsonPrimitive().isString() ? el.getAsString() : "";
	}

	private static int integer(JsonObject obj, String key, int def) {
		JsonElement el = obj.get(key);
		if (el != null && el.isJsonPrimitive() && el.getAsJsonPrimitive().isNumber()) {
			try {
				return el.getAsInt();
			} catch (NumberFormatException ignored) {
				return def;
			}
		}
		return def;
	}

	private static String capitalize(String s) {
		return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
	}
}
