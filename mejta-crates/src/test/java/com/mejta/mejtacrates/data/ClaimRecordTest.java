package com.mejta.mejtacrates.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import com.mejta.mejtacore.api.config.ConfigData;
import com.mejta.mejtacore.api.storage.DataStore;
import com.mejta.mejtacrates.ClaimService;
import com.mejta.mejtacrates.CrateSettings;

class ClaimRecordTest {
	@Test
	void cooldownMathTracksEachCrateIndependently() {
		long t0 = 1_700_000_000_000L;
		ClaimRecord empty = ClaimRecord.empty();
		assertTrue(empty.isReady("heroic", 96, t0));
		assertEquals(0L, empty.remainingMillis("heroic", 96, t0));

		ClaimRecord claimed = empty.withClaimed("HEROIC", t0);
		assertEquals(t0, claimed.lastClaimed("heroic"));
		assertFalse(claimed.isReady("heroic", 96, t0));
		assertTrue(claimed.isReady("mythic", 96, t0));

		long expectedFull = 96L * ClaimRecord.MILLIS_PER_HOUR;
		assertEquals(expectedFull, claimed.remainingMillis("heroic", 96, t0));
		assertEquals(1000L, claimed.remainingMillis("heroic", 96, t0 + expectedFull - 1000L));
		assertEquals(0L, claimed.remainingMillis("heroic", 96, t0 + expectedFull));
		assertTrue(claimed.isReady("heroic", 96, t0 + expectedFull));
	}

	@Test
	void upgradingRankImmediatelyAppliesShorterCooldownToExistingCrateTimer() {
		long t0 = 1_700_000_000_000L;
		ClaimRecord record = ClaimRecord.empty().withClaimed("heroic", t0);

		// At +50h, VIP (96h cooldown) still has 46h remaining...
		long after50h = t0 + 50L * ClaimRecord.MILLIS_PER_HOUR;
		assertFalse(record.isReady("heroic", 96, after50h));
		assertEquals(46L * ClaimRecord.MILLIS_PER_HOUR, record.remainingMillis("heroic", 96, after50h));

		// ...but after upgrading to VIP+ (48h cooldown), the same heroic timer is immediately ready!
		assertTrue(record.isReady("heroic", 48, after50h));
		assertEquals(0L, record.remainingMillis("heroic", 48, after50h));

		// At +20h, VIP+ has 28h remaining instead of 76h.
		long after20h = t0 + 20L * ClaimRecord.MILLIS_PER_HOUR;
		assertEquals(28L * ClaimRecord.MILLIS_PER_HOUR, record.remainingMillis("heroic", 48, after20h));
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
				.withClaimed("heroic", 1_700_000_123_000L)
				.withClaimed("mythic", 1_700_050_000_000L);
		JsonObject serialized = JsonParser.parseString(original.toJson().toString()).getAsJsonObject();
		ClaimRecord read = ClaimRecord.fromJson(serialized);
		assertEquals(original, read);

		// Malformed entries are ignored safely
		JsonObject broken = new JsonObject();
		JsonObject inner = new JsonObject();
		inner.addProperty("heroic", "not-a-number");
		inner.addProperty("mythic", 12345L);
		inner.addProperty("zero", 0L);
		broken.add("last_claimed", inner);
		ClaimRecord parsed = ClaimRecord.fromJson(broken);
		assertEquals(0L, parsed.lastClaimed("heroic"));
		assertEquals(12345L, parsed.lastClaimed("mythic"));
		assertEquals(0L, parsed.lastClaimed("zero"));
	}

