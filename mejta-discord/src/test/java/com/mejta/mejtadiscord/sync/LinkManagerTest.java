package com.mejta.mejtadiscord.sync;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonObject;

import com.mejta.mejtacore.api.storage.DataStore;

class LinkManagerTest {
	/** In-memory DataStore stub for unit testing persistence & reload without touching disk. */
	static final class MemoryDataStore implements DataStore {
		final Map<String, JsonObject> docs = new ConcurrentHashMap<>();

		@Override
		public Optional<JsonObject> read(String key) {
			JsonObject v = docs.get(key);
			return v == null ? Optional.empty() : Optional.of(v.deepCopy());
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
			return docs.keySet().stream().filter(k -> k.startsWith(prefix)).sorted().toList();
		}

		@Override
		public CompletableFuture<Void> flush() {
			return CompletableFuture.completedFuture(null);
		}
	}

	@Test
	void generatesCompletesPersistsReloadsAndUnlinks() {
		MemoryDataStore backing = new MemoryDataStore();
		LinkStore store = new LinkStore(backing);
		AtomicLong now = new AtomicLong(1_000_000L);
		LinkManager manager = new LinkManager(store, now::get);

		UUID playerUuid = UUID.fromString("11111111-1111-1111-1111-111111111111");
		String code1 = manager.generateCode(playerUuid, "Steve");
		assertEquals(6, code1.length());
		assertTrue(code1.matches("[A-Z0-9]{6}"), code1);

		// Generating a second code invalidates the first one.
		String code2 = manager.generateCode(playerUuid, "Steve");
		assertNotEquals(code1, code2);
		assertFalse(manager.completeLink(code1, "999000111222", "steve_dc").success());

		// Lowercase input works and persists under links/<uuid>.
		LinkManager.LinkResult ok = manager.completeLink(code2.toLowerCase(Locale.ROOT), "999000111222", "steve_dc");
		assertTrue(ok.success(), ok.message());
		assertEquals("Steve", ok.record().mcName());
		assertEquals("999000111222", ok.record().discordId());
		assertTrue(backing.docs.containsKey("links/" + playerUuid));
		assertTrue(manager.isLinked(playerUuid));
		assertEquals(playerUuid, manager.getLinkByDiscord("999000111222").orElseThrow().mcUuid());

		// Code cannot be reused after completion.
		assertFalse(manager.completeLink(code2, "999000111222", "steve_dc").success());

		// Reloading a fresh LinkStore restores bidirectional mappings & synced rank.
		store.updateSyncedRank(playerUuid, "nitro");
		LinkStore reloaded = new LinkStore(backing);
		assertEquals(1, reloaded.loadAll());
		LinkStore.LinkRecord rec = reloaded.byDiscord("999000111222").orElseThrow();
		assertEquals(playerUuid, rec.mcUuid());
		assertEquals("nitro", rec.syncedRankId());

		// Unlinking removes from both maps and backing DataStore.
		Optional<LinkStore.LinkRecord> removed = manager.unlink(playerUuid);
		assertTrue(removed.isPresent());
		assertFalse(manager.isLinked(playerUuid));
		assertTrue(manager.getLinkByDiscord("999000111222").isEmpty());
		assertFalse(backing.docs.containsKey("links/" + playerUuid));
	}

	@Test
	void codesExpireAfterTenMinutesAndPreventDiscordHijacking() {
		MemoryDataStore backing = new MemoryDataStore();
		LinkStore store = new LinkStore(backing);
		AtomicLong now = new AtomicLong(5_000_000L);
		LinkManager manager = new LinkManager(store, now::get);

		UUID p1 = UUID.fromString("22222222-2222-2222-2222-222222222222");
		UUID p2 = UUID.fromString("33333333-3333-3333-3333-333333333333");

		String expiredCode = manager.generateCode(p1, "Alice");
		now.addAndGet(LinkManager.CODE_TTL_MS + 1);
		assertFalse(manager.completeLink(expiredCode, "111222333444", "alice").success(), "expired after 10 minutes");

		// Link Alice successfully.
		String c1 = manager.generateCode(p1, "Alice");
		assertTrue(manager.completeLink(c1, "111222333444", "alice").success());

		// Same Discord ID cannot link to Bob without unlinking Alice first.
		String c2 = manager.generateCode(p2, "Bob");
		LinkManager.LinkResult hijack = manager.completeLink(c2, "111222333444", "alice");
		assertFalse(hijack.success());
		assertTrue(hijack.message().contains("Alice"), hijack.message());
	}

	@Test
	void extractsChatLinkCommandCodesOnly() {
		assertEquals(Optional.of("AB34XY"), LinkManager.extractChatLinkCode("!link ab34xy"));
		assertEquals(Optional.of("XYZ999"), LinkManager.extractChatLinkCode("  !LINK   XYZ999  "));
		assertTrue(LinkManager.extractChatLinkCode("hello !link ABC123").isEmpty());
		assertTrue(LinkManager.extractChatLinkCode("!link").isEmpty());
		assertTrue(LinkManager.extractChatLinkCode("normal chat").isEmpty());
	}
}
