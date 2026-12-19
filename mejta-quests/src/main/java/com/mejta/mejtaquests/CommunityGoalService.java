package com.mejta.mejtaquests;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

import org.slf4j.Logger;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.BossEvent;

import com.mejta.mejtacore.api.MejtaCoreAPI;
import com.mejta.mejtacore.api.config.ConfigHandle;
import com.mejta.mejtacore.api.economy.EconomyService;
import com.mejta.mejtacore.api.notify.Notification;
import com.mejta.mejtacore.api.notify.Severity;
import com.mejta.mejtacore.api.storage.DataStore;
import com.mejta.mejtaquests.data.QuestDefinition;
import com.mejta.mejtaquests.data.QuestType;

/**
 * Runs server-wide community events in a repeating cycle: a 5-minute chat vote chooses one of five
 * event templates, the chosen event runs for up to 40 minutes (targets are sized so one player can
 * finish them within 30 minutes of focused work), then a short cooldown before the next vote.
 *
 * <p>Progress is tracked per player so rewards are fair: the configured coin pool is split between
 * everyone who contributed in proportion to their contribution, and the configured crate key goes to
 * the top three contributors only. State is persisted at {@code community/current}; completion is
 * written with {@link DataStore#writeNow} before any reward is handed out, so a completion can never
 * pay twice.
 */
public final class CommunityGoalService {
	public static final String STORE_KEY = "community/current";
	public static final String BOSSBAR_ID = "mejtaquests:community";
	public static final String NOTIFY_CHANNEL = "mejtaquests.community";
	public static final int VOTE_OPTIONS = 5;
	public static final int TOP_KEY_WINNERS = 3;
	public static final int DEFAULT_MIN_CONTRIBUTION_PERCENT = 25;
	private static final long MINUTE = 60_000L;

	public enum Phase {
		IDLE,
		VOTING,
		ACTIVE,
		COMPLETED,
		EXPIRED
	}

	public record EventTemplate(String eventId, String title, QuestType type, String targetFilter, int targetAmount, String instructions) {
		public boolean matchesTarget(String candidateId) {
			if (candidateId == null || candidateId.isBlank()) {
				return false;
			}
			String normalized = candidateId.trim().toLowerCase(Locale.ROOT);
			for (String rawPattern : targetFilter.split(",")) {
				String pattern = rawPattern.trim();
				if (!pattern.isEmpty() && QuestDefinition.matchesPattern(pattern, normalized)) {
					return true;
				}
			}
			return false;
		}
	}

	public record Contribution(String name, long amount) {
		public Contribution {
			name = name == null || name.isBlank() ? "Player" : name;
			amount = Math.max(0, amount);
		}
	}

	public record GoalState(
			Phase phase,
			String roundId,
			long voteEndMillis,
			long eventEndMillis,
			long nextVoteMillis,
			List<String> options,
			Map<UUID, Integer> votes,
			String eventId,
			String title,
			QuestType type,
			String targetFilter,
			int progress,
			int targetAmount,
			Map<UUID, Contribution> contributors,
			boolean rewarded) {

		public GoalState {
			phase = phase == null ? Phase.IDLE : phase;
			roundId = roundId == null ? "" : roundId;
			options = options == null ? List.of() : List.copyOf(options);
			votes = votes == null || votes.isEmpty() ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(votes));
			eventId = eventId == null ? "" : eventId;
			title = title == null ? "" : title;
			Objects.requireNonNull(type, "type");
			targetFilter = targetFilter == null ? "any" : targetFilter;
			targetAmount = Math.max(1, targetAmount);
			progress = Math.max(0, Math.min(progress, targetAmount));
			contributors = contributors == null || contributors.isEmpty() ? Map.of()
					: Collections.unmodifiableMap(new LinkedHashMap<>(contributors));
		}

		public boolean completed() {
			return phase == Phase.COMPLETED;
		}

		public boolean active() {
			return phase == Phase.ACTIVE;
		}

		public boolean voting() {
			return phase == Phase.VOTING;
		}

		public boolean matchesTarget(String candidateId) {
			if (candidateId == null || candidateId.isBlank()) {
				return false;
			}
			String normalized = candidateId.trim().toLowerCase(Locale.ROOT);
			for (String rawPattern : targetFilter.split(",")) {
				String pattern = rawPattern.trim();
				if (!pattern.isEmpty() && QuestDefinition.matchesPattern(pattern, normalized)) {
					return true;
				}
			}
			return false;
		}

		public float fraction() {
			return Math.max(0.0f, Math.min(1.0f, (float) progress / (float) targetAmount));
		}

		public GoalState withPhase(Phase newPhase) {
			return new GoalState(newPhase, roundId, voteEndMillis, eventEndMillis, nextVoteMillis, options, votes, eventId, title, type,
					targetFilter, progress, targetAmount, contributors, rewarded);
		}

		public GoalState withVotes(Map<UUID, Integer> newVotes) {
			return new GoalState(phase, roundId, voteEndMillis, eventEndMillis, nextVoteMillis, options, newVotes, eventId, title, type,
					targetFilter, progress, targetAmount, contributors, rewarded);
		}

		public GoalState withProgress(int nextProgress, Map<UUID, Contribution> nextContributors, boolean nextRewarded) {
			return new GoalState(phase, roundId, voteEndMillis, eventEndMillis, nextVoteMillis, options, votes, eventId, title, type,
					targetFilter, nextProgress, targetAmount, nextContributors, nextRewarded);
		}