	@Test
	void dynamicClaimsJsonParsingDefaultsAndOverrides() {
		String raw = """
				[
				  { "id": "vip_heroic", "rank": "vip", "crate": "heroic", "amount": 1, "cooldown_hours": 96 },
				  { "id": "vipplus_heroic", "rank": "vipplus", "crate": "heroic", "amount": 1, "cooldown_hours": 48, "physical": true },
				  { "id": "custom_donor", "permission": "myserver.donor.mythic", "crate": "mythic", "amount": 2, "cooldown_hours": 72, "physical": false },
				  { "id": "", "crate": "broken" },
				  { "id": "no_crate" },
				  "not-an-object"
				]
				""";
		JsonElement parsed = JsonParser.parseString(raw);
		List<ClaimTier> tiers = ClaimTier.parseList(parsed);
		assertEquals(3, tiers.size());

		ClaimTier vipHeroic = tiers.get(0);
		assertEquals("vip_heroic", vipHeroic.id());
		assertEquals("vip", vipHeroic.rank());
		assertEquals("mejtacrates.claim.vip_heroic", vipHeroic.permission());
		assertEquals("mejtacrates.claim.vip", vipHeroic.rankPermission());
		assertEquals("heroic", vipHeroic.crate());
		assertEquals(1, vipHeroic.amount());
		assertEquals(96, vipHeroic.cooldownHours());
		assertNull(vipHeroic.physical());
		assertFalse(vipHeroic.effectivePhysical(false));
		assertTrue(vipHeroic.effectivePhysical(true));

		ClaimTier vipPlusHeroic = tiers.get(1);
		assertEquals(Boolean.TRUE, vipPlusHeroic.physical());
		assertTrue(vipPlusHeroic.effectivePhysical(false));

		ClaimTier customDonor = tiers.get(2);
		assertFalse(customDonor.hasRank());
		assertEquals("myserver.donor.mythic", customDonor.permission());
		assertEquals("mejtacrates.claim.custom_donor", customDonor.defaultPermission());
		assertEquals(Boolean.FALSE, customDonor.physical());
		assertFalse(customDonor.effectivePhysical(true));

		// Round-trip through JSON
		JsonArray reserialized = new JsonArray();
		tiers.forEach(t -> reserialized.add(t.toJson()));
		assertEquals(tiers, ClaimTier.parseList(reserialized));
	}

	@Test
	void defaultClaimsJsonProvidesBasicPlusNitro() {
		List<ClaimTier> defaults = ClaimTier.parseList(CrateSettings.defaultClaimsJson());
		assertEquals(3, defaults.size());
		assertEquals("basic", defaults.get(0).id());
		assertEquals(1, defaults.get(0).amount());
		assertEquals("plus", defaults.get(1).id());
		assertEquals(2, defaults.get(1).amount());
		assertEquals("nitro", defaults.get(2).id());
		assertEquals(3, defaults.get(2).amount());
	}

	@Test
	void v1ToV2MigrationRemovesLegacyClaimKeys() {
		Map<String, Object> raw = new HashMap<>();
		raw.put("claim.enabled", true);
		raw.put("claim.physical", false);
		raw.put("claim.basic.crate", "example");
		raw.put("claim.basic.amount", 1);
		raw.put("claim.basic.cooldown_hours", 168);
		raw.put("claim.plus.crate", "example");
		raw.put("claim.plus.amount", 2);
		raw.put("claim.plus.cooldown_hours", 168);
		raw.put("claim.nitro.crate", "example");
		raw.put("claim.nitro.amount", 3);
		raw.put("claim.nitro.cooldown_hours", 168);

		ConfigData data = new MapConfigData(1, raw);
		CrateSettings.SPEC.migrationFrom(1).orElseThrow().migrate(data);

		assertTrue(data.has("claim.enabled"));
		assertTrue(data.has("claim.physical"));
		assertFalse(data.has("claim.basic.crate"));
		assertFalse(data.has("claim.basic.amount"));
		assertFalse(data.has("claim.basic.cooldown_hours"));
		assertFalse(data.has("claim.plus.crate"));
		assertFalse(data.has("claim.plus.amount"));
		assertFalse(data.has("claim.plus.cooldown_hours"));
		assertFalse(data.has("claim.nitro.crate"));
		assertFalse(data.has("claim.nitro.amount"));
		assertFalse(data.has("claim.nitro.cooldown_hours"));
	}

