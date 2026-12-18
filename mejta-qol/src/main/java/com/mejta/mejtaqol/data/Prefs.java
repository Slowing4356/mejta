package com.mejta.mejtaqol.data;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import com.mejta.mejtacore.api.storage.DataStore;

/** Per-player preferences ({@code prefs/<uuid>}): teleport requests, glow, custom death message, and particle trail. */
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

	public void forget(UUID player) {
		cache.remove(player);
	}

	public void clear() {
		cache.clear();
	}
}