		public JsonObject toJson() {
			JsonObject obj = new JsonObject();
			obj.addProperty("phase", phase.name());
			obj.addProperty("roundId", roundId);
			obj.addProperty("voteEnd", voteEndMillis);
			obj.addProperty("eventEnd", eventEndMillis);
			obj.addProperty("nextVote", nextVoteMillis);
			JsonArray opts = new JsonArray();
			options.forEach(opts::add);
			obj.add("options", opts);
			JsonObject voteObj = new JsonObject();
			votes.forEach((id, choice) -> voteObj.addProperty(id.toString(), choice));
			obj.add("votes", voteObj);
			obj.addProperty("eventId", eventId);
			obj.addProperty("title", title);
			obj.addProperty("type", type.name());
			obj.addProperty("targetFilter", targetFilter);
			obj.addProperty("progress", progress);
			obj.addProperty("targetAmount", targetAmount);
			obj.addProperty("rewarded", rewarded);
			JsonObject contrib = new JsonObject();
			contributors.forEach((id, c) -> {
				JsonObject entry = new JsonObject();
				entry.addProperty("name", c.name());
				entry.addProperty("amount", c.amount());
				contrib.add(id.toString(), entry);
			});
			obj.add("contributors", contrib);
			return obj;
		}

		public static GoalState fromJson(JsonObject obj) {
			if (obj == null) {
				return null;
			}
			try {
				Phase phase = Phase.valueOf(str(obj, "phase", "IDLE").toUpperCase(Locale.ROOT));
				String roundId = str(obj, "roundId", "");
				long voteEnd = obj.has("voteEnd") ? obj.get("voteEnd").getAsLong() : 0;
				long eventEnd = obj.has("eventEnd") ? obj.get("eventEnd").getAsLong() : 0;
				long nextVote = obj.has("nextVote") ? obj.get("nextVote").getAsLong() : 0;
				List<String> options = new ArrayList<>();
				if (obj.has("options") && obj.get("options").isJsonArray()) {
					for (JsonElement el : obj.getAsJsonArray("options")) {
						if (el.isJsonPrimitive() && el.getAsJsonPrimitive().isString()) {
							options.add(el.getAsString());
						}
					}
				}
				Map<UUID, Integer> votes = new LinkedHashMap<>();
				if (obj.has("votes") && obj.get("votes").isJsonObject()) {
					for (Map.Entry<String, JsonElement> e : obj.getAsJsonObject("votes").entrySet()) {
						try {
							votes.put(UUID.fromString(e.getKey()), e.getValue().getAsInt());
						} catch (RuntimeException ignored) {
							// damaged vote: skipped
						}
					}
				}
				String eventId = str(obj, "eventId", "");
				String title = str(obj, "title", "");
				QuestType type = QuestType.parse(str(obj, "type", "")).orElse(QuestType.MINING);
				String targetFilter = str(obj, "targetFilter", "any");
				int progress = obj.has("progress") ? obj.get("progress").getAsInt() : 0;
				int targetAmount = obj.has("targetAmount") ? obj.get("targetAmount").getAsInt() : 1;
				boolean rewarded = obj.has("rewarded") && obj.get("rewarded").getAsBoolean();
				Map<UUID, Contribution> contributors = new LinkedHashMap<>();
				if (obj.has("contributors") && obj.get("contributors").isJsonObject()) {
					for (Map.Entry<String, JsonElement> e : obj.getAsJsonObject("contributors").entrySet()) {
						try {
							UUID id = UUID.fromString(e.getKey());
							JsonObject c = e.getValue().getAsJsonObject();
							contributors.put(id, new Contribution(str(c, "name", "Player"), c.has("amount") ? c.get("amount").getAsLong() : 0));
						} catch (RuntimeException ignored) {
							// damaged contributor: skipped
						}
					}
				}
				return new GoalState(phase, roundId, voteEnd, eventEnd, nextVote, options, votes, eventId, title, type, targetFilter,
						progress, targetAmount, contributors, rewarded);
			} catch (RuntimeException e) {
				return null;
			}
		}