	@Test
	void resolveEffectiveClaimsAppliesPerRankCooldownOverridesAndMultipleCrates() {
		List<ClaimTier> configured = List.of(
				new ClaimTier("vip_heroic", "vip", null, "heroic", 1, 96, null),
				new ClaimTier("vipplus_heroic", "vipplus", null, "heroic", 1, 48, null),
				new ClaimTier("vipplus_mythic", "vipplus", null, "mythic", 1, 96, null),
				new ClaimTier("mvp_heroic", "mvp", null, "heroic", 2, 24, null),
				new ClaimTier("disabled_tier", "vip", null, "vote", 0, 24, null));

		Map<String, Integer> weights = Map.of("free", 0, "vip", 10, "vipplus", 20, "mvp", 30);

		// Free player qualifies for nothing
		List<ClaimTier> freeClaims = ClaimService.resolveEffectiveClaims(
				configured,
				perm -> false,
				rank -> false,
				rank -> weights.getOrDefault(rank, Integer.MIN_VALUE));
		assertTrue(freeClaims.isEmpty());

		// VIP player gets only Heroic every 96h (disabled_tier with amount 0 is skipped)
		List<ClaimTier> vipClaims = ClaimService.resolveEffectiveClaims(
				configured,
				perm -> false,
				rank -> rank.equals("vip"),
				rank -> weights.getOrDefault(rank, Integer.MIN_VALUE));
		assertEquals(1, vipClaims.size());
		assertEquals("vip_heroic", vipClaims.get(0).id());
		assertEquals(96, vipClaims.get(0).cooldownHours());

		// VIP+ player inherits VIP and gets Heroic every 48h (NOT both 96h and 48h!) AND Mythic every 96h
		List<ClaimTier> vipPlusClaims = ClaimService.resolveEffectiveClaims(
				configured,
				perm -> false,
				rank -> rank.equals("vip") || rank.equals("vipplus"),
				rank -> weights.getOrDefault(rank, Integer.MIN_VALUE));
		assertEquals(2, vipPlusClaims.size());
		assertEquals("vipplus_heroic", vipPlusClaims.get(0).id());
		assertEquals("heroic", vipPlusClaims.get(0).crate());
		assertEquals(48, vipPlusClaims.get(0).cooldownHours());
		assertEquals("vipplus_mythic", vipPlusClaims.get(1).id());
		assertEquals("mythic", vipPlusClaims.get(1).crate());
		assertEquals(96, vipPlusClaims.get(1).cooldownHours());

		// MVP player inherits VIP & VIP+ and overrides Heroic to 2x every 24h while keeping Mythic 96h
		List<ClaimTier> mvpClaims = ClaimService.resolveEffectiveClaims(
				configured,
				perm -> false,
				rank -> rank.equals("vip") || rank.equals("vipplus") || rank.equals("mvp"),
				rank -> weights.getOrDefault(rank, Integer.MIN_VALUE));
		assertEquals(2, mvpClaims.size());
		assertEquals("mvp_heroic", mvpClaims.get(0).id());
		assertEquals(2, mvpClaims.get(0).amount());
		assertEquals(24, mvpClaims.get(0).cooldownHours());
		assertEquals("vipplus_mythic", mvpClaims.get(1).id());
	}

