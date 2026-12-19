package com.mejta.mejtaquests;

import java.io.IOException;
import java.nio.file.Files;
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
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.LoggerFactory;

import com.google.gson.JsonArray;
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

class QuestV11FeaturesTest {

	private static final Clock FIXED_CLOCK = Clock.fixed(Instant.parse("2026-12-18T12:00:00Z"), ZoneOffset.UTC);

	@Test
	void nativeRewardCrateFormatsCommandAndRoundTripsJson() {
		QuestDefinition quest = new QuestDefinition(
				"daily_angler_test",
				"River Angler",
				"Catch 8 fish",
				QuestCycle.DAILY,
				QuestType.FISH_CAUGHT,
				List.of("any"),
				8,
				"minecraft:fishing_rod",
				"2x Daily Crate Keys",
				"",
				"minecraft:cooked_salmon",
				8,
				"daily",
				2);

		assertTrue(quest.hasRewardCrate());
		assertTrue(quest.targetsMejtaCrates());
		assertEquals(Optional.of("daily"), quest.referencedCrateId());
		assertEquals("crates give Steve daily 2", quest.formatRewardCommand("Steve", "uuid-1"));

		QuestDefinition roundTripped = QuestDefinition.fromJson(quest.toJson()).orElseThrow();
		assertEquals(quest, roundTripped);
		assertEquals("daily", roundTripped.rewardCrate());
		assertEquals(2, roundTripped.rewardAmount());
	}

	@Test
	void bootCrateValidationDetectsMissingCratesAndSkipsWhenInactive(@TempDir Path tempDir) throws IOException {
		Path cratesDir = tempDir.resolve("crates");
		Files.createDirectories(cratesDir);
		Files.writeString(cratesDir.resolve("daily.json"), "{}");

		QuestDefinition validNative = new QuestDefinition(
				"q_valid_native", "Valid Native", "Desc", QuestCycle.DAILY, QuestType.MINING,
				List.of("minecraft:stone"), 5, "minecraft:stone", "1x Daily", "", "minecraft:emerald", 1, "daily", 1);
		QuestDefinition missingNative = new QuestDefinition(
				"q_missing_native", "Missing Native", "Desc", QuestCycle.DAILY, QuestType.MINING,
				List.of("minecraft:stone"), 5, "minecraft:stone", "1x Mythic", "", "minecraft:emerald", 1, "mythic_typo", 1);
		QuestDefinition missingLegacyCmd = new QuestDefinition(
				"q_missing_cmd", "Missing Cmd", "Desc", QuestCycle.WEEKLY, QuestType.MINING,
				List.of("minecraft:stone"), 5, "minecraft:stone", "1x Weekly", "crates give {player} weekly_typo 1", "minecraft:diamond", 1);

		JsonArray poolJson = new JsonArray();
		poolJson.add(validNative.toJson());
		poolJson.add(missingNative.toJson());
		poolJson.add(missingLegacyCmd.toJson());

		TestConfig config = new TestConfig(QuestSettings.SPEC);
		config.setRaw(QuestSettings.QUESTS_SECTION, poolJson);

		QuestService activeCratesService = new QuestService(
				new QuestStore(new TestDataStore()), config, LoggerFactory.getLogger("test"),
				FIXED_CLOCK, () -> true, () -> cratesDir, (id, prefix) -> 0);

		List<String> warnings = activeCratesService.validateCrates();
		assertEquals(2, warnings.size(), "Both missing native and command crates should be flagged");
		assertTrue(warnings.stream().anyMatch(w -> w.contains("q_missing_native") && w.contains("mythic_typo")));
		assertTrue(warnings.stream().anyMatch(w -> w.contains("q_missing_cmd") && w.contains("weekly_typo")));
		assertFalse(warnings.stream().anyMatch(w -> w.contains("q_valid_native")));

		// When MejtaCrates is inactive, validation should be a no-op
		QuestService inactiveCratesService = new QuestService(
				new QuestStore(new TestDataStore()), config, LoggerFactory.getLogger("test"),
				FIXED_CLOCK, () -> false, () -> cratesDir, (id, prefix) -> 0);
		assertTrue(inactiveCratesService.validateCrates().isEmpty());
	}

