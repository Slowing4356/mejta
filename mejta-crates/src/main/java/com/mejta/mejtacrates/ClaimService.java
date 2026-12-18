package com.mejta.mejtacrates;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.LongSupplier;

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
import com.mejta.mejtacore.api.config.Setting;
import com.mejta.mejtacore.api.permission.MejtaPermission;
import com.mejta.mejtacore.api.storage.DataStore;
import com.mejta.mejtacrates.data.ClaimRecord;
import com.mejta.mejtacrates.data.Crate;

/**
 * Handles recurring rank crate key claims ({@code /crates claim}).
 *
 * <p>Each player's claim timestamps are written synchronously with {@link DataStore#writeNow}
 * under {@code claims/<uuid>} <b>before</b> handing out any keys, so a server crash can never
 * duplicate a claim.
 */
public final class ClaimService {
	public enum Tier {
		BASIC("basic", "Basic", CratePermissions.CLAIM_BASIC,
				CrateSettings.CLAIM_BASIC_CRATE, CrateSettings.CLAIM_BASIC_AMOUNT, CrateSettings.CLAIM_BASIC_COOLDOWN_HOURS),
		PLUS("plus", "Plus", CratePermissions.CLAIM_PLUS,
				CrateSettings.CLAIM_PLUS_CRATE, CrateSettings.CLAIM_PLUS_AMOUNT, CrateSettings.CLAIM_PLUS_COOLDOWN_HOURS),
		NITRO("nitro", "Nitro", CratePermissions.CLAIM_NITRO,
				CrateSettings.CLAIM_NITRO_CRATE, CrateSettings.CLAIM_NITRO_AMOUNT, CrateSettings.CLAIM_NITRO_COOLDOWN_HOURS);

		private final String id;
		private final String displayName;
		private final MejtaPermission permission;
		private final Setting<String> crateSetting;
		private final Setting<Integer> amountSetting;
		private final Setting<Integer> cooldownHoursSetting;

		Tier(String id, String displayName, MejtaPermission permission,
				Setting<String> crateSetting, Setting<Integer> amountSetting, Setting<Integer> cooldownHoursSetting) {
			this.id = id;
			this.displayName = displayName;
			this.permission = permission;
			this.crateSetting = crateSetting;
			this.amountSetting = amountSetting;
			this.cooldownHoursSetting = cooldownHoursSetting;
		}

		public String id() {
			return id;
		}

		public String displayName() {
			return displayName;
		}

		public MejtaPermission permission() {
			return permission;
		}

		public Setting<String> crateSetting() {
			return crateSetting;
		}

		public Setting<Integer> amountSetting() {
			return amountSetting;
		}

		public Setting<Integer> cooldownHoursSetting() {
			return cooldownHoursSetting;
		}
	}

	/** Summary of one tier's claim evaluation, used for both command feedback and unit tests. */
	public record TierStatus(Tier tier, boolean granted, int amount, String crateName, long remainingMillis, String error) {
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
	 * Attempts to mark {@code tier} claimed for {@code player} on disk if its cooldown has elapsed.
	 * Returns the updated record if ready and saved, or empty if still on cooldown.
	 *
	 * @throws IOException if the synchronous write failed (no keys should be handed out)
	 */
	public Optional<ClaimRecord> tryMarkClaimed(UUID player, String tierId, int cooldownHours) throws IOException {
		long now = clock.getAsLong();
		ClaimRecord current = load(player);
		if (!current.isReady(tierId, cooldownHours, now)) {
			return Optional.empty();
		}
		ClaimRecord updated = current.withClaimed(tierId, now);
		saveNow(player, updated);
		return Optional.of(updated);
	}

	/**
	 * Runs {@code /crates claim} for {@code player}, granting every eligible tier whose cooldown has
	 * elapsed and reporting both granted keys and any remaining cooldowns.
	 *
	 * @return number of tiers granted
	 */
	public int claimFor(ServerPlayer player) {
		if (!config.get(CrateSettings.CLAIM_ENABLED)) {
			player.sendSystemMessage(Component.literal("Recurring key claims are currently disabled.").withStyle(ChatFormatting.RED));
			return 0;
		}
		List<Tier> eligible = new ArrayList<>();
		for (Tier tier : Tier.values()) {
			if (MejtaCoreAPI.hasPermission(player, tier.permission())) {
				eligible.add(tier);
			}
		}
		if (eligible.isEmpty()) {
			player.sendSystemMessage(Component.literal("You do not have permission to claim recurring rank crate keys.")
					.withStyle(ChatFormatting.RED));
			return 0;
		}

		MinecraftServer server = player.level().getServer();
		UUID playerId = player.getUUID();
		String playerName = player.getGameProfile().name();
		boolean physical = config.get(CrateSettings.CLAIM_PHYSICAL);
		String kind = physical ? "physical" : "virtual";
		long now = clock.getAsLong();
		ClaimRecord record = load(playerId);

		List<TierStatus> granted = new ArrayList<>();
		List<TierStatus> cooling = new ArrayList<>();
		List<TierStatus> failed = new ArrayList<>();
		int configuredTiers = 0;

		for (Tier tier : eligible) {
			int amount = config.get(tier.amountSetting());
			if (amount <= 0) {
				continue;
			}
			configuredTiers++;
			String crateId = config.get(tier.crateSetting());
			Optional<Crate> crateOpt = crateService.store().crate(crateId);
			if (crateOpt.isEmpty()) {
				log.warn("Recurring claim tier '{}' points to missing crate '{}'", tier.id(), crateId);
				failed.add(new TierStatus(tier, false, amount, crateId, 0L, "crate '" + crateId + "' does not exist"));
				continue;
			}
			Crate crate = crateOpt.get();
			int cooldownHours = config.get(tier.cooldownHoursSetting());
			long remaining = record.remainingMillis(tier.id(), cooldownHours, now);
			if (remaining > 0L) {
				cooling.add(new TierStatus(tier, false, amount, crate.name(), remaining, ""));
				continue;
			}

			// Write the claim timestamp synchronously BEFORE handing out keys to prevent duplication.
			ClaimRecord updated = record.withClaimed(tier.id(), now);
			try {
				saveNow(playerId, updated);
			} catch (IOException e) {
				log.error("Could not save claim record for {} (tier {}); aborting grant", playerName, tier.id(), e);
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

		if (configuredTiers == 0) {
			player.sendSystemMessage(Component.literal("No recurring key claims are configured for your rank.").withStyle(ChatFormatting.GRAY));
			return 0;
		}
		if (!granted.isEmpty()) {
			MutableComponent msg = Component.literal("Claimed rank keys: ").withStyle(ChatFormatting.GREEN);
			for (int i = 0; i < granted.size(); i++) {
				TierStatus s = granted.get(i);
				if (i > 0) {
					msg.append(Component.literal(", ").withStyle(ChatFormatting.GREEN));
				}
				msg.append(Component.literal(s.tier().displayName() + " (" + s.amount() + "x " + s.crateName() + ")")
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
				player.sendSystemMessage(Component.literal("  " + s.tier().displayName() + ": ").withStyle(ChatFormatting.GOLD)
						.append(Component.literal("ready in " + ClaimRecord.formatDuration(s.remainingMillis())).withStyle(ChatFormatting.GRAY)));
			}
		}
		for (TierStatus s : failed) {
			player.sendSystemMessage(Component.literal("  " + s.tier().displayName() + ": " + s.error() + ".").withStyle(ChatFormatting.RED));
		}
		return granted.size();
	}
}
