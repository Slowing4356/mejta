package com.mejta.mejtacrates.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import com.mejta.mejtacore.api.storage.DataStore;
import com.mejta.mejtacrates.ClaimService;

class ClaimRecordTest {
	@Test
	void cooldownMathTracksEachTierIndependently() {
		long t0 = 1_700_000_000_000L;
		ClaimRecord empty = ClaimRecord.empty();
		assertTrue(empty.isReady("basic", 168, t0));
		assertEquals(0L, empty.remainingMillis("basic", 168, t0));

		ClaimRecord claimed = empty.withClaimed("BASIC", t0);
		assertEquals(t0, claimed.lastClaimed("basic"));
		assertFalse(claimed.isReady("basic", 168, t0));
		assertTrue(claimed.isReady("plus", 168, t0));

		long expectedFull = 168L * ClaimRecord.MILLIS_PER_HOUR;
		assertEquals(expectedFull, claimed.remainingMillis("basic", 168, t0));
		assertEquals(1000L, claimed.remainingMillis("basic", 168, t0 + expectedFull - 1000L));
		assertEquals(0L, claimed.remainingMillis("basic", 168, t0 + expectedFull));
		assertTrue(claimed.isReady("basic", 168, t0 + expectedFull));
	}

	@Test
	void formatDurationFormatsDaysHoursMinutesAndSeconds() {
		assertEquals("0s", ClaimRecord.formatDuration(0L));
		assertEquals("45s", ClaimRecord.formatDuration(45_000L));
		assertEquals("1m", ClaimRecord.formatDuration(60_000L));
		assertEquals("3d 4h 12m", ClaimRecord.formatDuration(((3L * 24 + 4) * 60 + 12) * 60_000L));
		assertEquals("2h 5m", ClaimRecord.formatDuration((2L * 60 + 5) * 60_000L));
		assertEquals("1d", ClaimRecord.formatDuration(24L * 3_600_000L));
	}

	@Test
	void jsonRoundTripAndMalformedEntries() {
		ClaimRecord original = ClaimRecord.empty()
				.withClaimed("basic", 1_700_000_123_000L)
				.withClaimed("nitro", 1_700_050_000_000L);
		JsonObject serialized = JsonParser.parseString(original.toJson().toString()).getAsJsonObject();
		ClaimRecord read = ClaimRecord.fromJson(serialized);
		assertEquals(original, read);

		// Malformed entries are ignored safely
		JsonObject broken = new JsonObject();
		JsonObject inner = new JsonObject();
		inner.addProperty("basic", "not-a-number");
		inner.addProperty("plus", 12345L);
		inner.addProperty("zero", 0L);
		broken.add("last_claimed", inner);
		ClaimRecord parsed = ClaimRecord.fromJson(broken);
		assertEquals(0L, parsed.lastClaimed("basic"));
		assertEquals(12345L, parsed.lastClaimed("plus"));
		assertEquals(0L, parsed.lastClaimed("zero"));
	}

	@Test
	void claimServicePersistsSynchronouslyBeforeReturningAndRespectsCooldown() throws IOException {
		MemoryStore store = new MemoryStore();
		AtomicLong now = new AtomicLong(1_700_000_000_000L);
		ClaimService service = new ClaimService(store, null, null, LoggerFactory.getLogger(ClaimRecordTest.class), now::get);
		UUID player = UUID.fromString("00000000-0000-4000-8000-000000000042");

		// First claim writes synchronously via writeNow
		Optional<ClaimRecord> first = service.tryMarkClaimed(player, "basic", 24);
		assertTrue(first.isPresent());
		assertEquals(1, store.writeNowCalls);
		assertEquals(now.get(), service.load(player).lastClaimed("basic"));

		// Immediate second attempt is blocked by cooldown
		assertTrue(service.tryMarkClaimed(player, "basic", 24).isEmpty());
		assertEquals(1, store.writeNowCalls);

		// Another tier is still claimable
		assertTrue(service.tryMarkClaimed(player, "plus", 24).isPresent());
		assertEquals(2, store.writeNowCalls);

		// Advance 24 hours: basic is claimable again, but disk failure throws and leaves disk unchanged
		now.addAndGet(24L * ClaimRecord.MILLIS_PER_HOUR);
		store.failWriteNow = true;
		assertThrows(IOException.class, () -> service.tryMarkClaimed(player, "basic", 24));
		assertEquals(1_700_000_000_000L, service.load(player).lastClaimed("basic"));

		// Once disk recovers, claim succeeds
		store.failWriteNow = false;
		assertTrue(service.tryMarkClaimed(player, "basic", 24).isPresent());
		assertEquals(now.get(), service.load(player).lastClaimed("basic"));
	}

	private static final class MemoryStore implements DataStore {
		final Map<String, JsonObject> docs = new TreeMap<>();
		int writeNowCalls;
		boolean failWriteNow;

		@Override
		public Optional<JsonObject> read(String key) {
			return Optional.ofNullable(docs.get(key)).map(JsonObject::deepCopy);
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
		public void writeNow(String key, JsonObject value) throws IOException {
			if (failWriteNow) {
				throw new IOException("simulated disk failure");
			}
			writeNowCalls++;
			write(key, value);
		}

		@Override
		public void delete(String key) {
			docs.remove(key);
		}

		@Override
		public List<String> keys(String folder) {
			return docs.keySet().stream().filter(k -> k.startsWith(folder + "/")).toList();
		}

		@Override
		public CompletableFuture<Void> flush() {
			return CompletableFuture.completedFuture(null);
		}
	}
}
