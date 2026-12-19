package com.mejta.mejtaeconomy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.google.gson.JsonObject;

import com.mejta.mejtacore.api.config.ConfigHandle;
import com.mejta.mejtacore.api.storage.DataStore;
import com.mejta.mejtacore.config.ConfigManager;

class SocialServiceTest {
	@Test
	void mailAndIgnoreWorkOfflineAndRespectIgnores(@TempDir Path dir) {
		ConfigHandle config = new ConfigManager(dir).open(MejtaEconomy.ID, EconomySettings.SPEC);
		SocialService social = new SocialService(config, new TestStore());
		UUID a = UUID.randomUUID();
		UUID b = UUID.randomUUID();

		assertTrue(social.sendMail(a, "Alice", b, "Bob", "  hello there  ").isEmpty());
		assertEquals(1, social.unreadCount(b));
		assertEquals("hello there", social.inbox(b).getFirst().text());
		assertTrue(social.markRead(b, 1));
		assertEquals(0, social.unreadCount(b));

		assertFalse(social.isIgnoring(b, a));
		assertTrue(social.toggleIgnore(b, a, "Alice"));
		assertTrue(social.isIgnoring(b, a));
		assertTrue(social.sendMail(a, "Alice", b, "Bob", "blocked").isPresent(), "ignored sender cannot mail");
		assertFalse(social.toggleIgnore(b, a, "Alice"));
		assertFalse(social.isIgnoring(b, a));

		assertTrue(social.sendMail(a, "Alice", b, "Bob", "second").isEmpty());
		assertEquals(2, social.inbox(b).size());
		assertTrue(social.deleteMail(b, 1));
		assertEquals(1, social.inbox(b).size());
		assertEquals(1, social.clearMail(b));
		assertTrue(social.inbox(b).isEmpty());
	}

	@Test
	void mailRejectsEmptyAndOverlongMessages(@TempDir Path dir) {
		ConfigHandle config = new ConfigManager(dir).open(MejtaEconomy.ID, EconomySettings.SPEC);
		SocialService social = new SocialService(config, new TestStore());
		UUID a = UUID.randomUUID();
		UUID b = UUID.randomUUID();
		assertTrue(social.sendMail(a, "A", b, "B", "   ").isPresent());
		assertTrue(social.sendMail(a, "A", b, "B", "x".repeat(config.get(EconomySettings.MAIL_MAX_LENGTH) + 1)).isPresent());
		assertTrue(social.inbox(b).isEmpty());
	}

	private static final class TestStore implements DataStore {
		private final Map<String, JsonObject> files = new HashMap<>();

		@Override
		public Optional<JsonObject> read(String key) {
			return Optional.ofNullable(files.get(key)).map(JsonObject::deepCopy);
		}

		@Override
		public void write(String key, JsonObject value) {
			files.put(key, value.deepCopy());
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
			files.remove(key);
		}

		@Override
		public List<String> keys(String folder) {
			String prefix = folder.isEmpty() ? "" : folder + "/";
			return files.keySet().stream().filter(k -> k.startsWith(prefix)).sorted().toList();
		}

		@Override
		public CompletableFuture<Void> flush() {
			return CompletableFuture.completedFuture(null);
		}
	}
}
