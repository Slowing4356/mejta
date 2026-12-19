package com.mejta.mejtaquests;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import com.mejta.mejtacore.api.config.ConfigHandle;
import com.mejta.mejtacore.api.config.ConfigSpec;
import com.mejta.mejtacore.api.config.Setting;
import com.mejta.mejtacore.api.storage.DataStore;
import com.mejta.mejtaquests.data.QuestCycle;
import com.mejta.mejtaquests.data.QuestDefaults;
import com.mejta.mejtaquests.data.QuestDefinition;
import com.mejta.mejtaquests.data.QuestType;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuestClaimTest {

	@Test
	void claimIsIdempotentAndNeverDoubleClaims() {
		InMemoryDataStore dataStore = new InMemoryDataStore();
		QuestStore store = new QuestStore(dataStore);
		InMemoryConfig config = new InMemoryConfig(QuestSettings.SPEC);
		Clock clock = Clock.fixed(Instant.parse("2026-12-18T12:00:00Z"), ZoneOffset.UTC);
		QuestService service = new QuestService(store, config, LoggerFactory.getLogger("test"), clock, () -> true);

		QuestDefinition quest = service.activeDaily().getFirst();
		UUID playerId = UUID.randomUUID();
		String playerName = "BuilderBob";

		// Not completed yet -> NOT_COMPLETED
		AtomicInteger deliveries = new AtomicInteger();
		assertEquals(QuestService.ClaimOutcome.NOT_COMPLETED,
				service.claim(playerId, playerName, quest.id(), (q, id, name, crates) -> deliveries.incrementAndGet()));
		assertEquals(0, deliveries.get());

		// Complete the quest
		if (quest.type() == QuestType.BIOME_EXPLORE) {
			for (int i = 0; i < quest.required(); i++) {
				service.recordBiomeProgress(playerId, playerName, "regions_unexplored:biome_" + i);
			}
		} else {
			String sampleTarget = sampleMatchingId(quest);
			service.recordCountableProgress(playerId, playerName, quest.type(), sampleTarget, quest.required());
		}

		// First claim succeeds, persists durably via writeNow, and delivers reward exactly once
		AtomicBoolean sawCratesActive = new AtomicBoolean(false);
		assertEquals(QuestService.ClaimOutcome.CLAIMED,
				service.claim(playerId, playerName, quest.id(), (q, id, name, crates) -> {
					deliveries.incrementAndGet();
					sawCratesActive.set(crates);
				}));
		assertEquals(1, deliveries.get());
		assertTrue(sawCratesActive.get());
		assertEquals(1, dataStore.writeNowCount.get(), "Claim must persist durably via writeNow");

		// Second claim MUST be rejected with ALREADY_CLAIMED and never deliver again
		assertEquals(QuestService.ClaimOutcome.ALREADY_CLAIMED,
				service.claim(playerId, playerName, quest.id(), (q, id, name, crates) -> deliveries.incrementAndGet()));
		assertEquals(1, deliveries.get());
		assertEquals(1, dataStore.writeNowCount.get());
	}

	@Test
	void failedWriteNowWithholdsRewardSoNoDuplicationCanOccur() {
		InMemoryDataStore dataStore = new InMemoryDataStore();
		QuestStore store = new QuestStore(dataStore);
		InMemoryConfig config = new InMemoryConfig(QuestSettings.SPEC);
		Clock clock = Clock.fixed(Instant.parse("2026-12-18T12:00:00Z"), ZoneOffset.UTC);
		QuestService service = new QuestService(store, config, LoggerFactory.getLogger("test"), clock, () -> true);

		QuestDefinition quest = service.activeDaily().getFirst();
		UUID playerId = UUID.randomUUID();
		String playerName = "CrashTester";

		if (quest.type() == QuestType.BIOME_EXPLORE) {
			for (int i = 0; i < quest.required(); i++) {
				service.recordBiomeProgress(playerId, playerName, "regions_unexplored:biome_" + i);
			}
		} else {
			service.recordCountableProgress(playerId, playerName, quest.type(), sampleMatchingId(quest), quest.required());
		}

		dataStore.failWriteNow.set(true);
		AtomicInteger deliveries = new AtomicInteger();
		assertEquals(QuestService.ClaimOutcome.SAVE_FAILED,
				service.claim(playerId, playerName, quest.id(), (q, id, name, crates) -> deliveries.incrementAndGet()));
		assertEquals(0, deliveries.get(), "Reward must not be delivered if writeNow failed");
		assertFalse(service.playerData(playerId, playerName).entry(quest).claimed(),
				"Player state must remain unclaimed when writeNow fails");

		// Once disk recovers, player can claim cleanly
		dataStore.failWriteNow.set(false);
		assertEquals(QuestService.ClaimOutcome.CLAIMED,
				service.claim(playerId, playerName, quest.id(), (q, id, name, crates) -> deliveries.incrementAndGet()));
		assertEquals(1, deliveries.get());
	}

	@Test
	void rewardCommandFormattingReplacesAllPlaceholdersAndStripsLeadingSlash() {
		QuestDefinition quest = new QuestDefinition(
				"daily_test",
				"Diamond Fever",
				"Mine diamonds",
				QuestCycle.DAILY,
				QuestType.MINING,
				List.of("minecraft:diamond_ore"),
				6,
				"minecraft:diamond",
				"1x Daily Crate Key",
				"/crates give {player} daily 1",
				"minecraft:diamond",
				3);

		String formatted = quest.formatRewardCommand("Steve", "11111111-2222-3333-4444-555555555555");
		assertEquals("crates give Steve daily 1", formatted);
		assertTrue(quest.targetsMejtaCrates());

		QuestDefinition custom = new QuestDefinition(
				"weekly_custom",
				"Grand Quest",
				"Do stuff",
				QuestCycle.WEEKLY,
				QuestType.MOB_KILL,
				List.of("minecraft:zombie"),
				10,
				"minecraft:iron_sword",
				"Custom Reward",
				"tellraw {player} {\"text\":\"{uuid}:{quest}:{title}\"}",
				"",
				0);
		assertEquals("tellraw Alex {\"text\":\"abc-123:weekly_custom:Grand Quest\"}",
				custom.formatRewardCommand("Alex", "abc-123"));
		assertFalse(custom.targetsMejtaCrates());
		assertFalse(custom.hasFallbackItem());
	}

	@Test
	void inactiveQuestCannotBeClaimedAndResetAllowsFreshProgress() {
		InMemoryDataStore dataStore = new InMemoryDataStore();
		QuestStore store = new QuestStore(dataStore);
		InMemoryConfig config = new InMemoryConfig(QuestSettings.SPEC);
		AtomicReference<Instant> clockInstant = new AtomicReference<>(Instant.parse("2026-12-18T12:00:00Z"));
		Clock mutableClock = new Clock() {
			@Override
			public ZoneOffset getZone() {
				return ZoneOffset.UTC;
			}

			@Override
			public Clock withZone(java.time.ZoneId zone) {
				return this;
			}

			@Override
			public Instant instant() {
				return clockInstant.get();
			}
		};
		QuestService service = new QuestService(store, config, LoggerFactory.getLogger("test"), mutableClock, () -> false);

		UUID playerId = UUID.randomUUID();
		assertEquals(QuestService.ClaimOutcome.NOT_ACTIVE,
				service.claim(playerId, "Alex", "nonexistent_quest", (q, id, name, crates) -> {
				}));

		QuestDefinition quest = service.activeDaily().getFirst();
		if (quest.type() == QuestType.BIOME_EXPLORE) {
			for (int i = 0; i < quest.required(); i++) {
				service.recordBiomeProgress(playerId, "Alex", "regions_unexplored:b_" + i);
			}
		} else {
			service.recordCountableProgress(playerId, "Alex", quest.type(), sampleMatchingId(quest), quest.required());
		}

		assertTrue(service.resetPlayer(playerId, "Alex"));
		assertEquals(0, service.playerData(playerId, "Alex").entry(quest).progress());
	}

	private static String sampleMatchingId(QuestDefinition quest) {
		return switch (quest.type()) {
			case MINING -> {
				if (quest.targets().stream().anyMatch(t -> t.contains("diamond"))) {
					yield "minecraft:deepslate_diamond_ore";
				}
				if (quest.targets().stream().anyMatch(t -> t.contains("stone"))) {
					yield "minecraft:stone";
				}
				if (quest.targets().stream().anyMatch(t -> t.contains("regions_unexplored"))) {
					yield "regions_unexplored:redwood_log";
				}
				yield "minecraft:iron_ore";
			}
			case CRAFT_OR_COOK -> quest.targets().stream().anyMatch(t -> t.contains("mcwholidays"))
					? "mcwholidays:string_lights"
					: "farmersdelight:beef_stew";
			case MOB_KILL -> "minecraft:zombie";
			case BIOME_EXPLORE -> "regions_unexplored:redwoods";
			case FISH_CAUGHT -> QuestService.FISH_CAUGHT_TARGET;
			case SMELTING, BLOCK_PLACE, BREED_TAME, VILLAGER_TRADE, ENCHANT_BREW, TRAVEL_DISTANCE, BOSS_KILL, CRATE_OPEN,
					MARKET_SALE -> "any";
		};
	}

	private static final class InMemoryDataStore implements DataStore {
		private final Map<String, JsonObject> files = new HashMap<>();
		final AtomicInteger writeNowCount = new AtomicInteger();
		final AtomicBoolean failWriteNow = new AtomicBoolean(false);

		@Override
		public Optional<JsonObject> read(String key) {
			JsonObject obj = files.get(key);
			return obj == null ? Optional.empty() : Optional.of(obj.deepCopy());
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
		public void writeNow(String key, JsonObject value) throws IOException {
			if (failWriteNow.get()) {
				throw new IOException("simulated disk failure");
			}
			writeNowCount.incrementAndGet();
			files.put(key, value.deepCopy());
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

	private static final class InMemoryConfig implements ConfigHandle {
		private final ConfigSpec spec;
		private final Map<String, Object> values = new HashMap<>();
		private final Map<String, JsonElement> rawValues = new HashMap<>();

		InMemoryConfig(ConfigSpec spec) {
			this.spec = spec;
			for (Setting<?> s : spec.settings()) {
				values.put(s.key(), s.defaultValue());
			}
			rawValues.put(QuestSettings.QUESTS_SECTION, QuestDefaults.defaultPoolJson());
		}

		@Override
		public String id() {
			return MejtaQuests.ID;
		}

		@Override
		public ConfigSpec spec() {
			return spec;
		}

		@Override
		public Path file() {
			return Path.of("mejtaquests.json");
		}

		@Override
		@SuppressWarnings("unchecked")
		public <T> T get(Setting<T> setting) {
			return (T) values.getOrDefault(setting.key(), setting.defaultValue());
		}

		@Override
		public Optional<JsonElement> raw(String key) {
			JsonElement el = rawValues.get(key);
			return el == null ? Optional.empty() : Optional.of(el.deepCopy());
		}

		@Override
		public void setRaw(String key, JsonElement value) {
			rawValues.put(key, value.deepCopy());
		}

		@Override
		public <T> void set(Setting<T> setting, T value) {
			values.put(setting.key(), value);
		}

		@Override
		public <T> boolean trySet(Setting<T> setting, T value) {
			set(setting, value);
			return true;
		}

		@Override
		public <T> void reset(Setting<T> setting) {
			values.put(setting.key(), setting.defaultValue());
		}

		@Override
		public void resetAll() {
			for (Setting<?> s : spec.settings()) {
				values.put(s.key(), s.defaultValue());
			}
		}

		@Override
		public boolean isDirty() {
			return false;
		}

		@Override
		public void save() {
		}

		@Override
		public void reload() {
		}

		@Override
		public void addChangeListener(Runnable listener) {
		}
	}
}
