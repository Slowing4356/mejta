package com.mejta.mejtaquests;

import java.io.IOException;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import com.mejta.mejtacore.api.storage.DataStore;
import com.mejta.mejtaquests.data.PlayerQuestData;

/**
 * Persistence wrapper over MejtaCore's {@link DataStore} for per-player quest progress.
 *
 * <p>Progress ticks use queued async writes ({@link #saveAsync}) to stay lightweight during gameplay;
 * reward claims and admin resets use durable synchronous writes ({@link #saveNow}) so rewards can
 * never be double-claimed across crashes or restarts.
 */
public final class QuestStore {
	private static final String PLAYERS_PREFIX = "players";

	private final DataStore dataStore;
	private final Map<UUID, PlayerQuestData> cache = new ConcurrentHashMap<>();

	public QuestStore(DataStore dataStore) {
		this.dataStore = Objects.requireNonNull(dataStore, "dataStore");
	}

	public DataStore raw() {
		return dataStore;
	}

	/** Loads (or retrieves cached) quest data for {@code player}, aligned to the current daily/weekly periods. */
	public PlayerQuestData get(UUID player, String name, String dailyPeriod, String weeklyPeriod) {
		PlayerQuestData loaded = cache.computeIfAbsent(player, id ->
				dataStore.read(DataStore.playerKey(PLAYERS_PREFIX, id))
						.map(obj -> PlayerQuestData.fromJson(obj, name))
						.orElseGet(() -> PlayerQuestData.empty(name, dailyPeriod, weeklyPeriod)));
		PlayerQuestData aligned = loaded.forPeriods(name, dailyPeriod, weeklyPeriod);
		if (aligned != loaded) {
			cache.put(player, aligned);
			dataStore.write(DataStore.playerKey(PLAYERS_PREFIX, player), aligned.toJson());
		}
		return aligned;
	}

	/**
	 * Reads cached or persisted quest data aligned to current periods without writing a new file if absent.
	 */
	public PlayerQuestData peek(UUID player, String dailyPeriod, String weeklyPeriod) {
		PlayerQuestData cached = cache.get(player);
		if (cached == null) {
			cached = dataStore.read(DataStore.playerKey(PLAYERS_PREFIX, player))
					.map(obj -> PlayerQuestData.fromJson(obj, ""))
					.orElse(null);
		}
		if (cached == null) {
			return PlayerQuestData.empty("", dailyPeriod, weeklyPeriod);
		}
		return cached.forPeriods("", dailyPeriod, weeklyPeriod);
	}

	/** Queues an asynchronous write for incremental quest progress. */
	public void saveAsync(UUID player, PlayerQuestData data) {
		cache.put(player, data);
		dataStore.write(DataStore.playerKey(PLAYERS_PREFIX, player), data.toJson());
	}

	/**
	 * Durably writes {@code data} to disk via {@link DataStore#writeNow} before updating the cache.
	 * If writing fails, nothing changes in memory or on disk.
	 */
	public void saveNow(UUID player, PlayerQuestData data) throws IOException {
		dataStore.writeNow(DataStore.playerKey(PLAYERS_PREFIX, player), data.toJson());
		cache.put(player, data);
	}

	/** Clears all daily and weekly progress for {@code player} durably. */
	public void reset(UUID player, String name, String dailyPeriod, String weeklyPeriod) throws IOException {
		PlayerQuestData cleared = PlayerQuestData.empty(name, dailyPeriod, weeklyPeriod);
		saveNow(player, cleared);
	}

	public void evict(UUID player) {
		cache.remove(player);
	}

	public int cachedPlayers() {
		return cache.size();
	}

	public int storedPlayerFiles() {
		return dataStore.keys(PLAYERS_PREFIX).size();
	}
}
