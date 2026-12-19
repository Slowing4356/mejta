package com.mejta.mejtacorpse.data;

import java.util.Collections;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * Items and/or experience waiting to be handed to a player the next time they join (an offline backup
 * restore, or experience from a corpse emptied while its owner was offline).
 *
 * @param id       backup ID or {@code xp-<corpseId>}; stable so a queued restore is never added twice
 * @param source   {@code backup} or {@code corpse_xp}
 * @param delivered written on disk before the player is given anything, so a crash can lose this delivery but never repeat it
 */
public record PendingRestore(String id, UUID owner, String ownerName, long createdMillis, String source,
		Map<Integer, JsonElement> items, int xpLevel, float xpProgress, int xpTotal, boolean delivered) {
	public PendingRestore {
		items = Collections.unmodifiableMap(new TreeMap<>(items));
		xpLevel = Math.max(0, xpLevel);
		xpProgress = Math.max(0.0f, Math.min(1.0f, xpProgress));
		xpTotal = Math.max(0, xpTotal);
	}

	public boolean hasItems() {
		return !items.isEmpty();
	}

	public boolean hasXp() {
		return xpLevel > 0 || xpProgress > 0.0f || xpTotal > 0;
	}

	public PendingRestore withDelivered(boolean flag) {
		return new PendingRestore(id, owner, ownerName, createdMillis, source, items, xpLevel, xpProgress, xpTotal, flag);
	}

	public JsonObject toJson() {
		JsonObject o = new JsonObject();
		o.addProperty("version", 1);
		o.addProperty("id", id);
		o.addProperty("owner", owner.toString());
		o.addProperty("owner_name", ownerName);
		o.addProperty("created", createdMillis);
		o.addProperty("source", source);
		JsonObject list = new JsonObject();
		items.forEach((slot, item) -> list.add(String.valueOf(slot), item.deepCopy()));
		o.add("items", list);
		if (hasXp()) {
			o.addProperty("xp_level", xpLevel);
			o.addProperty("xp_progress", xpProgress);
			o.addProperty("xp_total", xpTotal);
		}
		if (delivered) {
			o.addProperty("delivered", true);
		}
		return o;
	}

	public static Optional<PendingRestore> fromJson(JsonObject o) {
		try {
			Map<Integer, JsonElement> items = new TreeMap<>();
			if (o.has("items") && o.get("items").isJsonObject()) {
				for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("items").entrySet()) {
					try {
						int slot = Integer.parseInt(e.getKey());
						if (slot >= 0 && slot < SlotLayout.MAX_INVENTORY_SLOTS) {
							items.put(slot, e.getValue().deepCopy());
						}
					} catch (NumberFormatException ignored) {
						// not a slot number: skipped
					}
				}
			}
			int xpLevel = o.has("xp_level") ? o.get("xp_level").getAsInt() : 0;
			float xpProgress = o.has("xp_progress") ? o.get("xp_progress").getAsFloat() : 0.0f;
			int xpTotal = o.has("xp_total") ? o.get("xp_total").getAsInt() : 0;
			return Optional.of(new PendingRestore(o.get("id").getAsString(), UUID.fromString(o.get("owner").getAsString()),
					o.get("owner_name").getAsString(), o.get("created").getAsLong(), o.get("source").getAsString(), items,
					xpLevel, xpProgress, xpTotal, o.has("delivered") && o.get("delivered").getAsBoolean()));
		} catch (RuntimeException e) {
			return Optional.empty();
		}
	}
}
