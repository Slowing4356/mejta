package com.mejta.mejtaqol.cosmetic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import com.mejta.mejtacore.api.storage.DataStore;
import com.mejta.mejtaqol.data.Prefs;

class CosmeticsAndPrefsTest {
	private static DataStore inMemoryStore() {
		Map<String, JsonObject> backing = new HashMap<>();
		return new DataStore() {
			@Override
			public Optional<JsonObject> read(String key) {
				JsonObject obj = backing.get(key);
				return obj == null ? Optional.empty() : Optional.of(obj.deepCopy());
			}

			@Override
			public void write(String key, JsonObject data) {
				backing.put(key, data.deepCopy());
			}

			@Override
			public CompletableFuture<Void> writeDurable(String key, JsonObject data) {
				write(key, data);
				return CompletableFuture.completedFuture(null);
			}

			@Override
			public void writeNow(String key, JsonObject data) {
				write(key, data);
			}

			@Override
			public void delete(String key) {
				backing.remove(key);
			}

			@Override
			public List<String> keys(String folder) {
				String prefix = folder.isEmpty() ? "" : folder + "/";
				return backing.keySet().stream().filter(k -> k.startsWith(prefix)).toList();
			}

			@Override
			public CompletableFuture<Void> flush() {
				return CompletableFuture.completedFuture(null);
			}
		};
	}

	@Test
	void prefsPersistsGlowDeathMsgAndTrailAcrossCacheEviction() {
		DataStore store = inMemoryStore();
		Prefs prefs = new Prefs(store);
		UUID id = UUID.randomUUID();

		assertFalse(prefs.glowEnabled(id));
		assertTrue(prefs.deathMessage(id).isEmpty());
		assertTrue(prefs.trail(id).isEmpty());

		prefs.setGlowEnabled(id, true);
		prefs.setDeathMessage(id, "&c{player} slipped on a banana!");
		prefs.setTrail(id, "cherry");

		prefs.forget(id);
		assertTrue(prefs.glowEnabled(id));
		assertEquals(Optional.of("&c{player} slipped on a banana!"), prefs.deathMessage(id));
		assertEquals(Optional.of("cherry"), prefs.trail(id));

		prefs.setGlowEnabled(id, false);
		prefs.setDeathMessage(id, null);
		prefs.setTrail(id, "");
		prefs.forget(id);
		assertFalse(prefs.glowEnabled(id));
		assertTrue(prefs.deathMessage(id).isEmpty());
		assertTrue(prefs.trail(id).isEmpty());
	}

	@Test
	void renameValidationEnforcesLimitsAndForbiddenChars() {
		assertTrue(RenameCommand.validate("&6Excalibur").isEmpty());
		assertTrue(RenameCommand.validate("a".repeat(48)).isEmpty());
		assertTrue(RenameCommand.validate("&#FFAA00" + "a".repeat(48)).isEmpty());

		assertTrue(RenameCommand.validate("").isPresent());
		assertTrue(RenameCommand.validate("&a&l").isPresent());
		assertTrue(RenameCommand.validate("a".repeat(49)).isPresent());
		assertTrue(RenameCommand.validate("bad\nname").isPresent());
		assertTrue(RenameCommand.validate("\u00A7cred").isPresent());
	}

	@Test
	void deathMsgValidationEnforcesLimitsAndForbiddenChars() {
		assertTrue(DeathMsgCommand.validate("&c{player} met their fate").isEmpty());
		assertTrue(DeathMsgCommand.validate("x".repeat(100)).isEmpty());

		assertTrue(DeathMsgCommand.validate("").isPresent());
		assertTrue(DeathMsgCommand.validate("&6").isPresent());
		assertTrue(DeathMsgCommand.validate("x".repeat(101)).isPresent());
		assertTrue(DeathMsgCommand.validate("line1\nline2").isPresent());
		assertTrue(DeathMsgCommand.validate("\u00A76nope").isPresent());
	}

	@Test
	void trailTypeLookupIsCaseInsensitive() {
		for (String id : List.of("flame", "heart", "spark", "magic", "cherry", "soul", "note")) {
			assertTrue(TrailManager.TrailType.byId(id).isPresent(), id);
			assertTrue(TrailManager.TrailType.byId(id.toUpperCase()).isPresent(), id);
		}
		assertTrue(TrailManager.TrailType.byId("off").isEmpty());
		assertTrue(TrailManager.TrailType.byId("unknown").isEmpty());
		assertTrue(TrailManager.TrailType.byId(null).isEmpty());
	}

	@Test
	void crawlManagerTracksStateCleanly() {
		CrawlManager crawl = new CrawlManager();
		UUID id = UUID.randomUUID();
		assertFalse(crawl.isCrawling(id));
		crawl.onLeave(id);
		crawl.onDeath(id);
		crawl.clear();
		assertFalse(crawl.isCrawling(id));
	}
}
