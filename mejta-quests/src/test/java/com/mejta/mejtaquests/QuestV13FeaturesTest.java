package com.mejta.mejtaquests;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import com.mejta.mejtacore.api.config.ConfigHandle;
import com.mejta.mejtacore.api.config.ConfigSpec;
import com.mejta.mejtacore.api.config.Setting;
import com.mejta.mejtacore.api.storage.DataStore;
import com.mejta.mejtaquests.data.QuestCycle;
import com.mejta.mejtaquests.data.QuestDefinition;
import com.mejta.mejtaquests.data.QuestDifficulty;
import com.mejta.mejtaquests.data.QuestType;

class QuestV13FeaturesTest {
	private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-18T12:00:00Z"), ZoneOffset.UTC);

	@Test
	void allNewQuestTypesCanProgressAndComplete() {
		List<QuestType> types = List.of(QuestType.SMELTING, QuestType.BLOCK_PLACE, QuestType.BREED_TAME,
				QuestType.VILLAGER_TRADE, QuestType.ENCHANT_BREW, QuestType.TRAVEL_DISTANCE, QuestType.BOSS_KILL,
				QuestType.CRATE_OPEN, QuestType.MARKET_SALE);
		JsonArray pool = new JsonArray();
		for (QuestType type : types) {
			QuestDefinition q = new QuestDefinition("q_" + type.name().toLowerCase(), type.displayName(), "desc", QuestCycle.DAILY,
					type, List.of("any"), 2, "minecraft:paper", "Reward", "", "minecraft:diamond", 1, "", 1, QuestDifficulty.EASY);
			pool.add(q.toJson());
			assertEquals(type.name(), QuestDefinition.fromJson(q.toJson()).orElseThrow().type().name());
		}
		TestConfig config = new TestConfig();
		config.set(QuestSettings.DAILY_COUNT, 9);
		config.setRaw(QuestSettings.QUESTS_SECTION, pool);
		QuestService service = new QuestService(new QuestStore(new TestStore()), config, LoggerFactory.getLogger("test"), CLOCK, () -> false);
		UUID player = UUID.randomUUID();
		for (QuestType type : types) {
			String target = switch (type) {
				case CRATE_OPEN -> "minecraft:common";
				case MARKET_SALE -> "minecraft:stone";
				default -> "any";
			};
			assertTrue(service.recordCountableProgress(player, "Tester", type, target, 1).isEmpty());
			assertEquals(1, service.recordCountableProgress(player, "Tester", type, target, 1).size(), type.name());
		}
	}

	@Test
	void chainQuestsUnlockSequentiallyAndCarryFinaleReward() {
		QuestDefinition a = new QuestDefinition("chain_a", "Chain A", "", QuestCycle.CHAIN, QuestType.MINING,
				List.of("minecraft:stone"), 2, "minecraft:stone", "1x Reward", "", "minecraft:emerald", 1, "", 1, QuestDifficulty.EASY);
		QuestDefinition b = new QuestDefinition("chain_b", "Chain B", "", QuestCycle.CHAIN, QuestType.SMELTING,
				List.of("any"), 2, "minecraft:furnace", "1x Reward", "", "minecraft:emerald", 1, "", 1, QuestDifficulty.MEDIUM,
				"chain_a", "", "", "", 1);
		QuestDefinition c = new QuestDefinition("chain_c", "Chain C", "", QuestCycle.CHAIN, QuestType.TRAVEL_DISTANCE,
				List.of("any"), 2, "minecraft:compass", "1x Reward", "", "minecraft:diamond", 1, "", 1, QuestDifficulty.HARD,
				"chain_b", "Finale: 1x Mythic Key", "", "mythic", 1);
		JsonArray pool = new JsonArray();
		pool.add(a.toJson());
		pool.add(b.toJson());
		pool.add(c.toJson());
		TestConfig config = new TestConfig();
		config.setRaw(QuestSettings.QUESTS_SECTION, pool);
		QuestService service = new QuestService(new QuestStore(new TestStore()), config, LoggerFactory.getLogger("test"), CLOCK, () -> false);
		UUID player = UUID.randomUUID();

		assertEquals(List.of("chain_a"), service.activeChainFor(player).stream().map(QuestDefinition::id).toList());
		service.recordCountableProgress(player, "Tester", QuestType.MINING, "minecraft:stone", 2);
		assertEquals(QuestService.ClaimOutcome.CLAIMED,
				service.claim(player, "Tester", "chain_a", (q, id, name, crates) -> {}));

		List<String> afterA = service.activeChainFor(player).stream().map(QuestDefinition::id).toList();
		assertTrue(afterA.contains("chain_a") && afterA.contains("chain_b") && !afterA.contains("chain_c"), afterA.toString());

		service.recordCountableProgress(player, "Tester", QuestType.SMELTING, "any", 2);
		assertEquals(QuestService.ClaimOutcome.CLAIMED,
				service.claim(player, "Tester", "chain_b", (q, id, name, crates) -> {}));
		List<String> afterB = service.activeChainFor(player).stream().map(QuestDefinition::id).toList();
		assertTrue(afterB.contains("chain_b") && afterB.contains("chain_c"), afterB.toString());

		assertTrue(service.formatRewardDisplay(c).contains("Finale: 1x Mythic Key"));
		assertEquals("crates give Tester mythic 1", c.formatFinaleCommand("Tester", "uuid"));
		service.recordCountableProgress(player, "Tester", QuestType.TRAVEL_DISTANCE, "travel", 2);
		assertEquals(QuestService.ClaimOutcome.CLAIMED,
				service.claim(player, "Tester", "chain_c", (q, id, name, crates) -> {}));
		assertFalse(service.activeChainFor(player).stream().anyMatch(q -> q.id().equals("chain_c")
				&& !service.playerData(player, "Tester").chainClaimed("chain_c")));
	}

