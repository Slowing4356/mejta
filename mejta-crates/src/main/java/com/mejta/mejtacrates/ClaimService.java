package com.mejta.mejtacrates;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.LongSupplier;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;

import org.slf4j.Logger;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import com.mejta.mejtacore.api.MejtaCoreAPI;
import com.mejta.mejtacore.api.audit.AuditActor;
import com.mejta.mejtacore.api.audit.AuditEntry;
import com.mejta.mejtacore.api.audit.AuditOutcome;
import com.mejta.mejtacore.api.config.ConfigHandle;
import com.mejta.mejtacore.api.rank.Rank;
import com.mejta.mejtacore.api.storage.DataStore;
import com.mejta.mejtacrates.data.ClaimRecord;
import com.mejta.mejtacrates.data.ClaimTier;
import com.mejta.mejtacrates.data.Crate;

/**
 * Handles recurring rank crate key claims ({@code /crates claim}).
 *
 * <p>Claims are configured dynamically via the {@code claims} array in {@code config/mejta/mejtacrates.json}.
 * Qualifying entries are grouped by crate so a higher rank cleanly overrides a lower rank's cooldown or amount
 * for the same crate, while different crates remain independently claimable.
 *
 * <p>Each player's claim timestamps are written synchronously with {@link DataStore#writeNow}
 * under {@code claims/<uuid>} (keyed by crate ID) <b>before</b> handing out any keys, so a server crash can never
 * duplicate a claim.
 */
public final class ClaimService {
	/** Summary of one claim evaluation, used for both command feedback and unit tests. */
	public record TierStatus(ClaimTier tier, boolean granted, int amount, String crateName, long remainingMillis, String error) {
	}

	private final DataStore store;
	private final CrateService crateService;
	private final ConfigHandle config;
	private final Logger log;
	private final LongSupplier clock;

	public ClaimService(DataStore store, CrateService crateService, ConfigHandle config, Logger log) {
		this(store, crateService, config, log, System::currentTimeMillis);
	}

	public ClaimService(DataStore store, CrateService crateService, ConfigHandle config, Logger log, LongSupplier clock) {
		this.store = store;
		this.crateService = crateService;
		this.config = config;
		this.log = log;
		this.clock = clock;
	}

	public static String storageKey(UUID player) {
		return DataStore.playerKey("claims", player);
	}

	public ClaimRecord load(UUID player) {
		return store.read(storageKey(player)).map(ClaimRecord::fromJson).orElseGet(ClaimRecord::empty);
	}

	/** Persists the player's claim record synchronously to disk before keys are granted. */
	public void saveNow(UUID player, ClaimRecord record) throws IOException {
		store.writeNow(storageKey(player), record.toJson());
	}

	/**
	 * Attempts to mark {@code crateId} claimed for {@code player} on disk if its cooldown has elapsed.
	 * Returns the updated record if ready and saved, or empty if still on cooldown.
	 *
	 * @throws IOException if the synchronous write failed (no keys should be handed out)
	 */
	public Optional<ClaimRecord> tryMarkClaimed(UUID player, String crateId, int cooldownHours) throws IOException {
		long now = clock.getAsLong();
		ClaimRecord current = load(player);
		if (!current.isReady(crateId, cooldownHours, now)) {
			return Optional.empty();
		}
		ClaimRecord updated = current.withClaimed(crateId, now);
		saveNow(player, updated);
		return Optional.of(updated);
	}

