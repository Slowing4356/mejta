package com.mejta.mejtacore.ranks;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;

import com.mejta.mejtacore.api.MejtaCoreAPI;
import com.mejta.mejtacore.api.audit.AuditActor;
import com.mejta.mejtacore.api.audit.AuditEntry;
import com.mejta.mejtacore.api.chat.TextFormatter;
import com.mejta.mejtacore.api.config.ConfigHandle;
import com.mejta.mejtacore.api.rank.Rank;
import com.mejta.mejtacore.api.rank.RankListener;
import com.mejta.mejtacore.api.rank.RankService;
import com.mejta.mejtacore.api.storage.DataStore;
import com.mejta.mejtacore.core.CoreSettings;
import com.mejta.mejtacore.core.MejtaCore;
import com.mejta.mejtacore.logging.Diagnostics;
import com.mejta.mejtacore.logging.MejtaLog;
import com.mejta.mejtacore.permissions.PermissionRegistry;
import com.mejta.mejtacore.storage.RecordLogs;

/**
 * {@link RankService} implementation backed by the configurable {@code ranks} list in {@code mejtacore.json} and
 * per-player assignments in {@code mejta-data/mejtacore/store/ranks/<uuid>.json}.
 */
public final class Ranks implements RankService {
	private static final Ranks INSTANCE = new Ranks();
	private static final String FOLDER = "ranks";
	private static final int CHECK_TICKS = 20 * 60;

	private final Map<UUID, Optional<RankRecord>> cache = new ConcurrentHashMap<>();
	private final List<RankListener> listeners = new CopyOnWriteArrayList<>();
	private volatile Map<String, Rank> configured = indexRanks(CoreSettings.defaultRanks());
	private volatile List<Rank> ordered = sortRanks(configured);
	private volatile String defaultRankId = "free";
	private volatile ConfigHandle config;
	private volatile DataStore store;

	private Ranks() {
	}

	public static Ranks get() {
		return INSTANCE;
	}

