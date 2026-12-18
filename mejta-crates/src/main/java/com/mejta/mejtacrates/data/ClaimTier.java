package com.mejta.mejtacrates.data;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * One configurable recurring key claim entry in {@code config/mejta/mejtacrates.json} ({@code claims: [...]}).
 *
 * <p>A player qualifies for an entry if they have {@link #permission()}, {@code mejtacrates.claim.<id>},
 * {@code mejtacrates.claim.<rank>} (when {@link #rank()} is set), or a MejtaCore rank at least {@link #rank()}.
 * When multiple qualifying entries target the same {@link #crate()}, the highest-rank-weight entry wins (breaking
 * ties by highest {@link #amount()} and then shortest {@link #cooldownHours()}), enabling per-rank cooldown overrides.
 */
public record ClaimTier(
		String id,
		String rank,
		String permission,
		String crate,
		int amount,
		int cooldownHours,
		Boolean physical) {

	public static final String PERMISSION_PREFIX = "mejtacrates.claim.";
	public static final int DEFAULT_COOLDOWN_HOURS = 168;

	public ClaimTier {
		if (id == null || id.isBlank()) {
			throw new IllegalArgumentException("Claim tier id must not be blank");
		}
		id = id.trim().toLowerCase(Locale.ROOT);
		rank = (rank == null || rank.isBlank()) ? "" : rank.trim().toLowerCase(Locale.ROOT);
		permission = (permission == null || permission.isBlank())
				? PERMISSION_PREFIX + id
				: permission.trim().toLowerCase(Locale.ROOT);
		if (crate == null || crate.isBlank()) {
			throw new IllegalArgumentException("Claim tier '" + id + "' crate must not be blank");
		}
		crate = crate.trim().toLowerCase(Locale.ROOT);
		amount = Math.max(0, amount);
		cooldownHours = Math.max(1, cooldownHours);
	}

	/** Default auto-matched permission node for this tier ({@code mejtacrates.claim.<id>}). */
	public String defaultPermission() {
		return PERMISSION_PREFIX + id;
	}

	/** Whether this tier is tied to a MejtaCore rank ID. */
	public boolean hasRank() {
		return !rank.isEmpty();
	}

	/** Auto-matched rank permission node ({@code mejtacrates.claim.<rank>}), or empty string if no rank is set. */
	public String rankPermission() {
		return hasRank() ? PERMISSION_PREFIX + rank : "";
	}

	/** Whether keys from this tier should be delivered as physical items, falling back to {@code defaultPhysical}. */
	public boolean effectivePhysical(boolean defaultPhysical) {
		return physical != null ? physical : defaultPhysical;
	}

	/** Human-friendly label derived from {@link #id()}. */
	public String displayName() {
		String[] parts = id.split("[_-]+");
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
		return sb.isEmpty() ? id : sb.toString();
	}

	public JsonObject toJson() {
		JsonObject obj = new JsonObject();
		obj.addProperty("id", id);
		if (hasRank()) {
			obj.addProperty("rank", rank);
		}
		if (!permission.equals(defaultPermission())) {
			obj.addProperty("permission", permission);
		}
		obj.addProperty("crate", crate);
		obj.addProperty("amount", amount);
		obj.addProperty("cooldown_hours", cooldownHours);
		if (physical != null) {
			obj.addProperty("physical", physical);
		}
		return obj;
	}

	public static Optional<ClaimTier> fromJson(JsonElement element) {
		if (element == null || !element.isJsonObject()) {
			return Optional.empty();
		}
		JsonObject obj = element.getAsJsonObject();
		String id = string(obj, "id");
		String crate = string(obj, "crate");
		if (id.isEmpty() || crate.isEmpty()) {
			return Optional.empty();
		}
		String rank = string(obj, "rank");
		String permission = string(obj, "permission");
		int amount = integer(obj, "amount", 1);
		int cooldownHours = obj.has("cooldown_hours")
				? integer(obj, "cooldown_hours", DEFAULT_COOLDOWN_HOURS)
				: integer(obj, "cooldownHours", DEFAULT_COOLDOWN_HOURS);
		Boolean physical = nullableBoolean(obj, "physical");
		return Optional.of(new ClaimTier(id, rank, permission, crate, amount, cooldownHours, physical));
	}

	/** Parses a JSON array of claim tier objects, deduplicating by {@link #id()} while preserving order. */
	public static List<ClaimTier> parseList(JsonElement element) {
		if (element == null || !element.isJsonArray()) {
			return List.of();
		}
		Map<String, ClaimTier> byId = new LinkedHashMap<>();
		for (JsonElement item : element.getAsJsonArray()) {
			fromJson(item).ifPresent(tier -> byId.putIfAbsent(tier.id(), tier));
		}
		return List.copyOf(new ArrayList<>(byId.values()));
	}

	private static String string(JsonObject obj, String key) {
		JsonElement el = obj.get(key);
		return el != null && el.isJsonPrimitive() && el.getAsJsonPrimitive().isString() ? el.getAsString().trim() : "";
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

	private static Boolean nullableBoolean(JsonObject obj, String key) {
		JsonElement el = obj.get(key);
		if (el != null && el.isJsonPrimitive() && el.getAsJsonPrimitive().isBoolean()) {
			return el.getAsBoolean();
		}
		return null;
	}
}