	@Test
	void extraRankSlotsExtendSelectionDeterministicallyAndAllowProgressAndClaim() {
		UUID regularPlayer = UUID.randomUUID();
		UUID vipPlayer = UUID.randomUUID();

		TestConfig config = new TestConfig(QuestSettings.SPEC);
		QuestService service = new QuestService(
				new QuestStore(new TestDataStore()), config, LoggerFactory.getLogger("test"),
				FIXED_CLOCK, () -> true, () -> null,
				(playerId, prefix) -> {
					if (playerId.equals(vipPlayer)) {
						if (QuestService.PERM_DAILY_EXTRA.equals(prefix)) {
							return 2;
						}
						if (QuestService.PERM_WEEKLY_EXTRA.equals(prefix)) {
							return 1;
						}
					}
					return 0;
				});

		List<QuestDefinition> baseDaily = service.activeDailyFor(regularPlayer);
		List<QuestDefinition> vipDaily = service.activeDailyFor(vipPlayer);
		assertEquals(3, baseDaily.size());
		assertEquals(5, vipDaily.size());
		// Deterministic prefix: first baseCount quests must match identically
		assertEquals(baseDaily, vipDaily.subList(0, baseDaily.size()));

		List<QuestDefinition> baseWeekly = service.activeWeeklyFor(regularPlayer);
		List<QuestDefinition> vipWeekly = service.activeWeeklyFor(vipPlayer);
		assertEquals(2, baseWeekly.size());
		assertEquals(3, vipWeekly.size());
		assertEquals(baseWeekly, vipWeekly.subList(0, baseWeekly.size()));

		// VIP can progress and claim bonus slot #4 (index 3), while regularPlayer cannot
		QuestDefinition bonusDaily = vipDaily.get(3);
		assertTrue(service.findActiveFor(regularPlayer, bonusDaily.id()).isEmpty());
		assertTrue(service.findActiveFor(vipPlayer, bonusDaily.id()).isPresent());

		if (bonusDaily.type() == QuestType.BIOME_EXPLORE) {
			for (int i = 0; i < bonusDaily.required(); i++) {
				service.recordBiomeProgress(vipPlayer, "VipUser", "regions_unexplored:b_" + i);
			}
		} else {
			String sample = sampleTargetFor(bonusDaily);
			service.recordCountableProgress(vipPlayer, "VipUser", bonusDaily.type(), sample, bonusDaily.required());
		}

		AtomicInteger delivered = new AtomicInteger();
		assertEquals(QuestService.ClaimOutcome.CLAIMED,
				service.claim(vipPlayer, "VipUser", bonusDaily.id(), (q, id, name, c) -> delivered.incrementAndGet()));
		assertEquals(1, delivered.get());

		assertEquals(QuestService.ClaimOutcome.NOT_ACTIVE,
				service.claim(regularPlayer, "NormalUser", bonusDaily.id(), (q, id, name, c) -> delivered.incrementAndGet()));
		assertEquals(1, delivered.get());
	}

	@Test
	void fishCaughtTrackingCompletesFishingQuest() {
		QuestDefinition fishQuest = new QuestDefinition(
				"daily_fish", "River Angler", "Catch 5 fish", QuestCycle.DAILY, QuestType.FISH_CAUGHT,
				List.of("any"), 5, "minecraft:fishing_rod", "1x Daily Crate Key", "", "minecraft:cooked_salmon", 5, "daily", 1);

		JsonArray poolJson = new JsonArray();
		poolJson.add(fishQuest.toJson());
		TestConfig config = new TestConfig(QuestSettings.SPEC);
		config.setRaw(QuestSettings.QUESTS_SECTION, poolJson);

		QuestService service = new QuestService(
				new QuestStore(new TestDataStore()), config, LoggerFactory.getLogger("test"),
				FIXED_CLOCK, () -> true, () -> null, (id, prefix) -> 0);

		UUID angler = UUID.randomUUID();
		assertTrue(service.recordFishCaughtProgress(angler, "Fisher", 3).isEmpty());
		assertEquals(3, service.playerData(angler, "Fisher").entry(fishQuest).progress());

		List<QuestDefinition> completed = service.recordFishCaughtProgress(angler, "Fisher", 2);
		assertEquals(1, completed.size());
		assertEquals("daily_fish", completed.getFirst().id());
		assertEquals(5, service.playerData(angler, "Fisher").entry(fishQuest).progress());
	}