	/** Common init: loads configured ranks, watches config changes, schedules playtime checks. */
	public static void register(ConfigHandle coreConfig) {
		INSTANCE.config = coreConfig;
		INSTANCE.reloadFromConfig();
		coreConfig.addChangeListener(INSTANCE::reloadFromConfig);
		ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> INSTANCE.checkPlaytime(handler.player));
		ServerTickEvents.END_SERVER_TICK.register(server -> {
			if (server.getTickCount() % CHECK_TICKS == 0) {
				for (ServerPlayer player : List.copyOf(server.getPlayerList().getPlayers())) {
					INSTANCE.checkPlaytime(player);
				}
			}
		});
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> INSTANCE.cache.clear());
	}

	/** Loads rank definitions from {@code mejtacore.json}. Package-visible for unit testing. */
	public void loadRanks(List<Rank> rankList, String preferredDefaultId) {
		List<Rank> effective = (rankList == null || rankList.isEmpty()) ? CoreSettings.defaultRanks() : rankList;
		Map<String, Rank> map = indexRanks(effective);
		List<Rank> sorted = sortRanks(map);
		String defId = preferredDefaultId == null ? "" : preferredDefaultId.trim().toLowerCase(Locale.ROOT);
		if (!map.containsKey(defId)) {
			defId = sorted.getFirst().id();
		}
		this.configured = map;
		this.ordered = sorted;
		this.defaultRankId = defId;
	}

	private void reloadFromConfig() {
		ConfigHandle c = config;
		if (c == null) {
			return;
		}
		List<Rank> parsed = new ArrayList<>();
		Optional<JsonElement> raw = c.raw(CoreSettings.RANKS_SECTION);
		if (raw.isPresent() && raw.get().isJsonArray()) {
			JsonArray arr = raw.get().getAsJsonArray();
			for (JsonElement el : arr) {
				Rank.fromJson(el).ifPresent(parsed::add);
			}
		}
		if (parsed.isEmpty()) {
			Diagnostics.warn(MejtaCore.MOD_ID, "No valid ranks found in mejtacore.json; using defaults (free, basic, plus, nitro)");
			parsed = CoreSettings.defaultRanks();
		}
		loadRanks(parsed, c.get(CoreSettings.RANKS_DEFAULT));
	}

	private static Map<String, Rank> indexRanks(List<Rank> list) {
		Map<String, Rank> map = new LinkedHashMap<>();
		for (Rank r : list) {
			map.put(r.id(), r);
		}
		return Map.copyOf(map);
	}

	private static List<Rank> sortRanks(Map<String, Rank> map) {
		List<Rank> list = new ArrayList<>(map.values());
		list.sort(Comparator.comparingInt(Rank::weight).thenComparing(Rank::id));
		return List.copyOf(list);
	}

	// ---------------------------------------------------------------- API

	@Override
	public Rank rank(UUID player) {
		if (player == null) {
			return defaultRank();
		}
		Optional<RankRecord> rec = record(player);
		if (rec.isEmpty()) {
			return defaultRank();
		}
		return resolveRankId(rec.get().rankId()).orElseGet(this::defaultRank);
	}

	@Override
	public Rank defaultRank() {
		Rank def = configured.get(defaultRankId);
		return def != null ? def : ordered.getFirst();
	}

	@Override
	public Optional<Rank> findRank(String id) {
		if (id == null || id.isBlank()) {
			return Optional.empty();
		}
		return Optional.ofNullable(configured.get(id.trim().toLowerCase(Locale.ROOT)));
	}

	private Optional<Rank> resolveRankId(String id) {
		Optional<Rank> direct = findRank(id);
		if (direct.isPresent()) {
			return direct;
		}
		String mapped = RankRecord.mapLegacyId(id.toLowerCase(Locale.ROOT), ordered, defaultRankId);
		return findRank(mapped);
	}

	@Override
	public List<Rank> ranks() {
		return ordered;
	}

	@Override
	public List<Rank> inheritanceChain(Rank rank) {
		if (rank == null) {
			return List.of(defaultRank());
		}
		List<Rank> chain = new ArrayList<>();
		Set<String> seen = new HashSet<>();
		Rank current = rank;
		while (current != null && seen.add(current.id())) {
			chain.add(current);
			String parentId = current.parent();
			current = parentId == null ? null : configured.get(parentId);
		}
		return List.copyOf(chain);
	}

	@Override
	public boolean inherits(Rank rank, String ancestorId) {
		if (rank == null || ancestorId == null || ancestorId.isBlank()) {
			return false;
		}
		String target = ancestorId.trim().toLowerCase(Locale.ROOT);
		for (Rank step : inheritanceChain(rank)) {
			if (step.id().equals(target)) {
				return true;
			}
		}
		return false;
	}

	@Override
	public boolean atLeast(UUID player, String rankId) {
		if (rankId == null || rankId.isBlank()) {
			return false;
		}
		Rank current = rank(player);
		String targetId = rankId.trim().toLowerCase(Locale.ROOT);
		if (inherits(current, targetId)) {
			return true;
		}
		Optional<Rank> target = resolveRankId(targetId);
		return target.isPresent() && current.weight() >= target.get().weight();
	}

	@Override
	public Set<String> effectivePermissions(Rank rank) {
		List<Rank> chain = inheritanceChain(rank);
		Set<String> granted = new LinkedHashSet<>();
		// Apply from root ancestor down to child so child overrides parent
		for (int i = chain.size() - 1; i >= 0; i--) {
			for (String perm : chain.get(i).permissions()) {
				if (perm.startsWith("-")) {
					granted.remove(perm.substring(1));
				} else {
					granted.add(perm);
				}
			}
		}
		return Set.copyOf(granted);
	}

	@Override
	public Component prefix(Rank rank) {
		if (rank == null || rank.prefix().isEmpty()) {
			return Component.empty();
		}
		return TextFormatter.format(rank.prefix());
	}

	@Override
	public int playtimeHours() {
		ConfigHandle c = config;
		return c == null ? 0 : c.get(CoreSettings.RANKS_PLAYTIME_HOURS);
	}

	@Override
	public String playtimeRankId() {
		ConfigHandle c = config;
		return c == null ? "basic" : c.get(CoreSettings.RANKS_PLAYTIME_RANK).trim().toLowerCase(Locale.ROOT);
	}

	@Override
	public boolean setRank(MinecraftServer server, AuditActor actor, UUID player, String playerName, String rankId, String source) {
		Optional<Rank> found = findRank(rankId);
		if (found.isEmpty()) {
			return false;
		}
		set(server, actor, player, playerName, found.get(), source);
		return true;
	}

	@Override
	public void clearRank(MinecraftServer server, AuditActor actor, UUID player, String playerName) {
		clear(server, actor, player, playerName);
	}

	@Override
	public void addRankListener(RankListener listener) {
		listeners.add(listener);
	}

	// ---------------------------------------------------------------- staff / internal

	public Optional<RankRecord> record(UUID player) {
		return cache.computeIfAbsent(player, id -> {
			try {
				Optional<RankRecord> loaded = store().read(DataStore.playerKey(FOLDER, id)).flatMap(RankRecord::fromJson);
				if (loaded.isPresent()) {
					RankRecord rec = loaded.get();
					if (findRank(rec.rankId()).isEmpty()) {
						String migrated = RankRecord.mapLegacyId(rec.rankId(), ordered, defaultRankId);
						if (!migrated.equals(rec.rankId()) && findRank(migrated).isPresent()) {
							RankRecord updated = new RankRecord(migrated, rec.name(), rec.source(), rec.sinceMillis());
							store().write(DataStore.playerKey(FOLDER, id), updated.toJson());
							MejtaLog.CORE.info("[ranks] Auto-migrated legacy rank '{}' -> '{}' for {} ({})",
									rec.rankId(), migrated, rec.name().isEmpty() ? id : rec.name(), id);
							return Optional.of(updated);
						}
					}
				}
				return loaded;
			} catch (RuntimeException e) {
				Diagnostics.error(MejtaCore.MOD_ID, "Could not read the rank of " + id, e);
				return Optional.empty();
			}
		});
	}

	/** For unit tests without a running server/dataStore. */
	public void setCachedForTest(UUID player, RankRecord record) {
		if (record == null) {
			cache.remove(player);
		} else {
			cache.put(player, Optional.of(record));
		}
	}

	public Map<UUID, RankRecord> all() {
		Map<UUID, RankRecord> out = new LinkedHashMap<>();
		for (String key : store().keys(FOLDER)) {
			String id = key.substring(key.lastIndexOf('/') + 1);
			try {
				UUID uuid = UUID.fromString(id);
				record(uuid).ifPresent(r -> out.put(uuid, r));
			} catch (IllegalArgumentException ignored) {
				// not a player file
			}
		}
		return out;
	}

	public void set(MinecraftServer server, AuditActor actor, UUID player, String name, Rank rank, String source) {
		Rank before = rank(player);
		RankRecord record = new RankRecord(rank.id(), name, source, System.currentTimeMillis());
		store().write(DataStore.playerKey(FOLDER, player), record.toJson());
		cache.put(player, Optional.of(record));
		MejtaCoreAPI.audit().record(AuditEntry.builder(MejtaCore.MOD_ID, "rank.set").actor(actor).target(player, name)
				.detail("rank", rank.id()).detail("before", before.id()).detail("source", source).build(),
				PermissionRegistry.RANKS_MANAGE);
		MejtaLog.CORE.info("[ranks] {} set the rank of {} to {} ({})", actor.name(), name, rank.displayName(), source);
		changed(server, player, before, rank);
	}

	public void clear(MinecraftServer server, AuditActor actor, UUID player, String name) {
		Rank before = rank(player);
		store().delete(DataStore.playerKey(FOLDER, player));
		cache.put(player, Optional.empty());
		MejtaCoreAPI.audit().record(AuditEntry.builder(MejtaCore.MOD_ID, "rank.clear").actor(actor).target(player, name)
				.detail("before", before.id()).build(), PermissionRegistry.RANKS_MANAGE);
		changed(server, player, before, defaultRank());
	}

	public static long playtimeTicks(ServerPlayer player) {
		return player.getStats().getValue(Stats.CUSTOM.get(Stats.PLAY_TIME));
	}

	void checkPlaytime(ServerPlayer player) {
		int hours = playtimeHours();
		String targetId = playtimeRankId();
		if (hours <= 0 || targetId.isEmpty() || !RankRecord.mayEarn(record(player.getUUID()))
				|| playtimeTicks(player) < RankRecord.earnTicks(hours)) {
			return;
		}
		Optional<Rank> earned = findRank(targetId);
		if (earned.isEmpty() || earned.get().id().equals(defaultRank().id())) {
			return;
		}
		set(player.level().getServer(), AuditActor.system(MejtaCore.MOD_ID), player.getUUID(), player.getGameProfile().name(),
				earned.get(), RankRecord.PLAYTIME);
		player.sendSystemMessage(Component.literal("You have played " + hours + " hours and earned the ")
				.withStyle(ChatFormatting.GREEN)
				.append(prefix(earned.get()).getString().isEmpty()
						? Component.literal(earned.get().displayName()).withStyle(ChatFormatting.GOLD)
						: prefix(earned.get()))
				.append(Component.literal(" rank. Thanks for being part of the server!").withStyle(ChatFormatting.GREEN)));
	}

	private void changed(MinecraftServer server, UUID player, Rank before, Rank after) {
		ServerPlayer online = server == null ? null : server.getPlayerList().getPlayer(player);
		if (online != null) {
			server.getCommands().sendCommands(online);
		}
		if (before.id().equals(after.id())) {
			return;
		}
		for (RankListener listener : listeners) {
			try {
				listener.onRankChange(player, before, after);
			} catch (RuntimeException e) {
				Diagnostics.error(MejtaCore.MOD_ID, "A rank listener failed", e);
			}
		}
	}

	private DataStore store() {
		DataStore s = store;
		if (s == null) {
			s = RecordLogs.dataStore(MejtaCore.MOD_ID);
			store = s;
		}
		return s;
	}
}
