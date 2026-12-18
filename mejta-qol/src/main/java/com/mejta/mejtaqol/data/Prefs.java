package com.mejta.mejtaqol.data;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import com.mejta.mejtacore.api.storage.DataStore;

/** Per-player preferences ({@code prefs/<uuid>}): teleport requests, glow, custom death message, particle trail, and claimed playtime milestones. */
public final class Prefs {
	private static final String FOLDER = "prefs";

	private final DataStore store;
	private final Map<UUID, JsonObject> cache = new ConcurrentHashMap<>();

	public Prefs(DataStore store) {
		this.store = store;
	}

	private JsonObject doc(UUID player) {
		return cache.computeIfAbsent(player, id -> store.read(DataStore.playerKey(FOLDER, id)).orElseGet(JsonObject::new));
	}

	public boolean acceptsTeleportRequests(UUID player) {
		JsonObject d = doc(player);
		return !d.has("tpa_enabled") || d.get("tpa_enabled").getAsBoolean();
	}

	public void setAcceptsTeleportRequests(UUID player, boolean accept) {
		JsonObject d = doc(player);
		d.addProperty("tpa_enabled", accept);
		store.write(DataStore.playerKey(FOLDER, player), d);
	}

	public boolean glowEnabled(UUID player) {
		JsonObject d = doc(player);
		return d.has("glow_enabled") && d.get("glow_enabled").getAsBoolean();
	}

	public void setGlowEnabled(UUID player, boolean enabled) {
		JsonObject d = doc(player);
		d.addProperty("glow_enabled", enabled);
		store.write(DataStore.playerKey(FOLDER, player), d);
	}

	public Optional<String> deathMessage(UUID player) {
		JsonObject d = doc(player);
		JsonElement el = d.get("death_message");
		if (el == null || el.isJsonNull()) {
			return Optional.empty();
		}
		String s = el.getAsString();
		return s.isBlank() ? Optional.empty() : Optional.of(s);
	}

	public void setDeathMessage(UUID player, String message) {
		JsonObject d = doc(player);
		if (message == null || message.isBlank()) {
			d.remove("death_message");
		} else {
			d.addProperty("death_message", message);
		}
		store.write(DataStore.playerKey(FOLDER, player), d);
	}

	public Optional<String> trail(UUID player) {
		JsonObject d = doc(player);
		JsonElement el = d.get("trail");
		if (el == null || el.isJsonNull()) {
			return Optional.empty();
		}
		String s = el.getAsString();
		return s.isBlank() ? Optional.empty() : Optional.of(s);
	}

	public void setTrail(UUID player, String trailId) {
		JsonObject d = doc(player);
		if (trailId == null || trailId.isBlank()) {
			d.remove("trail");
		} else {
			d.addProperty("trail", trailId);
		}
		store.write(DataStore.playerKey(FOLDER, player), d);
	}

	public Set<String> claimedMilestones(UUID player) {
		JsonObject d = doc(player);
		JsonElement el = d.get("claimed_milestones");
		if (el == null || !el.isJsonArray()) {
			return Set.of();
		}
		Set<String> ids = new LinkedHashSet<>();
		for (JsonElement item : el.getAsJsonArray()) {
			if (item != null && item.isJsonPrimitive()) {
				String s = item.getAsString().trim();
				if (!s.isEmpty()) {
					ids.add(s);
				}
			}
		}
		return Set.copyOf(ids);
	}

	public boolean hasClaimedMilestone(UUID player, String milestoneId) {
		if (milestoneId == null || milestoneId.isBlank()) {
			return false;
		}
		return claimedMilestones(player).contains(milestoneId.trim());
	}

	public boolean addClaimedMilestone(UUID player, String milestoneId) {
		if (milestoneId == null || milestoneId.isBlank()) {
			return false;
		}
		String clean = milestoneId.trim();
		JsonObject d = doc(player);
		Set<String> ids = new LinkedHashSet<>(claimedMilestones(player));
		if (!ids.add(clean)) {
			return false;
		}
		JsonArray arr = new JsonArray();
		for (String id : ids) {
			arr.add(id);
		}
		d.add("claimed_milestones", arr);
		store.write(DataStore.playerKey(FOLDER, player), d);
		return true;
	}

	public void clearClaimedMilestones(UUID player) {
		JsonObject d = doc(player);
		if (d.remove("claimed_milestones") != null) {
			store.write(DataStore.playerKey(FOLDER, player), d);
		}
	}

	public void forget(UUID player) {
		cache.remove(player);
	}

	public void clear() {
		cache.clear();
	}
}