		private static String str(JsonObject obj, String key, String fallback) {
			return obj.has(key) && obj.get(key).isJsonPrimitive() ? obj.get(key).getAsString() : fallback;
		}
	}

	/** Gives the actual rewards; the default implementation runs crate commands and deposits economy money. */
	public interface RewardSink {
		void giveCrate(MinecraftServer server, String playerName, String crateId, String commandPattern);

		void giveMoney(MinecraftServer server, UUID playerId, String playerName, long wholeCoins, String reason);
	}

	public interface BossBarBridge {
		void show(MinecraftServer server, String id, Component title, float progress, BossEvent.BossBarColor color);

		void remove(String id);
	}

	/**
	 * Community event templates. Every template is sized so a single player working at it can finish
	 * within 30 minutes, which makes the 40-minute event window comfortable for one or two players.
	 */
	public static final List<EventTemplate> TEMPLATES = List.of(
			new EventTemplate("community_mine_ores", "Mine 300 Ores Together", QuestType.MINING,
					"*_ore,minecraft:ancient_debris", 300, "Mine ore blocks underground; ~150 each with two players."),
			new EventTemplate("community_mine_stone", "Break 1,200 Stone Together", QuestType.MINING,
					"minecraft:stone,minecraft:deepslate,minecraft:cobblestone,minecraft:netherrack", 1200,
					"Dig or quarry stone, cobblestone, deepslate or netherrack."),
			new EventTemplate("community_mine_diamonds", "Find 24 Diamond Ores Together", QuestType.MINING,
					"minecraft:diamond_ore,minecraft:deepslate_diamond_ore", 24, "Branch-mine deep for diamond ore."),
			new EventTemplate("community_wood", "Chop 400 Logs Together", QuestType.MINING,
					"*_log,*_stem,*_wood,*_hyphae", 400, "Fell trees; any vanilla or modded log counts."),
			new EventTemplate("community_smelt", "Smelt 160 Items Together", QuestType.SMELTING,
					"any", 160, "Take smelted items out of furnaces, smokers or blast furnaces."),
			new EventTemplate("community_place_blocks", "Place 600 Blocks Together", QuestType.BLOCK_PLACE,
					"any", 600, "Build or place blocks anywhere: place them from your hand."),
			new EventTemplate("community_cook_meals", "Cook 120 Meals Together", QuestType.CRAFT_OR_COOK,
					"farmersdelight:*,streams_reflowing:*,minecraft:cooked_*,minecraft:bread,minecraft:pumpkin_pie,minecraft:mushroom_stew,minecraft:rabbit_stew,minecraft:cake",
					120, "Cook or craft hearty foods from Farmer's Delight or vanilla."),
			new EventTemplate("community_hunt_mobs", "Defeat 300 Hostile Mobs Together", QuestType.MOB_KILL,
					"minecraft:zombie,minecraft:skeleton,minecraft:creeper,minecraft:spider,minecraft:enderman,minecraft:blaze,minecraft:wither_skeleton,minecraft:drowned,minecraft:husk,minecraft:stray,minecraft:pillager,minecraft:witch",
					300, "Hunt hostile mobs at night, in caves or in the Nether."),
			new EventTemplate("community_catch_fish", "Catch 60 Fish Together", QuestType.FISH_CAUGHT,
					"any", 60, "Fish in any water; ~30 catches each with two players."),
			new EventTemplate("community_explore_biomes", "Explore 10 Biomes Together", QuestType.BIOME_EXPLORE,
					"any", 10, "Every player's unique biome visits count; travel to new biomes."),
			new EventTemplate("community_breed_tame", "Breed or Tame 20 Animals Together", QuestType.BREED_TAME,
					"any", 20, "Breed farm animals or tame pets; two players can split the pairs."),
			new EventTemplate("community_villager_trade", "Trade with Villagers 60 Times Together", QuestType.VILLAGER_TRADE,
					"any", 60, "Trade with any villagers; emerald and paper trades are quick."),
			new EventTemplate("community_enchant_brew", "Enchant or Brew 20 Times Together", QuestType.ENCHANT_BREW,
					"any", 20, "Enchant gear at an enchanting table or take brewed potions."),
			new EventTemplate("community_travel", "Travel 3,000 Blocks Together", QuestType.TRAVEL_DISTANCE,
					"any", 3000, "Walk, sprint, swim, fly or ride across the world."),
			new EventTemplate("community_boss", "Defeat a Boss Together", QuestType.BOSS_KILL,
					"minecraft:ender_dragon,minecraft:wither,minecraft:elder_guardian,minecraft:warden", 1,
					"Slay the Ender Dragon, Wither, Elder Guardian or Warden."),
			new EventTemplate("community_crates", "Open 8 Crates Together", QuestType.CRATE_OPEN,
					"any", 8, "Open any crates with keys; ~4 each with two players."),
			new EventTemplate("community_market", "Sell 20 Market Listings Together", QuestType.MARKET_SALE,
					"any", 20, "List items on /ah or sell into buy orders on /orders."),
			new EventTemplate("community_deep_mining", "Break 800 Deepslate Together", QuestType.MINING,
					"minecraft:deepslate,minecraft:cobbled_deepslate,minecraft:deepslate_*_ore", 800,
					"Strip-mine at deepslate level."),
			new EventTemplate("community_build_light", "Place 300 Decorative Blocks Together", QuestType.BLOCK_PLACE,
					"minecraft:torch,minecraft:lantern,minecraft:glass,minecraft:oak_planks,minecraft:spruce_planks,minecraft:stone_bricks,minecraft:oak_stairs,minecraft:oak_slab",
					300, "Place torches, lanterns, planks, glass or other building materials."),
			new EventTemplate("community_nether_mine", "Mine 500 Nether Blocks Together", QuestType.MINING,
					"minecraft:netherrack,minecraft:basalt,minecraft:blackstone,minecraft:nether_quartz_ore,minecraft:nether_gold_ore,minecraft:ancient_debris",
					500, "Dig in the Nether; netherrack and quartz count."));

	/** Synchronous dispatcher used by older tests/callers; invokes only the crate command style. */
	@FunctionalInterface
	public interface CompletionDispatcher {
		void onComplete(String command, GoalState goal, String crateId, MinecraftServer server);
	}

	private final DataStore dataStore;
	private final ConfigHandle config;
	private final Logger log;
	private final java.time.Clock clock;
	private final RewardSink rewardSink;
	private final Consumer<Notification> notificationPublisher;
	private final BossBarBridge bossBarBridge;

	private GoalState cachedState;
	private String trackedBiomeRound = "";
	private final Map<UUID, Set<String>> visitedBiomes = new ConcurrentHashMap<>();
	private int roundCounter;

	public CommunityGoalService(DataStore dataStore, ConfigHandle config, Logger log) {
		this(dataStore, config, log, java.time.Clock.systemUTC(), defaultSink(), n -> MejtaCoreAPI.notifications().publish(n),
				new BossBarBridge() {
					@Override
					public void show(MinecraftServer server, String id, Component title, float progress, BossEvent.BossBarColor color) {
						MejtaCoreAPI.bossBars().show(server, id, title, progress, color);
					}

					@Override
					public void remove(String id) {
						MejtaCoreAPI.bossBars().remove(id);
					}
				});
	}

	public CommunityGoalService(DataStore dataStore, ConfigHandle config, Logger log, java.time.Clock clock, RewardSink rewardSink,
			Consumer<Notification> notificationPublisher, BossBarBridge bossBarBridge) {
		this.dataStore = Objects.requireNonNull(dataStore, "dataStore");
		this.config = Objects.requireNonNull(config, "config");
		this.log = Objects.requireNonNull(log, "log");
		this.clock = Objects.requireNonNull(clock, "clock");
		this.rewardSink = Objects.requireNonNull(rewardSink, "rewardSink");
		this.notificationPublisher = Objects.requireNonNull(notificationPublisher, "notificationPublisher");
		this.bossBarBridge = Objects.requireNonNull(bossBarBridge, "bossBarBridge");
	}

	/** Convenience constructor with a simple completion dispatcher (no per-player money). */
	public CommunityGoalService(DataStore dataStore, ConfigHandle config, Logger log, java.time.Clock clock,
			CompletionDispatcher dispatcher, Consumer<Notification> notificationPublisher, BossBarBridge bossBarBridge) {
		this(dataStore, config, log, clock, new RewardSink() {
			@Override
			public void giveCrate(MinecraftServer server, String playerName, String crateId, String commandPattern) {
				String command = commandPattern == null ? "" : commandPattern
						.replace("{player}", playerName).replace("{crate}", crateId);
				dispatcher.onComplete(command, null, crateId, server);
			}

			@Override
			public void giveMoney(MinecraftServer server, UUID playerId, String playerName, long wholeCoins, String reason) {
				if (server != null && MejtaCoreAPI.economy().isAvailable() && wholeCoins > 0) {
					EconomyService eco = MejtaCoreAPI.economy();
					eco.deposit(playerId, wholeCoins * (long) Math.pow(10, eco.fractionDigits()), MejtaQuests.ID, reason);
				}
			}
		}, notificationPublisher, bossBarBridge);
	}

	private static RewardSink defaultSink() {
		return new RewardSink() {
			@Override
			public void giveCrate(MinecraftServer server, String playerName, String crateId, String commandPattern) {
				if (server == null || crateId == null || crateId.isBlank()) {
					return;
				}
				String command = commandPattern == null || commandPattern.isBlank()
						? "crates give " + playerName + " " + crateId + " 1"
						: commandPattern.replace("{player}", playerName).replace("{crate}", crateId);
				if (command.isBlank()) {
					return;
				}
				try {
					server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), command);
				} catch (RuntimeException e) {
					MejtaQuests.log().error("Community event reward command failed: /{}", command, e);
				}
			}

			@Override
			public void giveMoney(MinecraftServer server, UUID playerId, String playerName, long wholeCoins, String reason) {
				if (server == null || wholeCoins <= 0) {
					return;
				}
				EconomyService eco = MejtaCoreAPI.economy();
				if (!eco.isAvailable()) {
					return;
				}
				long scale = 1;
				for (int i = 0; i < eco.fractionDigits(); i++) {
					scale *= 10;
				}
				try {
					eco.deposit(playerId, Math.multiplyExact(wholeCoins, scale), MejtaQuests.ID, reason);
				} catch (RuntimeException e) {
					MejtaQuests.log().warn("Could not pay community event coins to {}", playerName, e);
				}
			}
		};
	}

	public boolean isEnabled() {
		return config.get(QuestSettings.ENABLED) && config.get(QuestSettings.COMMUNITY_ENABLED);
	}

	public boolean isBossBarEnabled() {
		return isEnabled() && config.get(QuestSettings.COMMUNITY_BOSSBAR);
	}

	public long nowMillis() {
		return clock.millis();
	}

	public static EventTemplate templateById(String id) {
		if (id == null) {
			return null;
		}
		for (EventTemplate t : TEMPLATES) {
			if (t.eventId().equals(id)) {
				return t;
			}
		}
		return null;
	}

	/** Returns the current state, starting a vote if there has never been one. */
	public synchronized GoalState currentGoal() {
		if (cachedState == null) {
			cachedState = dataStore.read(STORE_KEY).map(GoalState::fromJson).orElse(null);
		}
		if (cachedState == null) {
			cachedState = idleState(nowMillis());
		}
		return cachedState;
	}

	private static GoalState idleState(long now) {
		return new GoalState(Phase.IDLE, "round-0", 0, 0, now, List.of(), Map.of(), "", "", QuestType.MINING, "any", 0, 1,
				Map.of(), false);
	}

	/** Called periodically (every couple of seconds) and on server start to advance the vote/event cycle. */
	public synchronized void tick(MinecraftServer server) {
		if (!isEnabled()) {
			bossBarBridge.remove(BOSSBAR_ID);
			return;
		}
		long now = nowMillis();
		GoalState state = currentGoal();
		if (state.phase() == Phase.IDLE || (state.phase() != Phase.VOTING && state.phase() != Phase.ACTIVE
				&& now >= state.nextVoteMillis())) {
			if (state.phase() == Phase.IDLE || now >= state.nextVoteMillis()) {
				// Do not burn the vote window while nobody is online; start when a player joins.
				if (server == null || !server.getPlayerList().getPlayers().isEmpty()) {
					startVoting(server, now);
				}
			}
		} else if (state.phase() == Phase.VOTING && now >= state.voteEndMillis()) {
			finishVote(server, now);
		} else if (state.phase() == Phase.ACTIVE && now >= state.eventEndMillis()) {
			expireEvent(server, now);
		}
		syncBossBar(server);
	}

	private synchronized void startVoting(MinecraftServer server, long now) {
		List<EventTemplate> pool = new ArrayList<>(TEMPLATES);
		// Deterministic per cycle so a restart during voting keeps the same five options.
		long seed = now / Math.max(1, config.get(QuestSettings.COMMUNITY_VOTE_MINUTES)) + (roundCounter++);
		Collections.shuffle(pool, new Random(seed));
		List<String> options = pool.stream().limit(VOTE_OPTIONS).map(EventTemplate::eventId).toList();
		GoalState next = new GoalState(Phase.VOTING, "round-" + now, now + config.get(QuestSettings.COMMUNITY_VOTE_MINUTES) * MINUTE, 0, now,
				options, Map.of(), "", "", QuestType.MINING, "any", 0, 1, Map.of(), false);
		persist(next);
		broadcastVote(server, next);
	}

	private synchronized void finishVote(MinecraftServer server, long now) {
		GoalState state = currentGoal();
		if (state.phase() != Phase.VOTING || state.options().isEmpty()) {
			startVoting(server, now);
			return;
		}
		int[] counts = new int[state.options().size()];
		for (int choice : state.votes().values()) {
			if (choice >= 0 && choice < counts.length) {
				counts[choice]++;
			}
		}
		int best = 0;
		for (int i = 1; i < counts.length; i++) {
			if (counts[i] > counts[best]) {
				best = i;
			}
		}
		EventTemplate template = templateById(state.options().get(best));
		if (template == null) {
			template = TEMPLATES.get(0);
		}
		GoalState next = new GoalState(Phase.ACTIVE, state.roundId(), 0, now + config.get(QuestSettings.COMMUNITY_EVENT_MINUTES) * MINUTE,
				state.nextVoteMillis(), state.options(), state.votes(), template.eventId(), template.title(), template.type(),
				template.targetFilter(), 0, template.targetAmount(), Map.of(), false);
		persist(next);
		visitedBiomes.clear();
		trackedBiomeRound = next.roundId();
		int winningVotes = counts[best];
		int totalVotes = 0;
		for (int count : counts) {
			totalVotes += count;
		}
		if (server != null) {
			String voteText = totalVotes == 0 ? "No votes were cast"
					: "Won the vote with " + winningVotes + "/" + totalVotes + " vote" + (totalVotes == 1 ? "" : "s");
			server.getPlayerList().broadcastSystemMessage(Component.literal("[Community Event] ").withStyle(ChatFormatting.GOLD)
					.append(Component.literal(template.title()).withStyle(ChatFormatting.AQUA))
					.append(Component.literal(" started! (" + voteText + ") " + template.instructions() + " Ends in "
							+ config.get(QuestSettings.COMMUNITY_EVENT_MINUTES) + " minutes.").withStyle(ChatFormatting.GRAY)), false);
		}
		syncBossBar(server);
	}

	private synchronized void expireEvent(MinecraftServer server, long now) {
		GoalState state = currentGoal();
		if (state.phase() != Phase.ACTIVE) {
			return;
		}
		long nextVote = now + config.get(QuestSettings.COMMUNITY_COOLDOWN_MINUTES) * MINUTE;
		GoalState expired = new GoalState(Phase.EXPIRED, state.roundId(), 0, now, nextVote, state.options(), state.votes(), state.eventId(),
				state.title(), state.type(), state.targetFilter(), state.progress(), state.targetAmount(), state.contributors(), false);
		persist(expired);
		broadcast(server, Component.literal("[Community Event] ").withStyle(ChatFormatting.GOLD)
				.append(Component.literal(state.title()).withStyle(ChatFormatting.AQUA))
				.append(Component.literal(" expired at " + state.progress() + "/" + state.targetAmount() + " progress. No rewards this time.")
						.withStyle(ChatFormatting.RED)));
		syncBossBar(server);
	}

	private void persist(GoalState state) {
		cachedState = state;
		dataStore.write(STORE_KEY, state.toJson());
	}

	/** Casts or changes a player's vote for option {@code option} (1-based). @return whether it counted */
	public synchronized boolean vote(UUID player, int option) {
		if (player == null) {
			return false;
		}
		GoalState state = currentGoal();
		if (state.phase() != Phase.VOTING || option < 1 || option > state.options().size()) {
			return false;
		}
		Map<UUID, Integer> votes = new LinkedHashMap<>(state.votes());
		votes.put(player, option - 1);
		persist(state.withVotes(votes));
		return true;
	}

	/**
	 * Parses a plain chat vote message such as {@code 1}, {@code vote 1}, {@code v 1} or {@code !1}.
	 * @return the 1-based option, or {@code null} when the message is not a vote
	 */
	public static Integer parseVoteChoice(String text, int optionCount) {
		if (text == null || optionCount <= 0) {
			return null;
		}
		String clean = text.trim().toLowerCase(Locale.ROOT);
		while (clean.startsWith("!")) {
			clean = clean.substring(1).trim();
		}
		if (clean.startsWith("#")) {
			clean = clean.substring(1).trim();
		}
		if (clean.startsWith("vote ")) {
			clean = clean.substring(5).trim();
		} else if (clean.startsWith("v ")) {
			clean = clean.substring(2).trim();
		}
		if (clean.isEmpty() || clean.length() > 6 || !clean.chars().allMatch(Character::isDigit)) {
			return null;
		}
		try {
			int choice = Integer.parseInt(clean);
			return choice >= 1 && choice <= optionCount ? choice : null;
		} catch (NumberFormatException e) {
			return null;
		}
	}

	/**
	 * Abandons the current vote/event and immediately opens a fresh 5-minute vote with new options.
	 * Used by {@code /quests admin event restart}.
	 */
	public synchronized void restart(MinecraftServer server) {
		if (!isEnabled()) {
			return;
		}
		visitedBiomes.clear();
		startVoting(server, nowMillis());
		syncBossBar(server);
	}

	/** Called when a player joins: opens a vote if one is due while players are online, then shows the status. */
	public synchronized void onPlayerJoin(ServerPlayer player) {
		if (player != null && player.level() != null) {
			tick(player.level().getServer());
		}
		sendStatus(player);
	}

	public List<EventTemplate> voteOptions() {
		GoalState state = currentGoal();
		List<EventTemplate> out = new ArrayList<>();
		for (String id : state.options()) {
			EventTemplate t = templateById(id);
			if (t != null) {
				out.add(t);
			}
		}
		return out;
	}

	/** Records a unique-per-player biome visit toward an active {@link QuestType#BIOME_EXPLORE} event. */
	public synchronized boolean recordBiomeVisit(UUID playerId, String playerName, String biomeId, MinecraftServer server) {
		if (!isEnabled() || playerId == null || biomeId == null || biomeId.isBlank()) {
			return false;
		}
		GoalState state = currentGoal();
		if (state.phase() != Phase.ACTIVE || state.type() != QuestType.BIOME_EXPLORE || !state.matchesTarget(biomeId)) {
			return false;
		}
		if (!state.roundId().equals(trackedBiomeRound)) {
			visitedBiomes.clear();
			trackedBiomeRound = state.roundId();
		}
		String normalized = biomeId.trim().toLowerCase(Locale.ROOT);
		Set<String> seen = visitedBiomes.computeIfAbsent(playerId, id -> ConcurrentHashMap.newKeySet());
		if (!seen.add(normalized)) {
			return false;
		}
		return recordProgress(playerId, playerName, QuestType.BIOME_EXPLORE, normalized, 1, server);
	}

	/** Backwards-compatible biome visit without a player name. */
	public boolean recordBiomeVisit(UUID playerId, String biomeId, MinecraftServer server) {
		return recordBiomeVisit(playerId, null, biomeId, server);
	}

	/**
	 * Advances the active community event if {@code type} and {@code targetId} match, crediting
	 * {@code playerId}.
	 *
	 * @return {@code true} if this call completed the event for the first time
	 */
	public synchronized boolean recordProgress(UUID playerId, String playerName, QuestType type, String targetId, int delta,
			MinecraftServer server) {
		if (!isEnabled() || type == null || delta <= 0 || targetId == null || targetId.isBlank()) {
			return false;
		}
		GoalState state = currentGoal();
		if (state.phase() != Phase.ACTIVE || state.type() != type || !state.matchesTarget(targetId)) {
			return false;
		}
		int remaining = state.targetAmount() - state.progress();
		if (remaining <= 0) {
			return false;
		}
		int gained = Math.min(delta, remaining);
		Map<UUID, Contribution> contributions = new LinkedHashMap<>(state.contributors());
		if (playerId != null) {
			Contribution old = contributions.get(playerId);
			String name = playerName != null && !playerName.isBlank() ? playerName : (old == null ? "Player" : old.name());
			contributions.put(playerId, new Contribution(name, (old == null ? 0 : old.amount()) + gained));
		}
		int nextProgress = state.progress() + gained;
		boolean completedNow = nextProgress >= state.targetAmount();
		if (completedNow) {
			GoalState completed = state.withProgress(state.targetAmount(), contributions, true).withPhase(Phase.COMPLETED);
			GoalState withNext = new GoalState(completed.phase(), completed.roundId(), 0, completed.eventEndMillis(),
					clock.millis() + config.get(QuestSettings.COMMUNITY_COOLDOWN_MINUTES) * MINUTE, completed.options(), completed.votes(),
					completed.eventId(), completed.title(), completed.type(), completed.targetFilter(), completed.progress(),
					completed.targetAmount(), completed.contributors(), true);
			try {
				dataStore.writeNow(STORE_KEY, withNext.toJson());
			} catch (IOException e) {
				log.error("Failed to durably persist community event completion '{}'; rewards withheld to prevent duplication",
						state.eventId(), e);
				return false;
			}
			cachedState = withNext;
			triggerCompletionRewards(withNext, server);
			syncBossBar(server);
			return true;
		}
		GoalState next = state.withProgress(nextProgress, contributions, false);
		persist(next);
		syncBossBar(server);
		return false;
	}

	/** Backwards-compatible progress call without a contributing player. */
	public boolean recordProgress(QuestType type, String targetId, int delta, MinecraftServer server) {
		return recordProgress(null, null, type, targetId, delta, server);
	}

	/** Formats the configured crate reward command with {@code {crate}} and optional {@code {player}}. */
	public String formattedRewardCommand(String playerName) {
		String crate = configuredCrate();
		String cmd = config.get(QuestSettings.COMMUNITY_REWARD_COMMAND);
		if (cmd == null || cmd.isBlank()) {
			return "crates give " + (playerName == null ? "{player}" : playerName) + " " + crate + " 1";
		}
		String trimmed = cmd.trim();
		while (trimmed.startsWith("/")) {
			trimmed = trimmed.substring(1).trim();
		}
		return trimmed.replace("{crate}", crate).replace("{player}", playerName == null ? "{player}" : playerName);
	}

	public String formattedRewardCommand() {
		return formattedRewardCommand("{player}");
	}

	public String configuredCrate() {
		String crate = config.get(QuestSettings.COMMUNITY_REWARD_CRATE);
		return crate == null || crate.isBlank() ? "heroic" : crate.trim().toLowerCase(Locale.ROOT);
	}

	public void syncBossBar(MinecraftServer server) {
		if (!isBossBarEnabled() || server == null) {
			bossBarBridge.remove(BOSSBAR_ID);
			return;
		}
		GoalState state = currentGoal();
		Component title;
		float progress;
		BossEvent.BossBarColor color;
		switch (state.phase()) {
			case VOTING -> {
				long left = Math.max(0, state.voteEndMillis() - nowMillis());
				title = Component.literal("Community Event Vote: ").withStyle(ChatFormatting.AQUA)
						.append(Component.literal("pick one in chat (" + formatTime(left) + ")").withStyle(ChatFormatting.WHITE));
				progress = 1.0f;
				color = BossEvent.BossBarColor.YELLOW;
			}
			case ACTIVE -> {
				long left = Math.max(0, state.eventEndMillis() - nowMillis());
				title = Component.literal("Community Event: ").withStyle(ChatFormatting.AQUA)
						.append(Component.literal(state.title()).withStyle(ChatFormatting.GOLD))
						.append(Component.literal(" [" + state.progress() + "/" + state.targetAmount() + "] " + formatTime(left))
								.withStyle(ChatFormatting.WHITE));
				progress = state.fraction();
				color = BossEvent.BossBarColor.BLUE;
			}
			case COMPLETED -> {
				title = Component.literal("Community Event Complete: ").withStyle(ChatFormatting.GREEN)
						.append(Component.literal(state.title()).withStyle(ChatFormatting.GOLD));
				progress = 1.0f;
				color = BossEvent.BossBarColor.GREEN;
			}
			case EXPIRED -> {
				long left = Math.max(0, state.nextVoteMillis() - nowMillis());
				title = Component.literal("Community Event ended — next vote in " + formatTime(left)).withStyle(ChatFormatting.GRAY);
				progress = 1.0f;
				color = BossEvent.BossBarColor.WHITE;
			}
			default -> {
				title = Component.literal("Community Events starting soon...").withStyle(ChatFormatting.GRAY);
				progress = 1.0f;
				color = BossEvent.BossBarColor.WHITE;
			}
		}
		bossBarBridge.show(server, BOSSBAR_ID, title, progress, color);
	}

	public void clearBossBar() {
		bossBarBridge.remove(BOSSBAR_ID);
	}

	public void onConfigReload(MinecraftServer server) {
		syncBossBar(server);
	}

	public void onServerStarted(MinecraftServer server) {
		tick(server);
	}

	private int minContributionPercent() {
		int value = config.get(QuestSettings.COMMUNITY_MIN_CONTRIBUTION_PERCENT);
		return Math.max(0, Math.min(100, value));
	}

	/** Whether a contributor reached the minimum share of the total work needed for rewards. */
	public static boolean meetsMinimum(Contribution contribution, long totalWork, int minPercent) {
		if (contribution == null || contribution.amount() <= 0 || totalWork <= 0) {
			return false;
		}
		if (minPercent <= 0) {
			return true;
		}
		return (double) contribution.amount() * 100.0 >= (double) totalWork * minPercent;
	}

	/** Contributors eligible for keys and coins: anyone at or above {@code minPercent} of the total work. */
	public static Map<UUID, Contribution> eligibleContributors(Map<UUID, Contribution> contributors, int minPercent) {
		Map<UUID, Contribution> out = new LinkedHashMap<>();
		if (contributors == null || contributors.isEmpty()) {
			return out;
		}
		long totalWork = 0;
		for (Contribution c : contributors.values()) {
			totalWork += Math.max(0, c.amount());
		}
		if (totalWork <= 0) {
			return out;
		}
		for (Map.Entry<UUID, Contribution> e : contributors.entrySet()) {
			if (meetsMinimum(e.getValue(), totalWork, minPercent)) {
				out.put(e.getKey(), e.getValue());
			}
		}
		return out;
	}

	private void triggerCompletionRewards(GoalState completedGoal, MinecraftServer server) {
		String crateId = configuredCrate();
		int minPercent = minContributionPercent();
		Map<UUID, Contribution> eligible = eligibleContributors(completedGoal.contributors(), minPercent);
		List<Map.Entry<UUID, Contribution>> ranked = new ArrayList<>(eligible.entrySet());
		ranked.sort(Comparator.<Map.Entry<UUID, Contribution>>comparingLong(e -> e.getValue().amount()).reversed()
				.thenComparing(e -> e.getValue().name()));
		int top = Math.min(TOP_KEY_WINNERS, ranked.size());
		for (int i = 0; i < top; i++) {
			Contribution c = ranked.get(i).getValue();
			if (c.amount() > 0) {
				rewardSink.giveCrate(server, c.name(), crateId, formattedRewardCommand(c.name()));
			}
		}
		long pool = Math.max(0, config.get(QuestSettings.COMMUNITY_MONEY_POOL));
		if (pool > 0 && !eligible.isEmpty()) {
			Map<UUID, Long> shares = splitPool(eligible, pool);
			for (Map.Entry<UUID, Long> e : shares.entrySet()) {
				Contribution c = eligible.get(e.getKey());
				if (c != null && e.getValue() > 0) {
					rewardSink.giveMoney(server, e.getKey(), c.name(), e.getValue(), "community event: " + completedGoal.eventId());
				}
			}
		}
		StringBuilder winners = new StringBuilder();
		for (int i = 0; i < top; i++) {
			if (i > 0) {
				winners.append(", ");
			}
			winners.append(ranked.get(i).getValue().name()).append(" (").append(ranked.get(i).getValue().amount()).append(')');
		}
		int ineligible = completedGoal.contributors().size() - eligible.size();
		String message = "Community event completed: " + completedGoal.title() + "! Top contributors: "
				+ (winners.isEmpty() ? "none (nobody reached the " + minPercent + "% minimum)" : winners)
				+ (pool > 0 && !eligible.isEmpty() ? "; coin pool " + pool + " split by contribution among eligible players." : ".")
				+ (ineligible > 0 ? " " + ineligible + " contributor(s) below " + minPercent + "% got no reward." : "");
		broadcast(server, Component.literal("[Community Event] ").withStyle(ChatFormatting.GOLD)
				.append(Component.literal(message).withStyle(ChatFormatting.GREEN)));
		notificationPublisher.accept(Notification.builder(MejtaQuests.ID, NOTIFY_CHANNEL)
				.severity(Severity.INFO)
				.title("Community Event Completed!")
				.message(message)
				.field("round", completedGoal.roundId())
				.field("event", completedGoal.title())
				.field("reward", crateId)
				.field("contributors", completedGoal.contributors().size())
				.field("eligible", eligible.size())
				.build());
	}

	/** Splits {@code pool} whole units among contributors in proportion to their contribution (largest remainder). */
	public static Map<UUID, Long> splitPool(Map<UUID, Contribution> contributors, long pool) {
		Map<UUID, Long> out = new LinkedHashMap<>();
		if (contributors == null || contributors.isEmpty() || pool <= 0) {
			return out;
		}
		long total = 0;
		for (Contribution c : contributors.values()) {
			total += Math.max(0, c.amount());
		}
		if (total <= 0) {
			return out;
		}
		List<Map.Entry<UUID, Contribution>> entries = new ArrayList<>(contributors.entrySet());
		long assigned = 0;
		Map<UUID, Double> remainders = new LinkedHashMap<>();
		for (Map.Entry<UUID, Contribution> e : entries) {
			double exact = (double) pool * Math.max(0, e.getValue().amount()) / total;
			long base = (long) Math.floor(exact);
			out.put(e.getKey(), base);
			assigned += base;
			remainders.put(e.getKey(), exact - base);
		}
		long left = pool - assigned;
		entries.sort(Comparator.<Map.Entry<UUID, Contribution>>comparingDouble(e -> remainders.getOrDefault(e.getKey(), 0.0)).reversed()
				.thenComparing(e -> e.getValue().name()));
		for (int i = 0; left > 0 && i < entries.size(); i++, left--) {
			UUID id = entries.get(i).getKey();
			out.put(id, out.getOrDefault(id, 0L) + 1);
		}
		return out;
	}

	private void broadcastVote(MinecraftServer server, GoalState state) {
		if (server == null) {
			return;
		}
		server.getPlayerList().broadcastSystemMessage(Component.literal("[Community Event] ").withStyle(ChatFormatting.GOLD)
				.append(Component.literal("Vote for the next community event ("
						+ config.get(QuestSettings.COMMUNITY_VOTE_MINUTES)
						+ " minutes)! Type the number (1-5) in chat, click an option, or use /quests vote <number>:")
						.withStyle(ChatFormatting.GREEN)), false);
		for (int i = 0; i < state.options().size(); i++) {
			EventTemplate t = templateById(state.options().get(i));
			if (t != null) {
				server.getPlayerList().broadcastSystemMessage(voteOptionLine(i, t), false);
			}
		}
	}

	private MutableComponent voteOptionLine(int index, EventTemplate template) {
		String command = "/quests vote " + (index + 1);
		return Component.literal("[" + (index + 1) + "] ").withStyle(style -> style.withColor(ChatFormatting.YELLOW)
				.withClickEvent(new ClickEvent.RunCommand(command))
				.withHoverEvent(new HoverEvent.ShowText(Component.literal("Vote for " + template.title()))))
				.append(Component.literal(template.title()).withStyle(ChatFormatting.AQUA))
				.append(Component.literal(" — " + template.instructions()).withStyle(ChatFormatting.GRAY));
	}

	private void broadcast(MinecraftServer server, Component message) {
		if (server != null) {
			server.getPlayerList().broadcastSystemMessage(message, false);
		}
	}

	public static String formatTime(long millis) {
		long seconds = Math.max(0, millis / 1000);
		long m = seconds / 60;
		long s = seconds % 60;
		return m > 0 ? m + "m " + s + "s" : s + "s";
	}

	/** Sends the current state/voting prompt to one player, e.g. when they join. */
	public void sendStatus(ServerPlayer player) {
		if (!isEnabled() || player == null) {
			return;
		}
		GoalState state = currentGoal();
		if (state.phase() == Phase.VOTING) {
			player.sendSystemMessage(Component.literal("[Community Event] Voting is open for " + formatTime(state.voteEndMillis() - nowMillis())
					+ ": type 1-" + state.options().size() + " in chat or click an option.").withStyle(ChatFormatting.AQUA));
			for (int i = 0; i < state.options().size(); i++) {
				EventTemplate t = templateById(state.options().get(i));
				if (t != null) {
					player.sendSystemMessage(voteOptionLine(i, t));
				}
			}
		} else if (state.phase() == Phase.ACTIVE) {
			player.sendSystemMessage(Component.literal("[Community Event] " + state.title() + " [" + state.progress() + "/" + state.targetAmount()
					+ "], ends in " + formatTime(state.eventEndMillis() - nowMillis()) + ".").withStyle(ChatFormatting.AQUA));
		}
	}
}