	/**
	 * Pure, testable resolver for effective recurring claims.
	 *
	 * <p>Finds all configured {@link ClaimTier} entries with {@code amount > 0} that the player qualifies for
	 * (via custom/default permission node, {@code mejtacrates.claim.<rank>}, or rank inheritance
	 * {@code atLeast(rank)}), then groups by crate ID (case-insensitive) and selects the single best entry per crate:
	 * highest rank weight wins, breaking ties by highest {@code amount} and then shortest {@code cooldownHours}.
	 */
	public static List<ClaimTier> resolveEffectiveClaims(
			List<ClaimTier> configuredTiers,
			Predicate<String> hasPermission,
			Predicate<String> hasRankAtLeast,
			ToIntFunction<String> rankWeight) {
		if (configuredTiers == null || configuredTiers.isEmpty()) {
			return List.of();
		}
		Map<String, ClaimTier> bestByCrate = new LinkedHashMap<>();
		for (ClaimTier tier : configuredTiers) {
			if (tier == null || tier.amount() <= 0) {
				continue;
			}
			if (!qualifies(tier, hasPermission, hasRankAtLeast)) {
				continue;
			}
			String crateKey = tier.crate().toLowerCase(Locale.ROOT);
			ClaimTier existing = bestByCrate.get(crateKey);
			if (existing == null || isBetterOverride(tier, existing, rankWeight)) {
				bestByCrate.put(crateKey, tier);
			}
		}
		return List.copyOf(bestByCrate.values());
	}

	private static boolean qualifies(ClaimTier tier, Predicate<String> hasPermission, Predicate<String> hasRankAtLeast) {
		if (hasPermission.test(tier.permission())) {
			return true;
		}
		String defaultPerm = tier.defaultPermission();
		if (!tier.permission().equals(defaultPerm) && hasPermission.test(defaultPerm)) {
			return true;
		}
		if (tier.hasRank()) {
			if (hasPermission.test(tier.rankPermission())) {
				return true;
			}
			if (hasRankAtLeast.test(tier.rank())) {
				return true;
			}
		}
		return false;
	}

	private static boolean isBetterOverride(ClaimTier candidate, ClaimTier existing, ToIntFunction<String> rankWeight) {
		int candidateWeight = candidate.hasRank() ? rankWeight.applyAsInt(candidate.rank()) : Integer.MIN_VALUE;
		int existingWeight = existing.hasRank() ? rankWeight.applyAsInt(existing.rank()) : Integer.MIN_VALUE;
		if (candidateWeight != existingWeight) {
			return candidateWeight > existingWeight;
		}
		if (candidate.amount() != existing.amount()) {
			return candidate.amount() > existing.amount();
		}
		return candidate.cooldownHours() < existing.cooldownHours();
	}

	/** Resolves the effective recurring claims for an online player against MejtaCore ranks and permissions. */
	public List<ClaimTier> resolveEffectiveClaims(ServerPlayer player) {
		UUID playerId = player.getUUID();
		return resolveEffectiveClaims(
				CrateSettings.claims(config),
				node -> MejtaCoreAPI.permissions().has(player, node),
				rankId -> MejtaCoreAPI.ranks().atLeast(playerId, rankId),
				rankId -> MejtaCoreAPI.ranks().findRank(rankId).map(Rank::weight).orElse(Integer.MIN_VALUE));
	}