	@Test
	void resolveEffectiveClaimsAutoMatchesPermissionsAndTieBreakers() {
		List<ClaimTier> configured = List.of(
				new ClaimTier("donor_heroic_slow", "", null, "heroic", 1, 96, null),
				new ClaimTier("donor_heroic_fast", "", null, "heroic", 1, 48, null),
				new ClaimTier("donor_mythic", "", "custom.mythic.claim", "mythic", 1, 72, null),
				new ClaimTier("vip_vote", "vip", null, "vote", 1, 24, null));

		// Auto-matched mejtacrates.claim.<id>, custom permission node, and mejtacrates.claim.<rank>
		Set<String> perms = Set.of(
				"mejtacrates.claim.donor_heroic_slow",
				"mejtacrates.claim.donor_heroic_fast",
				"custom.mythic.claim",
				"mejtacrates.claim.vip");

		List<ClaimTier> resolved = ClaimService.resolveEffectiveClaims(
				configured,
				perms::contains,
				rank -> false,
				rank -> Integer.MIN_VALUE);

		assertEquals(3, resolved.size());
		// Equal weight & amount -> shorter cooldown wins (48h beats 96h)
		assertEquals("donor_heroic_fast", resolved.get(0).id());
		assertEquals("donor_mythic", resolved.get(1).id());
		assertEquals("vip_vote", resolved.get(2).id());

		// Equal weight -> higher amount wins even if cooldown differs
		List<ClaimTier> amountTieBreak = List.of(
				new ClaimTier("a", "", null, "heroic", 1, 24, null),
				new ClaimTier("b", "", null, "heroic", 3, 48, null));
		List<ClaimTier> best = ClaimService.resolveEffectiveClaims(
				amountTieBreak,
				node -> true,
				rank -> false,
				rank -> Integer.MIN_VALUE);
		assertEquals(1, best.size());
		assertEquals("b", best.get(0).id());
	}

	@Test
	void claimServicePersistsSynchronouslyBeforeReturningAndRespectsCooldown() throws IOException {
		MemoryStore store = new MemoryStore();
		AtomicLong now = new AtomicLong(1_700_000_000_000L);
		ClaimService service = new ClaimService(store, null, null, LoggerFactory.getLogger(ClaimRecordTest.class), now::get);
		UUID player = UUID.fromString("00000000-0000-4000-8000-000000000042");

		// First claim writes synchronously via writeNow
		Optional<ClaimRecord> first = service.tryMarkClaimed(player, "heroic", 24);
		assertTrue(first.isPresent());
		assertEquals(1, store.writeNowCalls);
		assertEquals(now.get(), service.load(player).lastClaimed("heroic"));

		// Immediate second attempt is blocked by cooldown
		assertTrue(service.tryMarkClaimed(player, "heroic", 24).isEmpty());
		assertEquals(1, store.writeNowCalls);

		// Another crate is still claimable
		assertTrue(service.tryMarkClaimed(player, "mythic", 24).isPresent());
		assertEquals(2, store.writeNowCalls);

		// Advance 24 hours: heroic is claimable again, but disk failure throws and leaves disk unchanged
		now.addAndGet(24L * ClaimRecord.MILLIS_PER_HOUR);
		store.failWriteNow = true;
		assertThrows(IOException.class, () -> service.tryMarkClaimed(player, "heroic", 24));
		assertEquals(1_700_000_000_000L, service.load(player).lastClaimed("heroic"));

		// Once disk recovers, claim succeeds
		store.failWriteNow = false;
		assertTrue(service.tryMarkClaimed(player, "heroic", 24).isPresent());
		assertEquals(now.get(), service.load(player).lastClaimed("heroic"));
	}

	private static final class MapConfigData implements ConfigData {
		private final int version;
		private final Map<String, Object> values;

		MapConfigData(int version, Map<String, Object> values) {
			this.version = version;
			this.values = values;
		}

		@Override
		public int version() {
			return version;
		}

		@Override
		public Set<String> keys() {
			return Set.copyOf(values.keySet());
		}

		@Override
		public boolean has(String key) {
			return values.containsKey(key);
		}

		@Override
		public Optional<Object> get(String key) {
			return Optional.ofNullable(values.get(key));
		}

		@Override
		public void set(String key, Object value) {
			values.put(key, value);
		}

		@Override
		public void rename(String from, String to) {
			if (values.containsKey(from)) {
				values.put(to, values.remove(from));
			}
		}

		@Override
		public void remove(String key) {
			values.remove(key);
		}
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