	@Test
	void communityTemplatesArePlentifulAndPoolSplitIsFair() {
		assertTrue(CommunityGoalService.TEMPLATES.size() >= 20);
		for (CommunityGoalService.EventTemplate t : CommunityGoalService.TEMPLATES) {
			assertFalse(t.title().isBlank());
			assertFalse(t.instructions().isBlank(), t.eventId());
			assertTrue(t.targetAmount() >= 1);
			assertTrue(t.targetAmount() <= 5000, t.eventId() + " target should stay solo-doable");
		}
		UUID a = UUID.randomUUID();
		UUID b = UUID.randomUUID();
		UUID c = UUID.randomUUID();
		Map<UUID, CommunityGoalService.Contribution> contributors = new LinkedHashMap<>();
		contributors.put(a, new CommunityGoalService.Contribution("A", 60));
		contributors.put(b, new CommunityGoalService.Contribution("B", 30));
		contributors.put(c, new CommunityGoalService.Contribution("C", 10));
		Map<UUID, Long> shares = CommunityGoalService.splitPool(contributors, 101);
		assertEquals(101L, shares.values().stream().mapToLong(Long::longValue).sum());
		assertEquals(61L, shares.get(a), "largest remainder goes to the closest fraction");
		assertEquals(30L, shares.get(b));
		assertEquals(10L, shares.get(c));

		// 25% minimum: only contributors at or above a quarter of the total work are eligible.
		Map<UUID, CommunityGoalService.Contribution> mixed = new LinkedHashMap<>();
		mixed.put(a, new CommunityGoalService.Contribution("A", 60));
		mixed.put(b, new CommunityGoalService.Contribution("B", 25));
		mixed.put(c, new CommunityGoalService.Contribution("C", 15));
		Map<UUID, CommunityGoalService.Contribution> eligible = CommunityGoalService.eligibleContributors(mixed, 25);
		assertTrue(eligible.containsKey(a) && eligible.containsKey(b));
		assertFalse(eligible.containsKey(c), "15% is below the 25% minimum");
		Map<UUID, CommunityGoalService.Contribution> allSmall = new LinkedHashMap<>();
		for (int i = 0; i < 5; i++) {
			allSmall.put(UUID.randomUUID(), new CommunityGoalService.Contribution("P" + i, 20));
		}
		assertTrue(CommunityGoalService.eligibleContributors(allSmall, 25).isEmpty(),
				"nobody reaches 25% when five players split evenly");
	}

	@Test
	void plainChatVoteParsingAcceptsNumbersAndCommonPrefixes() {
		assertEquals(1, CommunityGoalService.parseVoteChoice("1", 5));
		assertEquals(5, CommunityGoalService.parseVoteChoice(" 5 ", 5));
		assertEquals(3, CommunityGoalService.parseVoteChoice("vote 3", 5));
		assertEquals(2, CommunityGoalService.parseVoteChoice("V 2", 5));
		assertEquals(4, CommunityGoalService.parseVoteChoice("!4", 5));
		assertEquals(4, CommunityGoalService.parseVoteChoice("#4", 5));
		assertEquals(null, CommunityGoalService.parseVoteChoice("hello", 5));
		assertEquals(null, CommunityGoalService.parseVoteChoice("6", 5));
		assertEquals(null, CommunityGoalService.parseVoteChoice("0", 5));
		assertEquals(null, CommunityGoalService.parseVoteChoice("", 5));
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

	private static final class TestConfig implements ConfigHandle {
		private final Map<String, Object> values = new HashMap<>();
		private final Map<String, JsonElement> raw = new HashMap<>();

		TestConfig() {
			for (Setting<?> s : QuestSettings.SPEC.settings()) {
				values.put(s.key(), s.defaultValue());
			}
			raw.put(QuestSettings.QUESTS_SECTION, com.mejta.mejtaquests.data.QuestDefaults.defaultPoolJson());
		}

		@Override
		public String id() {
			return MejtaQuests.ID;
		}

		@Override
		public ConfigSpec spec() {
			return QuestSettings.SPEC;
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
			return Optional.ofNullable(raw.get(key)).map(JsonElement::deepCopy);
		}

		@Override
		public void setRaw(String key, JsonElement value) {
			raw.put(key, value.deepCopy());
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
			for (Setting<?> s : QuestSettings.SPEC.settings()) {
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
