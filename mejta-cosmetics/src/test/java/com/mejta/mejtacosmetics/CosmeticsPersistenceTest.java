package com.mejta.mejtacosmetics;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonObject;

import com.mejta.mejtacore.api.storage.DataStore;
import com.mejta.mejtacosmetics.data.PlayerCosmeticsData;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CosmeticsPersistenceTest {
	@Test
	void playerCosmeticsDataRoundTripsThroughJsonAndNormalizes() {
		PlayerCosmeticsData data = new PlayerCosmeticsData(" Builder ", " FLAME ", " end_rod ", true, " Soul ");
		assertEquals("builder", data.chatTagId());
		assertEquals("flame", data.arrowTrail());
		assertEquals("end_rod", data.elytraTrail());
		assertTrue(data.joinFirework());
		assertEquals("soul", data.deathBurst());
		assertFalse(data.isEmpty());

		PlayerCosmeticsData decoded = PlayerCosmeticsData.fromJson(data.toJson());
		assertEquals(data, decoded);
		assertEquals(PlayerCosmeticsData.EMPTY, PlayerCosmeticsData.fromJson(new JsonObject()));
		assertTrue(PlayerCosmeticsData.EMPTY.isEmpty());
	}

	@Test
	void cosmeticsStorePersistsAndClearsPlayerSelectionsUnderPlayersPrefix() throws IOException {
		InMemoryDataStore raw = new InMemoryDataStore();
		CosmeticsStore store = new CosmeticsStore(raw);
		UUID player = UUID.fromString("00000000-0000-4000-8000-00000000c001");
		String expectedKey = DataStore.playerKey("players", player);

		assertEquals(PlayerCosmeticsData.EMPTY, store.get(player));

		PlayerCosmeticsData saved = new PlayerCosmeticsData("holiday", "heart", "cherry", true, "campfire");
		store.saveNow(player, saved);
		assertTrue(raw.read(expectedKey).isPresent());
		assertEquals(1, store.storedPlayerFiles());

		// Evict cache and reload from DataStore
		store.evict(player);
		assertEquals(saved, store.get(player));

		// Saving empty clears stored document cleanly
		store.saveAsync(player, PlayerCosmeticsData.EMPTY);
		assertTrue(raw.read(expectedKey).isEmpty());
		assertEquals(0, store.storedPlayerFiles());
	}

	private static final class InMemoryDataStore implements DataStore {
		private final Map<String, JsonObject> docs = new HashMap<>();

		@Override
		public Optional<JsonObject> read(String key) {
			JsonObject obj = docs.get(key);
			return Optional.ofNullable(obj == null ? null : obj.deepCopy());
		}

		@Override
		public void write(String key, JsonObject value) {
			docs.put(key, value.deepCopy());
		}

		@Override
		public CompletableFuture<Void> writeDurable(String key, JsonObject value) {
			write(key, value);
			return CompletableFuture.completedFuture(null);
		}

		@Override
		public void writeNow(String key, JsonObject value) {
			write(key, value);
		}

		@Override
		public void delete(String key) {
			docs.remove(key);
		}

		@Override
		public List<String> keys(String folder) {
			String prefix = folder == null || folder.isEmpty() ? "" : folder + "/";
			return docs.keySet().stream()
					.filter(k -> k.startsWith(prefix))
					.sorted()
					.toList();
		}

		@Override
		public CompletableFuture<Void> flush() {
			return CompletableFuture.completedFuture(null);
		}
	}
}