	@Test
	void moddedQuestPoolMatchesRegionsUnexploredMcwHolidaysAndStreamsReflowing() {
		List<QuestDefinition> defaults = QuestDefaults.defaultPool();

		QuestDefinition ruTimber = defaults.stream().filter(q -> q.id().equals("daily_ru_timber")).findFirst().orElseThrow();
		assertTrue(ruTimber.matchesTarget("regions_unexplored:redwood_log"));
		assertTrue(ruTimber.matchesTarget("regions_unexplored:baobab_log"));
		assertTrue(ruTimber.matchesTarget("regions_unexplored:alpha_oak_log"));
		assertTrue(ruTimber.matchesTarget("regions_unexplored:cypress_log"));
		assertTrue(ruTimber.matchesTarget("minecraft:oak_log"));
		assertFalse(ruTimber.matchesTarget("minecraft:stone"));

		QuestDefinition ruBotanist = defaults.stream().filter(q -> q.id().equals("weekly_ru_botanist")).findFirst().orElseThrow();
		assertTrue(ruBotanist.matchesTarget("regions_unexplored:hibiscus"));
		assertTrue(ruBotanist.matchesTarget("regions_unexplored:redwood_sapling"));
		assertTrue(ruBotanist.matchesTarget("regions_unexplored:maple_leaves"));
		assertFalse(ruBotanist.matchesTarget("minecraft:oak_leaves"));

		QuestDefinition holidays = defaults.stream().filter(q -> q.id().equals("daily_holiday_decorator")).findFirst().orElseThrow();
		assertTrue(holidays.matchesTarget("mcwholidays:christmas_wreath"));
		assertTrue(holidays.matchesTarget("mcwholidays:string_lights"));
		assertTrue(holidays.matchesTarget("minecraft:lantern"));
		assertFalse(holidays.matchesTarget("minecraft:cobblestone"));

		QuestDefinition cook = defaults.stream().filter(q -> q.id().equals("daily_cook_meals")).findFirst().orElseThrow();
		assertTrue(cook.matchesTarget("streams_reflowing:cooked_trout"));
		assertTrue(cook.matchesTarget("farmersdelight:beef_stew"));

		QuestDefinition angler = defaults.stream().filter(q -> q.id().equals("daily_angler")).findFirst().orElseThrow();
		assertEquals(QuestType.FISH_CAUGHT, angler.type());
		assertTrue(angler.matchesTarget(QuestService.FISH_CAUGHT_TARGET));
	}

	private static String sampleTargetFor(QuestDefinition quest) {
		return switch (quest.type()) {
			case MINING -> quest.targets().stream().anyMatch(t -> t.contains("regions_unexplored"))
					? "regions_unexplored:redwood_log"
					: quest.targets().stream().anyMatch(t -> t.contains("diamond"))
							? "minecraft:diamond_ore"
							: quest.targets().stream().anyMatch(t -> t.contains("stone"))
									? "minecraft:stone"
									: "minecraft:iron_ore";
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

	private static final class TestDataStore implements DataStore {
		private final Map<String, JsonObject> files = new HashMap<>();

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
		public void writeNow(String key, JsonObject value) {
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

	private static final class TestConfig implements ConfigHandle {
		private final ConfigSpec spec;
		private final Map<String, Object> values = new HashMap<>();
		private final Map<String, JsonElement> rawValues = new HashMap<>();

		TestConfig(ConfigSpec spec) {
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