	/**
	 * Runs {@code /crates claim} for {@code player}, granting every effective crate claim whose cooldown has
	 * elapsed and reporting both granted keys and any remaining cooldowns.
	 *
	 * @return number of crates granted
	 */
	public int claimFor(ServerPlayer player) {
		if (!config.get(CrateSettings.CLAIM_ENABLED)) {
			player.sendSystemMessage(Component.literal("Recurring key claims are currently disabled.").withStyle(ChatFormatting.RED));
			return 0;
		}
		List<ClaimTier> configured = CrateSettings.claims(config);
		if (configured.isEmpty()) {
			player.sendSystemMessage(Component.literal("No recurring key claims are configured.").withStyle(ChatFormatting.GRAY));
			return 0;
		}
		List<ClaimTier> eligible = resolveEffectiveClaims(player);
		if (eligible.isEmpty()) {
			player.sendSystemMessage(Component.literal("You do not have permission to claim recurring rank crate keys.")
					.withStyle(ChatFormatting.RED));
			return 0;
		}

		MinecraftServer server = player.level().getServer();
		UUID playerId = player.getUUID();
		String playerName = player.getGameProfile().name();
		boolean defaultPhysical = config.get(CrateSettings.CLAIM_PHYSICAL);
		long now = clock.getAsLong();
		ClaimRecord record = load(playerId);

		List<TierStatus> granted = new ArrayList<>();
		List<TierStatus> cooling = new ArrayList<>();
		List<TierStatus> failed = new ArrayList<>();

		for (ClaimTier tier : eligible) {
			int amount = tier.amount();
			String crateId = tier.crate();
			Optional<Crate> crateOpt = crateService.store().crate(crateId);
			if (crateOpt.isEmpty()) {
				log.warn("Recurring claim tier '{}' points to missing crate '{}'", tier.id(), crateId);
				failed.add(new TierStatus(tier, false, amount, crateId, 0L, "crate '" + crateId + "' does not exist"));
				continue;
			}
			Crate crate = crateOpt.get();
			long remaining = record.remainingMillis(crate.id(), tier.cooldownHours(), now);
			if (remaining > 0L) {
				cooling.add(new TierStatus(tier, false, amount, crate.name(), remaining, ""));
				continue;
			}

			boolean physical = tier.effectivePhysical(defaultPhysical);
			String kind = physical ? "physical" : "virtual";

			// Write the claim timestamp synchronously BEFORE handing out keys to prevent duplication.
			ClaimRecord updated = record.withClaimed(crate.id(), now);
			try {
				saveNow(playerId, updated);
			} catch (IOException e) {
				log.error("Could not save claim record for {} (tier {}, crate {}); aborting grant", playerName, tier.id(), crate.id(), e);
				MejtaCoreAPI.audit().record(AuditEntry.builder(MejtaCrates.ID, "claim.grant")
						.actor(MejtaCoreAPI.actor(player))
						.target(playerId, playerName)
						.outcome(AuditOutcome.FAILED)
						.detail("tier", tier.id())
						.detail("crate", crate.id())
						.detail("amount", amount)
						.detail("kind", kind)
						.detail("error", e.toString())
						.build(), CratePermissions.ALERTS);
				failed.add(new TierStatus(tier, false, amount, crate.name(), 0L, "could not save claim data"));
				continue;
			}
			record = updated;

			AuditActor actor = AuditActor.system(MejtaCrates.ID);
			boolean ok = physical
					? crateService.givePhysical(server, actor, playerId, playerName, crate, amount)
					: crateService.giveVirtual(server, actor, playerId, playerName, crate, amount);
			MejtaCoreAPI.audit().record(AuditEntry.builder(MejtaCrates.ID, "claim.grant")
					.actor(MejtaCoreAPI.actor(player))
					.target(playerId, playerName)
					.outcome(ok ? AuditOutcome.SUCCESS : AuditOutcome.FAILED)
					.detail("tier", tier.id())
					.detail("crate", crate.id())
					.detail("amount", amount)
					.detail("kind", kind)
					.build());
			if (ok) {
				granted.add(new TierStatus(tier, true, amount, crate.name(), 0L, ""));
			} else {
				failed.add(new TierStatus(tier, false, amount, crate.name(), 0L, "could not deliver keys"));
			}
		}

		if (!granted.isEmpty()) {
			MutableComponent msg = Component.literal("Claimed rank keys: ").withStyle(ChatFormatting.GREEN);
			for (int i = 0; i < granted.size(); i++) {
				TierStatus s = granted.get(i);
				if (i > 0) {
					msg.append(Component.literal(", ").withStyle(ChatFormatting.GREEN));
				}
				msg.append(Component.literal(s.amount() + "x " + s.crateName())
						.withStyle(ChatFormatting.GOLD));
			}
			msg.append(Component.literal(".").withStyle(ChatFormatting.GREEN));
			player.sendSystemMessage(msg);
		}
		if (!cooling.isEmpty()) {
			if (granted.isEmpty()) {
				player.sendSystemMessage(Component.literal("Your recurring crate keys are still on cooldown:").withStyle(ChatFormatting.YELLOW));
			}
			for (TierStatus s : cooling) {
				player.sendSystemMessage(Component.literal("  " + s.crateName() + ": ").withStyle(ChatFormatting.GOLD)
						.append(Component.literal("ready in " + ClaimRecord.formatDuration(s.remainingMillis())).withStyle(ChatFormatting.GRAY)));
			}
		}
		for (TierStatus s : failed) {
			player.sendSystemMessage(Component.literal("  " + s.tier().displayName() + ": " + s.error() + ".").withStyle(ChatFormatting.RED));
		}
		return granted.size();
	}
}
