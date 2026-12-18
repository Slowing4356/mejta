package com.mejta.mejtacrates.data;

import java.util.Collections;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * Per-player record of recurring rank key claims, stored in {@code claims/<uuid>}.
 * Tracks the last claimed timestamp (epoch millis) keyed by crate ID (case-insensitive), so upgrading
 * to a higher rank with a shorter cooldown immediately applies to the existing timer for that crate.
 */
public record ClaimRecord(Map<String, Long> lastClaimedMillis) {
	public static final long MILLIS_PER_HOUR = 3_600_000L;

	public ClaimRecord {
		Map<String, Long> clean = new TreeMap<>();
		if (lastClaimedMillis != null) {
			for (Map.Entry<String, Long> e : lastClaimedMillis.entrySet()) {
				if (e.getKey() != null && !e.getKey().isBlank() && e.getValue() != null && e.getValue() > 0L) {
					clean.put(e.getKey().toLowerCase(Locale.ROOT), e.getValue());
				}
			}
		}
		lastClaimedMillis = Collections.unmodifiableMap(clean);
	}

	public static ClaimRecord empty() {
		return new ClaimRecord(Map.of());
	}

	/** Epoch millis when {@code tier} was last claimed, or {@code 0} if never claimed. */
	public long lastClaimed(String tier) {
		if (tier == null) {
			return 0L;
		}
		return lastClaimedMillis.getOrDefault(tier.toLowerCase(Locale.ROOT), 0L);
	}

	/** Returns a copy with {@code tier}'s last-claimed timestamp updated to {@code millis}. */
	public ClaimRecord withClaimed(String tier, long millis) {
		Map<String, Long> copy = new TreeMap<>(lastClaimedMillis);
		copy.put(tier.toLowerCase(Locale.ROOT), Math.max(1L, millis));
		return new ClaimRecord(copy);
	}

	/**
	 * Milliseconds remaining until {@code tier} can be claimed again, or {@code 0} if ready now.
	 */
	public long remainingMillis(String tier, int cooldownHours, long nowMillis) {
		long last = lastClaimed(tier);
		if (last <= 0L || cooldownHours <= 0) {
			return 0L;
		}
		long nextReady = last + (long) cooldownHours * MILLIS_PER_HOUR;
		return Math.max(0L, nextReady - nowMillis);
	}

	/** Whether {@code tier}'s cooldown has elapsed at {@code nowMillis}. */
	public boolean isReady(String tier, int cooldownHours, long nowMillis) {
		return remainingMillis(tier, cooldownHours, nowMillis) == 0L;
	}

	/** Formats a remaining cooldown cleanly, e.g. {@code 3d 4h 12m}, {@code 2h 5m}, {@code 45s}. */
	public static String formatDuration(long millis) {
		if (millis <= 0L) {
			return "0s";
		}
		long totalSeconds = (millis + 999L) / 1000L;
		if (totalSeconds < 60L) {
			return totalSeconds + "s";
		}
		long totalMinutes = (millis + 59_999L) / 60_000L;
		long days = totalMinutes / (24L * 60L);
		long hours = (totalMinutes % (24L * 60L)) / 60L;
		long minutes = totalMinutes % 60L;
		StringBuilder sb = new StringBuilder();
		if (days > 0) {
			sb.append(days).append('d');
		}
		if (hours > 0) {
			if (!sb.isEmpty()) {
				sb.append(' ');
			}
			sb.append(hours).append('h');
		}
		if (minutes > 0 || sb.isEmpty()) {
			if (!sb.isEmpty()) {
				sb.append(' ');
			}
			sb.append(minutes).append('m');
		}
		return sb.toString();
	}

	public JsonObject toJson() {
		JsonObject o = new JsonObject();
		o.addProperty("version", 1);
		JsonObject map = new JsonObject();
		lastClaimedMillis.forEach(map::addProperty);
		o.add("last_claimed", map);
		return o;
	}

	public static ClaimRecord fromJson(JsonObject o) {
		if (o == null || !o.has("last_claimed") || !o.get("last_claimed").isJsonObject()) {
			return empty();
		}
		Map<String, Long> map = new TreeMap<>();
		for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("last_claimed").entrySet()) {
			try {
				long ts = e.getValue().getAsLong();
				if (ts > 0L) {
					map.put(e.getKey().toLowerCase(Locale.ROOT), ts);
				}
			} catch (RuntimeException ignored) {
				// skip malformed entry
			}
		}
		return new ClaimRecord(map);
	}
}
