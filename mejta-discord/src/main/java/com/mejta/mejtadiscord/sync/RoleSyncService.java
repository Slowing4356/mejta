package com.mejta.mejtadiscord.sync;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Function;
import java.util.function.Supplier;

import org.slf4j.Logger;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import com.mejta.mejtacore.api.MejtaCoreAPI;
import com.mejta.mejtacore.api.audit.AuditActor;
import com.mejta.mejtacore.api.metrics.Metrics;
import com.mejta.mejtacore.api.rank.Rank;
import com.mejta.mejtacore.api.rank.RankService;
import com.mejta.mejtacore.api.server.Scheduler;
import com.mejta.mejtadiscord.MejtaDiscord;
import com.mejta.mejtadiscord.net.DiscordRestClient;
import com.mejta.mejtadiscord.text.Redactor;
import com.mejta.mejtadiscord.text.WebhookUrls;

/**
 * Automatic Discord Role &lt;-&gt; MejtaCore Rank sync engine.
 *
 * <p>Resolves the highest-weight MejtaCore {@link Rank} matching a linked player's Discord roles (or
 * Discord Server Booster state via {@code premium_since} or {@code sync.booster_role_id}). Only ranks
 * granted by Discord are downgraded/revoked if the player loses their role or boost; higher
 * staff-assigned ranks are never overwritten.
 */
public final class RoleSyncService {
	public record SyncConfig(boolean enabled, String guildId, String boosterRoleId, String boosterRank,
			Map<String, String> roleMappings, int intervalMinutes) {
		public SyncConfig {
			guildId = guildId == null ? "" : guildId.strip();
			boosterRoleId = boosterRoleId == null ? "" : boosterRoleId.strip();
			boosterRank = boosterRank == null ? "" : boosterRank.strip().toLowerCase(Locale.ROOT);
			roleMappings = roleMappings == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(roleMappings));
		}

