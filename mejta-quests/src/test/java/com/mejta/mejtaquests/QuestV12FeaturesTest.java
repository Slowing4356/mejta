package com.mejta.mejtaquests;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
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
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.LoggerFactory;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.BossEvent;

import com.mejta.mejtacore.api.config.ConfigHandle;
import com.mejta.mejtacore.api.config.ConfigSpec;
import com.mejta.mejtacore.api.config.Setting;
import com.mejta.mejtacore.api.notify.Notification;
import com.mejta.mejtacore.api.notify.Severity;
import com.mejta.mejtacore.api.storage.DataStore;
import com.mejta.mejtacore.config.ConfigManager;
import com.mejta.mejtaquests.data.PlayerQuestData;
import com.mejta.mejtaquests.data.QuestCycle;
import com.mejta.mejtaquests.data.QuestDefaults;
import com.mejta.mejtaquests.data.QuestDefinition;
import com.mejta.mejtaquests.data.QuestDifficulty;
import com.mejta.mejtaquests.data.QuestPeriod;
import com.mejta.mejtaquests.data.QuestType;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuestV12FeaturesTest {

	@Test
	void difficultyTierMapsBlankCrateToConfiguredCrateAndInfersOldConfigs() {
		TestConfig config = new TestConfig(QuestSettings.SPEC);
		assertEquals("common", config.get(QuestSettings.REWARD_EASY_CRATE));
		assertEquals("adventurer", config.get(QuestSettings.REWARD_MEDIUM_CRATE));
		assertEquals("explorer", config.get(QuestSettings.REWARD_HARD_CRATE));
		assertEquals("explorer", config.get(QuestSettings.STREAK_DAY3_CRATE));
		assertEquals("mythic", config.get(QuestSettings.STREAK_DAY7_CRATE));
		assertEquals("heroic", config.get(QuestSettings.COMMUNITY_REWARD_CRATE));
		assertEquals(500, config.get(QuestSettings.COMMUNITY_MONEY_POOL));
		assertEquals(5, config.get(QuestSettings.COMMUNITY_VOTE_MINUTES));
		assertEquals(40, config.get(QuestSettings.COMMUNITY_EVENT_MINUTES));
		assertEquals(25, config.get(QuestSettings.COMMUNITY_MIN_CONTRIBUTION_PERCENT));

		QuestService service = new QuestService(
				new QuestStore(new TestDataStore()),
				config,
				LoggerFactory.getLogger("test"),
				Clock.fixed(Instant.parse("2026-12-18T12:00:00Z"), ZoneOffset.UTC),
				() -> true);

		QuestDefinition easy = new QuestDefinition(
				"q_easy", "Easy Quest", "Desc", QuestCycle.DAILY, QuestType.MINING,
				List.of("minecraft:stone"), 5, "minecraft:stone", "", "", "minecraft:emerald", 1, "", 1, QuestDifficulty.EASY);
		QuestDefinition medium = new QuestDefinition(
				"q_med", "Med Quest", "Desc", QuestCycle.DAILY, QuestType.MINING,
				List.of("minecraft:iron_ore"), 20, "minecraft:iron_ore", "", "", "minecraft:diamond", 1, "", 1, QuestDifficulty.MEDIUM);
		QuestDefinition hard = new QuestDefinition(
				"q_hard", "Hard Quest", "Desc", QuestCycle.WEEKLY, QuestType.MOB_KILL,
				List.of("minecraft:blaze"), 50, "minecraft:blaze_rod", "", "", "minecraft:diamond", 4, "", 2, QuestDifficulty.HARD);
		QuestDefinition explicit = new QuestDefinition(
				"q_custom", "Explicit Crate", "Desc", QuestCycle.DAILY, QuestType.MINING,
				List.of("minecraft:stone"), 5, "minecraft:stone", "", "", "minecraft:emerald", 1, "seasonal", 1, QuestDifficulty.EASY);

		assertEquals(Optional.of("common"), service.resolveCrateId(easy));
		assertEquals("crates give Steve common 1", service.resolveRewardCommand(easy, "Steve", "u-1"));
		assertEquals(Optional.of("adventurer"), service.resolveCrateId(medium));
		assertEquals("crates give Steve adventurer 1", service.resolveRewardCommand(medium, "Steve", "u-1"));
		assertEquals(Optional.of("explorer"), service.resolveCrateId(hard));
		assertEquals("crates give Steve explorer 2", service.resolveRewardCommand(hard, "Steve", "u-1"));
		assertEquals(Optional.of("seasonal"), service.resolveCrateId(explicit));
		assertEquals("crates give Steve seasonal 1", service.resolveRewardCommand(explicit, "Steve", "u-1"));

		// Legacy JSON without "difficulty" infers difficulty cleanly and round-trips
		JsonObject legacyJson = new JsonObject();
		legacyJson.addProperty("id", "legacy_weekly");
		legacyJson.addProperty("title", "Legacy Weekly");
		legacyJson.addProperty("cycle", "WEEKLY");
		legacyJson.addProperty("type", "MINING");
		legacyJson.addProperty("target", "minecraft:diamond_ore");
		legacyJson.addProperty("required", 60);

		QuestDefinition parsed = QuestDefinition.fromJson(legacyJson).orElseThrow();
		assertEquals(QuestDifficulty.HARD, parsed.difficulty());
		assertEquals(Optional.of("explorer"), service.resolveCrateId(parsed));
		assertEquals(parsed, QuestDefinition.fromJson(parsed.toJson()).orElseThrow());
	}

	@Test
	void configMigratesV1TierCratesToV2DefaultsWhilePreservingCustomOverrides(@TempDir Path tempDir) throws IOException {
		assertEquals(3, QuestSettings.SPEC.version());

		Path defaultDir = tempDir.resolve("defaults");
		Files.createDirectories(defaultDir);
		JsonObject v1Defaults = new JsonObject();
		v1Defaults.addProperty(ConfigSpec.VERSION_KEY, 1);
		v1Defaults.addProperty("reward.easy_crate", "explorer");
		v1Defaults.addProperty("reward.medium_crate", "heroic");
		v1Defaults.addProperty("reward.hard_crate", "mythic");
		v1Defaults.addProperty("streak.day3_crate", "explorer");
		v1Defaults.addProperty("streak.day7_crate", "mythic");
		v1Defaults.addProperty("community.reward_crate", "mythic");
		Files.writeString(defaultDir.resolve(MejtaQuests.ID + ".json"), v1Defaults.toString());

		ConfigHandle migratedDefaults = new ConfigManager(defaultDir).open(MejtaQuests.ID, QuestSettings.SPEC);
		assertEquals("common", migratedDefaults.get(QuestSettings.REWARD_EASY_CRATE));
		assertEquals("adventurer", migratedDefaults.get(QuestSettings.REWARD_MEDIUM_CRATE));
		assertEquals("explorer", migratedDefaults.get(QuestSettings.REWARD_HARD_CRATE));
		assertEquals("explorer", migratedDefaults.get(QuestSettings.STREAK_DAY3_CRATE));
		assertEquals("mythic", migratedDefaults.get(QuestSettings.STREAK_DAY7_CRATE));
		assertEquals("heroic", migratedDefaults.get(QuestSettings.COMMUNITY_REWARD_CRATE));
		assertEquals(500, migratedDefaults.get(QuestSettings.COMMUNITY_MONEY_POOL));
		assertTrue(Files.readString(defaultDir.resolve(MejtaQuests.ID + ".json")).contains("\"config_version\": 3"));

		Path customDir = tempDir.resolve("custom");
		Files.createDirectories(customDir);
		JsonObject v1Custom = new JsonObject();
		v1Custom.addProperty(ConfigSpec.VERSION_KEY, 1);
		v1Custom.addProperty("reward.easy_crate", "custom_easy");
		v1Custom.addProperty("reward.medium_crate", "heroic");
		v1Custom.addProperty("reward.hard_crate", "custom_hard");
		v1Custom.addProperty("community.reward_crate", "explorer");
		v1Custom.addProperty("community.money_pool", 250);
		Files.writeString(customDir.resolve(MejtaQuests.ID + ".json"), v1Custom.toString());

		ConfigHandle migratedCustom = new ConfigManager(customDir).open(MejtaQuests.ID, QuestSettings.SPEC);
		assertEquals("custom_easy", migratedCustom.get(QuestSettings.REWARD_EASY_CRATE));
		assertEquals("adventurer", migratedCustom.get(QuestSettings.REWARD_MEDIUM_CRATE));
		assertEquals("custom_hard", migratedCustom.get(QuestSettings.REWARD_HARD_CRATE));
		assertEquals("explorer", migratedCustom.get(QuestSettings.COMMUNITY_REWARD_CRATE));
		assertEquals(250, migratedCustom.get(QuestSettings.COMMUNITY_MONEY_POOL));
	}

	@Test
	void dailyStreakAdvancesOncePerDayAndRewardsDay3AndDay7Milestones() {
		TestDataStore dataStore = new TestDataStore();
		TestConfig config = new TestConfig(QuestSettings.SPEC);
		config.set(QuestSettings.DAILY_COUNT, 1);
		config.set(QuestSettings.STREAK_DAY3_CRATE, "explorer");
		config.set(QuestSettings.STREAK_DAY7_CRATE, "mythic");

		AtomicReference<Instant> nowRef = new AtomicReference<>(Instant.parse("2026-12-10T12:00:00Z"));
		Clock mutableClock = fixedMutableClock(nowRef);
		QuestService service = new QuestService(
				new QuestStore(dataStore), config, LoggerFactory.getLogger("test"),
				mutableClock, () -> true, () -> null, (id, prefix) -> 0);

		UUID playerId = UUID.randomUUID();
		String playerName = "StreakTester";
		List<Integer> streakTriggers = new ArrayList<>();
		List<String> bonusCrates = new ArrayList<>();

		// Complete days 1..7 consecutively
		for (int day = 1; day <= 7; day++) {
			nowRef.set(Instant.parse(String.format("2026-12-%02dT12:00:00Z", 9 + day)));
			QuestDefinition daily = service.activeDailyFor(playerId).getFirst();
			completeQuest(service, playerId, playerName, daily);

			assertEquals(QuestService.ClaimOutcome.CLAIMED,
					service.claim(playerId, playerName, daily.id(),
							(q, id, name, crates) -> {},
							(streak, crate, id, name, crates) -> {
								streakTriggers.add(streak);
								crate.ifPresent(bonusCrates::add);
							}));
			assertEquals(day, service.playerData(playerId, playerName).dailyStreak());
		}

		assertEquals(List.of(1, 2, 3, 4, 5, 6, 7), streakTriggers);
		assertEquals(List.of("explorer", "mythic"), bonusCrates);

		// Skipping a day (Dec 16 -> Dec 18) resets streak to 1
		nowRef.set(Instant.parse("2026-12-18T12:00:00Z"));
		assertEquals(0, service.playerData(playerId, playerName).effectiveDailyStreak("2026-12-18"));
		QuestDefinition dec18 = service.activeDailyFor(playerId).getFirst();
		completeQuest(service, playerId, playerName, dec18);
		assertEquals(QuestService.ClaimOutcome.CLAIMED,
				service.claim(playerId, playerName, dec18.id(), (q, id, name, c) -> {}));
		assertEquals(1, service.playerData(playerId, playerName).dailyStreak());
		assertEquals("2026-12-18", service.playerData(playerId, playerName).lastCompletedDay());

		// Also verify 14-day and 21-day milestones return day7_crate
		assertEquals(Optional.of("explorer"), service.streakRewardCrate(3));
		assertEquals(Optional.empty(), service.streakRewardCrate(4));
		assertEquals(Optional.of("mythic"), service.streakRewardCrate(7));
		assertEquals(Optional.of("mythic"), service.streakRewardCrate(14));
	}

	@Test
	void dailyStreakDoesNotDoubleIncrementIfExtraSlotClaimedSameDay() {
		TestDataStore dataStore = new TestDataStore();
		TestConfig config = new TestConfig(QuestSettings.SPEC);
		config.set(QuestSettings.DAILY_COUNT, 1);

		AtomicInteger extraSlots = new AtomicInteger(0);
		Clock clock = Clock.fixed(Instant.parse("2026-12-18T12:00:00Z"), ZoneOffset.UTC);
		QuestService service = new QuestService(
				new QuestStore(dataStore), config, LoggerFactory.getLogger("test"),
				clock, () -> true, () -> null, (id, prefix) -> QuestService.PERM_DAILY_EXTRA.equals(prefix) ? extraSlots.get() : 0);

		UUID playerId = UUID.randomUUID();
		QuestDefinition q1 = service.activeDailyFor(playerId).getFirst();
		completeQuest(service, playerId, "Alex", q1);
		AtomicInteger streakCallbacks = new AtomicInteger();
		assertEquals(QuestService.ClaimOutcome.CLAIMED,
				service.claim(playerId, "Alex", q1.id(), (q, id, n, c) -> {}, (s, cr, id, n, c) -> streakCallbacks.incrementAndGet()));
		assertEquals(1, streakCallbacks.get());
		assertEquals(1, service.playerData(playerId, "Alex").dailyStreak());

		// Player receives an extra daily slot later the same UTC day and completes/claims it
		extraSlots.set(1);
		QuestDefinition q2 = service.activeDailyFor(playerId).get(1);
		completeQuest(service, playerId, "Alex", q2);
		assertEquals(QuestService.ClaimOutcome.CLAIMED,
				service.claim(playerId, "Alex", q2.id(), (q, id, n, c) -> {}, (s, cr, id, n, c) -> streakCallbacks.incrementAndGet()));
		assertEquals(1, streakCallbacks.get(), "Streak must only advance once per UTC day");
		assertEquals(1, service.playerData(playerId, "Alex").dailyStreak());
	}

	@Test
	void communityEventsVoteFinishRewardTopThreeAndSplitMoneyByContribution() {
		TestDataStore dataStore = new TestDataStore();
		TestConfig config = new TestConfig(QuestSettings.SPEC);
		config.set(QuestSettings.COMMUNITY_ENABLED, true);
		config.set(QuestSettings.COMMUNITY_BOSSBAR, true);
		config.set(QuestSettings.COMMUNITY_VOTE_MINUTES, 5);
		config.set(QuestSettings.COMMUNITY_EVENT_MINUTES, 40);
		config.set(QuestSettings.COMMUNITY_COOLDOWN_MINUTES, 15);
		config.set(QuestSettings.COMMUNITY_MONEY_POOL, 900);
		config.set(QuestSettings.COMMUNITY_REWARD_CRATE, "mythic");
		config.set(QuestSettings.COMMUNITY_REWARD_COMMAND, "crates give {player} {crate} 1");
		AtomicReference<Instant> nowRef = new AtomicReference<>(Instant.parse("2026-12-18T12:00:00Z"));
		Clock clock = fixedMutableClock(nowRef);

		List<String> crateAwards = new ArrayList<>();
		List<String> moneyAwards = new ArrayList<>();
		List<Notification> publishedNotifications = new ArrayList<>();
		CommunityGoalService.RewardSink sink = new CommunityGoalService.RewardSink() {
			@Override
			public void giveCrate(MinecraftServer server, String playerName, String crateId, String commandPattern) {
				crateAwards.add(playerName + ":" + crateId);
			}

			@Override
			public void giveMoney(MinecraftServer server, UUID playerId, String playerName, long wholeCoins, String reason) {
				moneyAwards.add(playerName + ":" + wholeCoins);
			}
		};
		CommunityGoalService.BossBarBridge bars = new CommunityGoalService.BossBarBridge() {
			@Override
			public void show(MinecraftServer server, String id, Component title, float progress, BossEvent.BossBarColor color) {
			}

			@Override
			public void remove(String id) {
			}
		};
		CommunityGoalService community = new CommunityGoalService(dataStore, config, LoggerFactory.getLogger("test"), clock, sink,
				publishedNotifications::add, bars);

		community.tick(null);
		CommunityGoalService.GoalState voting = community.currentGoal();
		assertEquals(CommunityGoalService.Phase.VOTING, voting.phase());
		assertEquals(5, voting.options().size());
		assertEquals(nowRef.get().toEpochMilli() + 5 * 60_000L, voting.voteEndMillis());

		// Pick an option with a target large enough to split among four contributors.
		int chosen = 0;
		for (int i = 0; i < voting.options().size(); i++) {
			CommunityGoalService.EventTemplate t = CommunityGoalService.templateById(voting.options().get(i));
			if (t != null && t.targetAmount() >= 20) {
				chosen = i;
				break;
			}
		}
		UUID p1 = UUID.randomUUID();
		UUID p2 = UUID.randomUUID();
		UUID p3 = UUID.randomUUID();
		UUID p4 = UUID.randomUUID();
		assertTrue(community.vote(p1, chosen + 1));
		assertTrue(community.vote(p2, chosen + 1));
		assertTrue(community.vote(p3, chosen + 1));
		nowRef.set(nowRef.get().plusSeconds(5 * 60));
		community.tick(null);
		CommunityGoalService.GoalState active = community.currentGoal();
		assertEquals(CommunityGoalService.Phase.ACTIVE, active.phase());
		assertEquals(active.eventEndMillis(), nowRef.get().toEpochMilli() + 40 * 60_000L);
		assertTrue(active.targetAmount() >= 20);

		String targetId = List.of("minecraft:deepslate_diamond_ore", "minecraft:stone", "minecraft:oak_log", "minecraft:iron_ingot",
				"minecraft:bread", "minecraft:zombie", "minecraft:wither", "minecraft:torch", "minecraft:netherrack",
				"minecraft:plains", "any").stream().filter(active::matchesTarget).findFirst().orElseThrow();
		// Non-matching input does not advance.
		if (!active.matchesTarget("mymod:not_matching")) {
			assertFalse(community.recordProgress(p1, "P1", active.type(), "mymod:not_matching", 10, null));
		}
		int target = active.targetAmount();
		int a1 = target * 60 / 100;
		int a2 = target * 25 / 100;
		int a3 = target * 10 / 100;
		int a4 = target - a1 - a2 - a3;
		assertFalse(community.recordProgress(p1, "P1", active.type(), targetId, a1, null));
		assertFalse(community.recordProgress(p2, "P2", active.type(), targetId, a2, null));
		assertFalse(community.recordProgress(p3, "P3", active.type(), targetId, a3, null));
		assertFalse(community.currentGoal().completed());

		// Simulate writeNow failure on completion: rewards and notification must be withheld.
		dataStore.failWriteNow.set(true);
		assertFalse(community.recordProgress(p4, "P4", active.type(), targetId, a4, null));
		assertTrue(crateAwards.isEmpty());
		assertTrue(publishedNotifications.isEmpty());
		assertFalse(community.currentGoal().completed());

		// Recover disk -> completion succeeds, persists via writeNow; only >=25% contributors are eligible.
		dataStore.failWriteNow.set(false);
		int writesBefore = dataStore.writeNowCount.get();
		assertTrue(community.recordProgress(p4, "P4", active.type(), targetId, a4, null));
		assertEquals(writesBefore + 1, dataStore.writeNowCount.get());
		assertTrue(community.currentGoal().completed());
		assertEquals(target, community.currentGoal().progress());
		assertEquals(2, crateAwards.size(), "P3 (10%) and P4 (5%) are below the 25% minimum: " + crateAwards);
		assertTrue(crateAwards.stream().allMatch(s -> s.endsWith(":mythic")));
		assertTrue(crateAwards.contains("P1:mythic") && crateAwards.contains("P2:mythic"));
		assertFalse(crateAwards.stream().anyMatch(s -> s.startsWith("P3:") || s.startsWith("P4:")));
		assertEquals(2, moneyAwards.size(), "ineligible contributors get no coins: " + moneyAwards);
		long totalMoney = moneyAwards.stream().mapToLong(s -> Long.parseLong(s.substring(s.indexOf(':') + 1))).sum();
		assertEquals(900, totalMoney);
		long m1 = moneyOf(moneyAwards, "P1");
		long m2 = moneyOf(moneyAwards, "P2");
		assertEquals(-1, moneyOf(moneyAwards, "P3"));
		assertEquals(-1, moneyOf(moneyAwards, "P4"));
		assertTrue(m1 > m2 && m2 > 0, "weighted shares: " + moneyAwards);
		assertEquals(1, publishedNotifications.size());
		assertEquals("mejtaquests.community", publishedNotifications.getFirst().channel());

		// Subsequent progress and a restarted service must not pay twice.
		assertFalse(community.recordProgress(p1, "P1", active.type(), targetId, 5, null));
		assertEquals(2, crateAwards.size());
		CommunityGoalService reloaded = new CommunityGoalService(dataStore, config, LoggerFactory.getLogger("test"), clock, sink,
				publishedNotifications::add, bars);
		assertTrue(reloaded.currentGoal().completed());
		assertFalse(reloaded.recordProgress(p1, "P1", active.type(), targetId, 5, null));
		assertEquals(2, crateAwards.size());

		// After the cooldown a fresh vote starts.
		nowRef.set(nowRef.get().plusSeconds(15 * 60 + 1));
		reloaded.tick(null);
		assertEquals(CommunityGoalService.Phase.VOTING, reloaded.currentGoal().phase());
		assertEquals(5, reloaded.currentGoal().options().size());
	}

	@Test
	void communityVotePicksTheMostVotedEventAndAdminCanRestart() {
		TestDataStore dataStore = new TestDataStore();
		TestConfig config = new TestConfig(QuestSettings.SPEC);
		config.set(QuestSettings.COMMUNITY_ENABLED, true);
		AtomicReference<Instant> nowRef = new AtomicReference<>(Instant.parse("2026-12-18T12:00:00Z"));
		Clock clock = fixedMutableClock(nowRef);
		CommunityGoalService.BossBarBridge bars = new CommunityGoalService.BossBarBridge() {
			@Override
			public void show(MinecraftServer server, String id, Component title, float progress, BossEvent.BossBarColor color) {
			}

			@Override
			public void remove(String id) {
			}
		};
		CommunityGoalService community = new CommunityGoalService(dataStore, config, LoggerFactory.getLogger("test"), clock,
				new CommunityGoalService.RewardSink() {
					@Override
					public void giveCrate(MinecraftServer server, String playerName, String crateId, String commandPattern) {
					}

					@Override
					public void giveMoney(MinecraftServer server, UUID playerId, String playerName, long wholeCoins, String reason) {
					}
				}, n -> {}, bars);

		community.tick(null);
		CommunityGoalService.GoalState voting = community.currentGoal();
		assertEquals(CommunityGoalService.Phase.VOTING, voting.phase());
		assertEquals(5, voting.options().size());

		UUID a = UUID.randomUUID();
		UUID b = UUID.randomUUID();
		UUID c = UUID.randomUUID();
		UUID d = UUID.randomUUID();
		assertTrue(community.vote(a, 1));
		assertTrue(community.vote(d, 1));
		assertTrue(community.vote(b, 3));
		assertTrue(community.vote(c, 3));
		assertTrue(community.vote(a, 3), "a player may change their vote while voting is open");
		assertEquals(2, community.currentGoal().votes().get(a), "stored zero-based: option 3 -> 2");
		nowRef.set(nowRef.get().plusSeconds(5 * 60));
		community.tick(null);
		CommunityGoalService.GoalState active = community.currentGoal();
		assertEquals(CommunityGoalService.Phase.ACTIVE, active.phase());
		assertEquals(voting.options().get(2), active.eventId(), "the most-voted option (option 3) must be chosen");
		assertEquals(CommunityGoalService.templateById(active.eventId()).type(), active.type());

		community.restart(null);
		CommunityGoalService.GoalState restarted = community.currentGoal();
		assertEquals(CommunityGoalService.Phase.VOTING, restarted.phase());
		assertEquals(5, restarted.options().size());
		assertTrue(restarted.votes().isEmpty());
		assertEquals(0, restarted.progress());
		assertEquals(0, restarted.contributors().size());
		assertEquals(nowRef.get().toEpochMilli() + 5 * 60_000L, restarted.voteEndMillis());
	}

	@Test
	void communityEventExpiresAfterFortyMinutesWithoutRewards() {
		TestDataStore dataStore = new TestDataStore();
		TestConfig config = new TestConfig(QuestSettings.SPEC);
		config.set(QuestSettings.COMMUNITY_ENABLED, true);
		config.set(QuestSettings.COMMUNITY_EVENT_MINUTES, 40);
		config.set(QuestSettings.COMMUNITY_COOLDOWN_MINUTES, 15);
		AtomicReference<Instant> nowRef = new AtomicReference<>(Instant.parse("2026-12-18T12:00:00Z"));
		Clock clock = fixedMutableClock(nowRef);
		List<String> awards = new ArrayList<>();
		CommunityGoalService community = new CommunityGoalService(dataStore, config, LoggerFactory.getLogger("test"), clock,
				new CommunityGoalService.RewardSink() {
					@Override
					public void giveCrate(MinecraftServer server, String playerName, String crateId, String commandPattern) {
						awards.add(playerName);
					}

					@Override
					public void giveMoney(MinecraftServer server, UUID playerId, String playerName, long wholeCoins, String reason) {
						awards.add(playerName);
					}
				}, n -> {}, new CommunityGoalService.BossBarBridge() {
					@Override
					public void show(MinecraftServer server, String id, Component title, float progress, BossEvent.BossBarColor color) {
					}

					@Override
					public void remove(String id) {
					}
				});
		community.tick(null);
		assertEquals(CommunityGoalService.Phase.VOTING, community.currentGoal().phase());
		nowRef.set(nowRef.get().plusSeconds(5 * 60));
		community.tick(null);
		assertEquals(CommunityGoalService.Phase.ACTIVE, community.currentGoal().phase());
		nowRef.set(nowRef.get().plusSeconds(40 * 60));
		community.tick(null);
		assertEquals(CommunityGoalService.Phase.EXPIRED, community.currentGoal().phase());
		assertTrue(awards.isEmpty());
		nowRef.set(nowRef.get().plusSeconds(15 * 60));
		community.tick(null);
		assertEquals(CommunityGoalService.Phase.VOTING, community.currentGoal().phase());
	}

	private static long moneyOf(List<String> awards, String name) {
		return awards.stream().filter(s -> s.startsWith(name + ":")).mapToLong(s -> Long.parseLong(s.substring(s.indexOf(':') + 1)))
				.findFirst().orElse(-1);
	}

	@Test
	void rerollPerkRespectsPermissionLimitsAndReplacesOnlyUncompletedDailyQuests() {
		TestDataStore dataStore = new TestDataStore();
		TestConfig config = new TestConfig(QuestSettings.SPEC);
		AtomicReference<Instant> nowRef = new AtomicReference<>(Instant.parse("2026-12-18T12:00:00Z"));
		Clock mutableClock = fixedMutableClock(nowRef);

		UUID noPerkPlayer = UUID.randomUUID();
		UUID vipPlayer = UUID.randomUUID();

		QuestService service = new QuestService(
				new QuestStore(dataStore), config, LoggerFactory.getLogger("test"),
				mutableClock, () -> true, () -> null,
				(id, prefix) -> id.equals(vipPlayer) && QuestService.PERM_REROLL.equals(prefix) ? 2 : 0);

		// Player without perk gets NO_REROLLS_LEFT
		QuestDefinition noPerkTarget = service.activeDailyFor(noPerkPlayer).getFirst();
		assertEquals(0, service.maxRerolls(noPerkPlayer));
		assertEquals(QuestService.RerollOutcome.NO_REROLLS_LEFT,
				service.reroll(noPerkPlayer, "NoPerk", noPerkTarget.id()).outcome());

		// VIP player has 2 rerolls per day
		assertEquals(2, service.maxRerolls(vipPlayer));
		assertEquals(2, service.remainingRerolls(vipPlayer));

		List<QuestDefinition> initialDaily = service.activeDailyFor(vipPlayer);
		QuestDefinition slot0 = initialDaily.get(0);
		QuestDefinition slot1 = initialDaily.get(1);

		// Weekly quest cannot be rerolled
		QuestDefinition weekly = service.activeWeeklyFor(vipPlayer).getFirst();
		assertEquals(QuestService.RerollOutcome.NOT_DAILY,
				service.reroll(vipPlayer, "Vip", weekly.id()).outcome());

		// Completed daily quest cannot be rerolled
		completeQuest(service, vipPlayer, "Vip", slot0);
		assertEquals(QuestService.RerollOutcome.ALREADY_COMPLETED,
				service.reroll(vipPlayer, "Vip", slot0.id()).outcome());

		// Uncompleted daily quest rerolls cleanly in place with an unused daily quest
		QuestService.RerollResult r1 = service.reroll(vipPlayer, "Vip", slot1.id());
		assertEquals(QuestService.RerollOutcome.REROLLED, r1.outcome());
		assertEquals(slot1.id(), r1.replaced().id());
		assertNotNull(r1.replacement());
		assertFalse(initialDaily.contains(r1.replacement()));
		assertEquals(1, r1.remainingRerolls());
		assertEquals(1, service.remainingRerolls(vipPlayer));

		List<QuestDefinition> afterReroll1 = service.activeDailyFor(vipPlayer);
		assertEquals(slot0.id(), afterReroll1.get(0).id());
		assertEquals(r1.replacement().id(), afterReroll1.get(1).id());

		// Second reroll succeeds on the replacement quest (never picks already-rerolled slot1)
		QuestService.RerollResult r2 = service.reroll(vipPlayer, "Vip", r1.replacement().id());
		assertEquals(QuestService.RerollOutcome.REROLLED, r2.outcome());
		assertNotEquals(slot1.id(), r2.replacement().id());
		assertEquals(0, r2.remainingRerolls());

		// Third reroll exceeds limit
		assertEquals(QuestService.RerollOutcome.NO_REROLLS_LEFT,
				service.reroll(vipPlayer, "Vip", r2.replacement().id()).outcome());

		// Next UTC day resets rerolls back to 2
		nowRef.set(Instant.parse("2026-12-19T00:05:00Z"));
		assertEquals(2, service.remainingRerolls(vipPlayer));
	}

	@Test
	void coinBonusHelperConvertsMinorUnitsAndDepositsOnlyWhenEconomyAvailable() {
		assertEquals(5000L, QuestService.toMinorUnits(50, 2));
		assertEquals(150L, QuestService.toMinorUnits(150, 0));
		assertEquals(300_000L, QuestService.toMinorUnits(300, 3));
		assertEquals(0L, QuestService.toMinorUnits(0, 2));

		TestConfig config = new TestConfig(QuestSettings.SPEC);
		config.set(QuestSettings.REWARD_COIN_BONUS_EASY, 50);
		config.set(QuestSettings.REWARD_COIN_BONUS_MEDIUM, 150);
		config.set(QuestSettings.REWARD_COIN_BONUS_HARD, 0); // 0 = off

		AtomicBoolean ecoAvailable = new AtomicBoolean(true);
		List<String> deposits = new ArrayList<>();
		QuestService.EconomyBridge bridge = new QuestService.EconomyBridge() {
			@Override
			public boolean isAvailable() {
				return ecoAvailable.get();
			}

			@Override
			public boolean depositCoins(UUID playerId, long wholeCoins, String reason) {
				deposits.add(wholeCoins + ":" + reason);
				return true;
			}
		};

		QuestDefinition medium = new QuestDefinition(
				"q_med", "Ore Prospector", "Mine ores", QuestCycle.DAILY, QuestType.MINING,
				List.of("*_ore"), 10, "minecraft:iron_pickaxe", "", "", "minecraft:diamond", 1, "", 1, QuestDifficulty.MEDIUM);
		QuestDefinition hard = new QuestDefinition(
				"q_hard", "Vein Hunter", "Mine rares", QuestCycle.WEEKLY, QuestType.MINING,
				List.of("minecraft:diamond_ore"), 20, "minecraft:diamond", "", "", "minecraft:diamond", 2, "", 1, QuestDifficulty.HARD);

		com.google.gson.JsonArray pool = new com.google.gson.JsonArray();
		pool.add(medium.toJson());
		pool.add(hard.toJson());
		config.setRaw(QuestSettings.QUESTS_SECTION, pool);

		QuestService service = new QuestService(
				new QuestStore(new TestDataStore()), config, LoggerFactory.getLogger("test"),
				Clock.fixed(Instant.parse("2026-12-18T12:00:00Z"), ZoneOffset.UTC),
				() -> true, () -> null, (id, p) -> 0, bridge, null);

		assertEquals("1x Adventurer Key + 150 Coins", service.formatRewardDisplay(medium));
		assertEquals("1x Explorer Key", service.formatRewardDisplay(hard), "0 coin bonus must not show Coins");

		UUID playerId = UUID.randomUUID();
		completeQuest(service, playerId, "Miner", medium);
		assertEquals(QuestService.ClaimOutcome.CLAIMED,
				service.claim(playerId, "Miner", medium.id(), (q, id, n, c) -> service.depositCoinBonus(q, id)));
		assertEquals(List.of("150:quest reward: q_med"), deposits);

		// When economy is unavailable, deposit returns false and label omits coins cleanly
		ecoAvailable.set(false);
		assertEquals("1x Adventurer Key", service.formatRewardDisplay(medium));
		assertFalse(service.depositCoinBonus(medium, playerId));
		assertEquals(1, deposits.size());
	}

	private static void completeQuest(QuestService service, UUID playerId, String playerName, QuestDefinition quest) {
		if (quest.type() == QuestType.BIOME_EXPLORE) {
			for (int i = 0; i < quest.required(); i++) {
				service.recordBiomeProgress(playerId, playerName, "regions_unexplored:biome_" + i);
			}
		} else {
			String target = switch (quest.type()) {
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
				case FISH_CAUGHT -> QuestService.FISH_CAUGHT_TARGET;
				case BIOME_EXPLORE -> "regions_unexplored:redwoods";
				case SMELTING, BLOCK_PLACE, BREED_TAME, VILLAGER_TRADE, ENCHANT_BREW, TRAVEL_DISTANCE, BOSS_KILL, CRATE_OPEN,
						MARKET_SALE -> "any";
			};
			service.recordCountableProgress(playerId, playerName, quest.type(), target, quest.required());
		}
	}

	private static Clock fixedMutableClock(AtomicReference<Instant> nowRef) {
		return new Clock() {
			@Override
			public ZoneId getZone() {
				return ZoneOffset.UTC;
			}

			@Override
			public Clock withZone(ZoneId zone) {
				return this;
			}

			@Override
			public Instant instant() {
				return nowRef.get();
			}
		};
	}

	private static final class TestDataStore implements DataStore {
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
