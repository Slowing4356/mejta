package com.mejta.mejtacosmetics;

import java.io.IOException;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import com.mejta.mejtacore.api.storage.DataStore;
import com.mejta.mejtacosmetics.data.PlayerCosmeticsData;

/**
 * Persistence wrapper over MejtaCore's {@link DataStore} for {@code players/<uuid>}.
 */
public final class CosmeticsStore {
	private static final String PLAYERS_PREFIX = "players";

	private final DataStore dataStore;
	private final Map<UUID, PlayerCosmeticsData> cache = new ConcurrentHashMap<>();

	public CosmeticsStore(DataStore dataStore) {
		this.dataStore = Objects.requireNonNull(dataStore, "dataStore");
	}

	public DataStore raw() {
		return dataStore;
	}

	public PlayerCosmeticsData get(UUID player) {
		return cache.computeIfAbsent(player, id ->
				dataStore.read(DataStore.playerKey(PLAYERS_PREFIX, id))
						.map(PlayerCosmeticsData::fromJson)
						.orElse(PlayerCosmeticsData.EMPTY));
	}

	public void saveAsync(UUID player, PlayerCosmeticsData data) {
		cache.put(player, data);
		String key = DataStore.playerKey(PLAYERS_PREFIX, player);
		if (data.isEmpty()) {
			dataStore.delete(key);
		} else {
			dataStore.write(key, data.toJson());
		}
	}

	public void saveNow(UUID player, PlayerCosmeticsData data) throws IOException {
		String key = DataStore.playerKey(PLAYERS_PREFIX, player);
		if (data.isEmpty()) {
			cache.remove(player);
			dataStore.delete(key);
		} else {
			dataStore.writeNow(key, data.toJson());
			cache.put(player, data);
		}
	}

	public void evict(UUID player) {
		cache.remove(player);
	}

	public int storedPlayerFiles() {
		return dataStore.keys(PLAYERS_PREFIX).size();
	}
}
