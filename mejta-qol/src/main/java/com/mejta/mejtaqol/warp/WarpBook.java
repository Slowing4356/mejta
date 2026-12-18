package com.mejta.mejtaqol.warp;

import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import com.mejta.mejtaqol.location.Location;
import com.mejta.mejtaqol.util.Names;

/** The server's warps, sorted by name. Not thread-safe; used on the server thread. */
public final class WarpBook {
	public static final String DEFAULT_ICON = "minecraft:ender_pearl";
	public static final String DEFAULT_CATEGORY = "general";
	public static final List<String> CATEGORIES = List.of("general", "spawn", "farms", "holidays", "biomes");

	/**
	 * @param icon     item ID shown in the warps menu, e.g. {@code minecraft:ender_pearl}
	 * @param creator  name of who set it, for the menu
	 * @param category warp category ({@code general}, {@code spawn}, {@code farms}, {@code holidays}, {@code biomes})
	 */
	public record Warp(String name, Location location, String icon, String creator, String category) {
		public Warp(String name, Location location, String icon, String creator) {
			this(name, location, icon, creator, DEFAULT_CATEGORY);
		}
	}

	private final Map<String, Warp> warps = new TreeMap<>();

	public Map<String, Warp> all() {
		return Collections.unmodifiableMap(warps);
	}

	public Optional<Warp> get(String name) {
		return Names.normalize(name).map(warps::get);
	}

	public List<Warp> byCategory(String category) {
		if (category == null || category.isBlank() || category.trim().equalsIgnoreCase("all")) {
			return List.copyOf(warps.values());
		}
		Optional<String> normalized = normalizeCategory(category);
		if (normalized.isEmpty()) {
			return List.of();
		}
		String cat = normalized.get();
		return warps.values().stream().filter(w -> w.category().equals(cat)).toList();
	}

	public static Optional<String> normalizeCategory(String raw) {
		if (raw == null || raw.isBlank()) {
			return Optional.empty();
		}
		String normalized = raw.trim().toLowerCase(Locale.ROOT);
		return CATEGORIES.contains(normalized) ? Optional.of(normalized) : Optional.empty();
	}

	/** Creates or replaces a warp with {@link #DEFAULT_CATEGORY}. Returns false for an invalid name. */
	public boolean set(String name, Location location, String icon, String creator) {
		return set(name, location, icon, creator, DEFAULT_CATEGORY);
	}

	/** Creates or replaces a warp. Returns false for an invalid name or unknown category. */
	public boolean set(String name, Location location, String icon, String creator, String category) {
		Optional<String> n = Names.normalize(name);
		if (n.isEmpty()) {
			return false;
		}
		String resolvedCategory;
		if (category == null || category.isBlank()) {
			resolvedCategory = DEFAULT_CATEGORY;
		} else {
			Optional<String> cat = normalizeCategory(category);
			if (cat.isEmpty()) {
				return false;
			}
			resolvedCategory = cat.get();
		}
		warps.put(n.get(), new Warp(
				n.get(),
				location,
				icon == null || icon.isBlank() ? DEFAULT_ICON : icon,
				creator == null ? "" : creator,
				resolvedCategory));
		return true;
	}

	public boolean delete(String name) {
		return Names.normalize(name).map(n -> warps.remove(n) != null).orElse(false);
	}

	public int size() {
		return warps.size();
	}

	public JsonObject toJson() {
		JsonObject o = new JsonObject();
		o.addProperty("version", 1);
		JsonObject list = new JsonObject();
		warps.forEach((name, w) -> {
			JsonObject e = w.location().toJson();
			e.addProperty("icon", w.icon());
			e.addProperty("creator", w.creator());
			e.addProperty("category", w.category());
			list.add(name, e);
		});
		o.add("warps", list);
		return o;
	}

	public static WarpBook fromJson(JsonObject json) {
		WarpBook book = new WarpBook();
		if (json != null && json.has("warps") && json.get("warps").isJsonObject()) {
			for (Map.Entry<String, JsonElement> e : json.getAsJsonObject("warps").entrySet()) {
				Optional<Location> loc = Location.fromJson(e.getValue());
				if (loc.isEmpty()) {
					continue;
				}
				JsonObject o = e.getValue().getAsJsonObject();
				String icon = o.has("icon") && o.get("icon").isJsonPrimitive() ? o.get("icon").getAsString() : DEFAULT_ICON;
				String creator = o.has("creator") && o.get("creator").isJsonPrimitive() ? o.get("creator").getAsString() : "";
				String rawCategory = o.has("category") && o.get("category").isJsonPrimitive() ? o.get("category").getAsString() : DEFAULT_CATEGORY;
				String category = normalizeCategory(rawCategory).orElse(DEFAULT_CATEGORY);
				book.set(e.getKey(), loc.get(), icon, creator, category);
			}
		}
		return book;
	}
}