		public boolean isActive() {
			return enabled && !guildId.isEmpty() && (!roleMappings.isEmpty() || !boosterRank.isEmpty());
		}
	}

	public enum SyncAction {
		NO_CHANGE,
		SET_RANK,
		CLEAR_RANK
	}

	public record SyncDecision(SyncAction action, String targetRankId, String newSyncedRankId) {
	}

	private final LinkStore store;
	private final Supplier<DiscordRestClient> restSupplier;
	private final Supplier<SyncConfig> configSupplier;
	private final Supplier<MinecraftServer> serverSupplier;
	private final Logger log;
	private final Redactor redactor;
	private final Metrics.Counter syncCounter;
	private final Metrics.Counter changeCounter;

	private volatile ExecutorService executor;
	private volatile Scheduler.Task periodicTask;
	private volatile int scheduledIntervalMinutes = -1;

	public RoleSyncService(LinkStore store, Supplier<DiscordRestClient> restSupplier, Supplier<SyncConfig> configSupplier,
			Supplier<MinecraftServer> serverSupplier, Logger log, Redactor redactor) {
		this.store = Objects.requireNonNull(store, "store");
		this.restSupplier = Objects.requireNonNull(restSupplier, "restSupplier");
		this.configSupplier = Objects.requireNonNull(configSupplier, "configSupplier");
		this.serverSupplier = Objects.requireNonNull(serverSupplier, "serverSupplier");
		this.log = Objects.requireNonNull(log, "log");
		this.redactor = Objects.requireNonNull(redactor, "redactor");
		this.syncCounter = MejtaCoreAPI.metrics().counter(MejtaDiscord.ID, "role_syncs");
		this.changeCounter = MejtaCoreAPI.metrics().counter(MejtaDiscord.ID, "role_sync_changes");
	}

	// ---------------------------------------------------------------- pure mapping & resolution logic

	/**
	 * Parses {@code "roleId=rankId,roleId2=rankId2"} into an ordered map of roleId -&gt; lowercase rankId.
	 */
	public static Map<String, String> parseMappings(String raw) {
		Map<String, String> map = new LinkedHashMap<>();
		if (raw == null || raw.isBlank()) {
			return map;
		}
		for (String part : raw.split("[,;\\n]")) {
			String entry = part.strip();
			if (entry.isEmpty()) {
				continue;
			}
			int eq = entry.indexOf('=');
			if (eq <= 0 || eq == entry.length() - 1) {
				continue;
			}
			String roleId = entry.substring(0, eq).strip();
			String rankId = entry.substring(eq + 1).strip().toLowerCase(Locale.ROOT);
			if (WebhookUrls.isSnowflakeOrEmpty(roleId) && !roleId.isEmpty() && Rank.ID_PATTERN.matcher(rankId).matches()) {
				map.put(roleId, rankId);
			}
		}
		return map;
	}

	/**
	 * Parses a structured JSON object ({@code sync.role_map}) mapping Discord role snowflake IDs to
	 * lowercase MejtaCore rank IDs, e.g. {@code {"123456789": "plus", "987654321": "vip"}}.
	 */
	public static Map<String, String> parseRoleMapJson(JsonElement raw) {
		Map<String, String> map = new LinkedHashMap<>();
		if (raw == null || !raw.isJsonObject()) {
			return map;
		}
		JsonObject obj = raw.getAsJsonObject();
		for (Map.Entry<String, JsonElement> entry : obj.entrySet()) {
			if (entry.getKey() == null || entry.getValue() == null || !entry.getValue().isJsonPrimitive()
					|| !entry.getValue().getAsJsonPrimitive().isString()) {
				continue;
			}
			String roleId = entry.getKey().strip();
			String rankId = entry.getValue().getAsString().strip().toLowerCase(Locale.ROOT);
			if (!roleId.isEmpty() && WebhookUrls.isSnowflakeOrEmpty(roleId) && Rank.ID_PATTERN.matcher(rankId).matches()) {
				map.put(roleId, rankId);
			}
		}
		return map;
	}

	/**
	 * Merges legacy {@code sync.role_mappings} string entries with structured {@code sync.role_map} JSON object
	 * entries; {@code sync.role_map} takes priority if both define the same Discord role ID.
	 */
	public static Map<String, String> mergeMappings(String legacyMappings, Optional<JsonElement> roleMapJson) {
		Map<String, String> merged = new LinkedHashMap<>(parseMappings(legacyMappings));
		if (roleMapJson != null && roleMapJson.isPresent()) {
			merged.putAll(parseRoleMapJson(roleMapJson.get()));
		}
		return merged;
	}

	/** Validates {@code sync.role_mappings}: empty, or comma-separated {@code snowflake=rankId} pairs. */
	public static boolean isValidMappings(String raw) {
		if (raw == null || raw.isBlank()) {
			return true;
		}
		if (raw.length() > 2000) {
			return false;
		}
		for (String part : raw.split("[,;\\n]")) {
			String entry = part.strip();
			if (entry.isEmpty()) {
				continue;
			}
			int eq = entry.indexOf('=');
			if (eq <= 0 || eq == entry.length() - 1) {
				return false;
			}
			String roleId = entry.substring(0, eq).strip();
			String rankId = entry.substring(eq + 1).strip().toLowerCase(Locale.ROOT);
			if (roleId.isEmpty() || !WebhookUrls.isSnowflakeOrEmpty(roleId) || !Rank.ID_PATTERN.matcher(rankId).matches()) {
				return false;
			}
		}
		return true;
	}

	/**
	 * Pure rank resolution logic (unit-testable with zero Minecraft/network dependencies).
	 *
	 * @param memberRoleIds       Discord role IDs currently held by the member
	 * @param isBoosting          whether Discord reports {@code premium_since != null}
	 * @param cfg                 current sync settings
	 * @param currentRank         player's current MejtaCore rank
	 * @param previousSyncedRankId rank ID previously granted by Discord (empty if none)
	 * @param rankLookup          lookup function for MejtaCore ranks by ID
	 * @param defaultRank         MejtaCore's default rank
	 * @return the exact sync decision (no change, set rank, or clear rank) and updated tracking value
	 */
	public static SyncDecision resolve(Set<String> memberRoleIds, boolean isBoosting, SyncConfig cfg, Rank currentRank,
			String previousSyncedRankId, Function<String, Optional<Rank>> rankLookup, Rank defaultRank) {
		Objects.requireNonNull(cfg, "cfg");
		Objects.requireNonNull(currentRank, "currentRank");
		Objects.requireNonNull(rankLookup, "rankLookup");
		Objects.requireNonNull(defaultRank, "defaultRank");
		Set<String> roles = memberRoleIds == null ? Set.of() : memberRoleIds;
		String prevSynced = previousSyncedRankId == null ? "" : previousSyncedRankId.strip().toLowerCase(Locale.ROOT);

		List<Rank> matched = new ArrayList<>();
		for (Map.Entry<String, String> entry : cfg.roleMappings().entrySet()) {
			if (roles.contains(entry.getKey())) {
				rankLookup.apply(entry.getValue()).ifPresent(matched::add);
			}
		}
		boolean hasBoost = isBoosting || (!cfg.boosterRoleId().isEmpty() && roles.contains(cfg.boosterRoleId()));
		if (hasBoost && !cfg.boosterRank().isEmpty()) {
			rankLookup.apply(cfg.boosterRank()).ifPresent(matched::add);
		}

		Rank best = null;
		for (Rank candidate : matched) {
			if (best == null || candidate.weight() > best.weight()
					|| (candidate.weight() == best.weight() && candidate.id().compareTo(best.id()) < 0)) {
				best = candidate;
			}
		}

		boolean currentWasDiscordGranted = !prevSynced.isEmpty() && currentRank.id().equals(prevSynced);

		if (best != null) {
			if (currentRank.id().equals(best.id())) {
				// Already has the target rank: keep existing tracking (preserves staff assignment if prevSynced was empty).
				return new SyncDecision(SyncAction.NO_CHANGE, currentRank.id(), currentWasDiscordGranted ? best.id() : prevSynced);
			}
			if (currentRank.weight() > best.weight()) {
				if (currentWasDiscordGranted) {
					// Player previously received a higher rank from Discord and lost it -> downgrade to next highest.
					return new SyncDecision(SyncAction.SET_RANK, best.id(), best.id());
				}
				// Player has a higher staff-assigned rank -> never overwrite it.
				return new SyncDecision(SyncAction.NO_CHANGE, currentRank.id(), "");
			}
			if (currentRank.weight() == best.weight() && !currentWasDiscordGranted && !currentRank.id().equals(defaultRank.id())) {
				// Equal-weight staff-assigned rank -> leave untouched.
				return new SyncDecision(SyncAction.NO_CHANGE, currentRank.id(), "");
			}
			return new SyncDecision(SyncAction.SET_RANK, best.id(), best.id());
		}

		// No matching Discord roles or boost.
		if (currentWasDiscordGranted && !currentRank.id().equals(defaultRank.id())) {
			return new SyncDecision(SyncAction.CLEAR_RANK, defaultRank.id(), "");
		}
		return new SyncDecision(SyncAction.NO_CHANGE, currentRank.id(), "");
	}

	// ---------------------------------------------------------------- lifecycle & triggers

	public synchronized void start() {
		if (executor == null || executor.isShutdown()) {
			executor = Executors.newSingleThreadExecutor(r -> {
				Thread t = new Thread(r, "MejtaDiscord-RoleSync");
				t.setDaemon(true);
				t.setUncaughtExceptionHandler((th, e) -> log.error("[MejtaDiscord] RoleSync thread failed: {}", redactor.describe(e)));
				return t;
			});
		}
		reschedulePeriodic();
	}

	public synchronized void stop() {
		if (periodicTask != null) {
			periodicTask.cancel();
			periodicTask = null;
		}
		scheduledIntervalMinutes = -1;
		if (executor != null) {
			executor.shutdownNow();
			executor = null;
		}
	}

	/** Re-applies the periodic sync interval if settings changed. */
	public synchronized void reschedulePeriodic() {
		SyncConfig cfg = configSupplier.get();
		if (cfg == null || !cfg.isActive()) {
			if (periodicTask != null) {
				periodicTask.cancel();
				periodicTask = null;
			}
			scheduledIntervalMinutes = -1;
			return;
		}
		if (periodicTask != null && !periodicTask.isCancelled() && scheduledIntervalMinutes == cfg.intervalMinutes()) {
			return;
		}
		if (periodicTask != null) {
			periodicTask.cancel();
		}
		int intervalTicks = Math.max(1, cfg.intervalMinutes()) * 60 * 20;
		scheduledIntervalMinutes = cfg.intervalMinutes();
		periodicTask = MejtaCoreAPI.scheduler().runEvery(intervalTicks, this::syncAllLinkedAsync);
	}

	/** Queues an immediate async REST sync for one linked player. */
	public void syncPlayerAsync(LinkStore.LinkRecord record) {
		if (record == null) {
			return;
		}
		SyncConfig cfg = configSupplier.get();
		ExecutorService exec = executor;
		if (cfg == null || !cfg.isActive() || exec == null || exec.isShutdown()) {
			return;
		}
		exec.execute(() -> syncOneBlocking(record, cfg));
	}

	/** Queues an immediate async REST sync for all linked players. */
	public int syncAllLinkedAsync() {
		SyncConfig cfg = configSupplier.get();
		ExecutorService exec = executor;
		if (cfg == null || !cfg.isActive() || exec == null || exec.isShutdown()) {
			return 0;
		}
		Collection<LinkStore.LinkRecord> all = store.all();
		if (all.isEmpty()) {
			return 0;
		}
		exec.execute(() -> {
			for (LinkStore.LinkRecord record : all) {
				if (Thread.currentThread().isInterrupted()) {
					return;
				}
				syncOneBlocking(record, cfg);
			}
		});
		return all.size();
	}

	/** Handles a live {@code GUILD_MEMBER_UPDATE} gateway event without an extra REST call. */
	public void onGuildMemberUpdate(String eventGuildId, DiscordRestClient.GuildMember member) {
		SyncConfig cfg = configSupplier.get();
		if (cfg == null || !cfg.isActive() || member == null || !cfg.guildId().equals(eventGuildId)) {
			return;
		}
		Optional<LinkStore.LinkRecord> linked = store.byDiscord(member.userId());
		if (linked.isEmpty()) {
			return;
		}
		applyOnServerThread(linked.get(), member.roleIds(), member.boosting(), cfg);
	}

	/** Called when a player runs {@code /unlink}: revokes their rank only if Discord granted it. */
	public boolean revokeOnUnlink(MinecraftServer server, LinkStore.LinkRecord removed) {
		if (server == null || removed == null || removed.syncedRankId().isEmpty()) {
			return false;
		}
		RankService ranks = MejtaCoreAPI.ranks();
		Rank current = ranks.rank(removed.mcUuid());
		if (current.id().equals(removed.syncedRankId()) && !current.id().equals(ranks.defaultRank().id())) {
			ranks.clearRank(server, AuditActor.system(MejtaDiscord.ID), removed.mcUuid(), removed.mcName());
			changeCounter.increment();
			return true;
		}
		return false;
	}

	private void syncOneBlocking(LinkStore.LinkRecord record, SyncConfig cfg) {
		DiscordRestClient rest = restSupplier.get();
		if (rest == null) {
			return;
		}
		syncCounter.increment();
		DiscordRestClient.MemberFetch result = rest.fetchMemberStatus(cfg.guildId(), record.discordId());
		if (result.status() == DiscordRestClient.MemberFetch.FetchStatus.FOUND && result.member() != null) {
			applyOnServerThread(record, result.member().roleIds(), result.member().boosting(), cfg);
		} else if (result.status() == DiscordRestClient.MemberFetch.FetchStatus.NOT_FOUND) {
			// User left the Discord guild: treat as holding no roles and not boosting so Discord-granted ranks are revoked.
			applyOnServerThread(record, Set.of(), false, cfg);
		}
	}

	private void applyOnServerThread(LinkStore.LinkRecord record, Set<String> roleIds, boolean boosting, SyncConfig cfg) {
		MinecraftServer server = serverSupplier.get();
		if (server == null) {
			return;
		}
		server.execute(() -> {
			// Re-read the latest LinkRecord on the server thread in case the player unlinked in the meantime.
			Optional<LinkStore.LinkRecord> currentOpt = store.byMc(record.mcUuid());
			if (currentOpt.isEmpty()) {
				return;
			}
			LinkStore.LinkRecord currentRecord = currentOpt.get();
			RankService ranks = MejtaCoreAPI.ranks();
			Rank currentRank = ranks.rank(currentRecord.mcUuid());
			SyncDecision decision = resolve(roleIds, boosting, cfg, currentRank, currentRecord.syncedRankId(),
					ranks::findRank, ranks.defaultRank());
			switch (decision.action()) {
				case SET_RANK -> {
					boolean applied = ranks.setRank(server, AuditActor.system(MejtaDiscord.ID), currentRecord.mcUuid(),
							currentRecord.mcName(), decision.targetRankId(), "discord");
					if (applied) {
						store.updateSyncedRank(currentRecord.mcUuid(), decision.newSyncedRankId());
						changeCounter.increment();
						notifyPlayer(server, currentRecord.mcUuid(),
								"Your rank has been synced from Discord to " + decision.targetRankId() + ".");
					}
				}
				case CLEAR_RANK -> {
					ranks.clearRank(server, AuditActor.system(MejtaDiscord.ID), currentRecord.mcUuid(), currentRecord.mcName());
					store.updateSyncedRank(currentRecord.mcUuid(), "");
					changeCounter.increment();
					notifyPlayer(server, currentRecord.mcUuid(),
							"Your Discord-synced rank has been reset to " + ranks.defaultRank().id() + ".");
				}
				case NO_CHANGE -> {
					if (!currentRecord.syncedRankId().equals(decision.newSyncedRankId())) {
						store.updateSyncedRank(currentRecord.mcUuid(), decision.newSyncedRankId());
					}
				}
			}
		});
	}

	private static void notifyPlayer(MinecraftServer server, UUID uuid, String text) {
		ServerPlayer player = server.getPlayerList().getPlayer(uuid);
		if (player != null) {
			player.sendSystemMessage(Component.literal("[Discord] ").withStyle(ChatFormatting.BLUE)
					.append(Component.literal(text).withStyle(ChatFormatting.GRAY)));
		}
	}
}
