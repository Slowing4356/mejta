package com.mejta.mejtasmp.afk;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;

import com.mejta.mejtacore.api.MejtaCoreAPI;
import com.mejta.mejtacore.api.config.ConfigHandle;
import com.mejta.mejtacore.api.status.PlayerStatusService;
import com.mejta.mejtasmp.SmpSettings;
import com.mejta.mejtasmp.scoreboard.TabHeaderFooter;

/**
 * AFK protection, tab list {@code [AFK]} label, and auto-crouch pose.
 *
 * <p>AFK players cannot be hurt by other players ({@code afk_protection.enabled}) and optionally by mobs
 * ({@code afk_protection.from_mobs}). Who is AFK is MejtaCore's status, the same MejtaQoL shows. A player in
 * combat is never protected, so going AFK cannot end a fight. Falling, lava, hunger and the like still hurt.
 */
public final class AfkProtection {
	private static final String AFK_SUFFIX = " [AFK]";
	private static final Set<UUID> AUTO_POSED = ConcurrentHashMap.newKeySet();

	private AfkProtection() {
	}

	/** Fabric's ALLOW_DAMAGE: false cancels the damage. */
	public static boolean allowDamage(ConfigHandle config, LivingEntity entity, DamageSource source) {
		if (!(entity instanceof ServerPlayer victim)) {
			return true;
		}
		PlayerStatusService status = MejtaCoreAPI.status();
		if (!status.isAfk(victim.getUUID()) || status.inCombat(victim.getUUID())) {
			return true;
		}
		Entity attacker = source.getEntity();
		if (attacker instanceof ServerPlayer player && player != victim) {
			if (!config.get(SmpSettings.AFK_PROTECTION)) {
				return true;
			}
			if (config.get(SmpSettings.AFK_PROTECTION_NOTICE)) {
				player.sendOverlayMessage(Component.literal(victim.getGameProfile().name() + " is AFK and cannot be hurt.")
						.withStyle(ChatFormatting.YELLOW));
			}
			return false;
		}
		return !(attacker != null && !(attacker instanceof Player) && config.get(SmpSettings.AFK_PROTECTION_MOBS));
	}

	/** Reacts to MejtaCore AFK changes: updates auto-pose, tab list display name, and tab header/footer. */
	public static void onAfkChange(ServerPlayer player, boolean afk, ConfigHandle config) {
		if (player == null || config == null) {
			return;
		}
		applyAutoPose(player, afk, config);
		refreshTabList(player);
		TabHeaderFooter.updatePlayer(player, player.level().getServer(), config);
	}

	/** Clears auto-pose tracking when a player disconnects. */
	public static void onLeave(ServerPlayer player) {
		if (player != null) {
			AUTO_POSED.remove(player.getUUID());
		}
	}

	/** Clears auto-pose state and refreshes AFK tab labels when settings change. */
	public static void onSettingsChanged(MinecraftServer server, ConfigHandle config) {
		if (server == null || config == null) {
			return;
		}
		boolean autoPose = config.get(SmpSettings.AFK_AUTO_POSE);
		PlayerStatusService status = MejtaCoreAPI.status();
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			if (!autoPose && AUTO_POSED.remove(player.getUUID())) {
				player.setShiftKeyDown(false);
			}
			if (status.isAfk(player.getUUID())) {
				if (autoPose && canAutoPose(player) && !player.isShiftKeyDown()) {
					AUTO_POSED.add(player.getUUID());
					player.setShiftKeyDown(true);
				}
				refreshTabList(player);
			}
		}
	}

	public static void reset() {
		AUTO_POSED.clear();
	}

	private static void applyAutoPose(ServerPlayer player, boolean afk, ConfigHandle config) {
		UUID id = player.getUUID();
		if (afk) {
			if (config.get(SmpSettings.AFK_AUTO_POSE) && canAutoPose(player) && !player.isShiftKeyDown()) {
				AUTO_POSED.add(id);
				player.setShiftKeyDown(true);
			}
		} else if (AUTO_POSED.remove(id)) {
			player.setShiftKeyDown(false);
		}
	}

	/** Whether an AFK player can safely enter a crouch pose without disrupting riding, swimming, or flight. */
	public static boolean canAutoPose(ServerPlayer player) {
		return player != null && canAutoPose(
				player.isPassenger(),
				player.isSwimming(),
				player.isVisuallySwimming(),
				player.getAbilities().flying,
				player.isFallFlying(),
				player.isSleeping());
	}

	/** Pure check for whether a player state is eligible for AFK auto-crouch pose. */
	public static boolean canAutoPose(boolean isPassenger, boolean isSwimming, boolean isVisuallySwimming,
			boolean isFlying, boolean isFallFlying, boolean isSleeping) {
		return !isPassenger && !isSwimming && !isVisuallySwimming && !isFlying && !isFallFlying && !isSleeping;
	}

	/**
	 * Returns {@code current} (or {@code player.getDisplayName()}) with {@code [AFK]} appended when
	 * {@code afk.tab_label} is enabled and the player is AFK, or {@code null} to leave unchanged.
	 */
	public static Component tabListName(ServerPlayer player, Component current, ConfigHandle config) {
		if (player == null || config == null) {
			return null;
		}
		boolean enabled = config.get(SmpSettings.AFK_TAB_LABEL);
		boolean afk = MejtaCoreAPI.status().isAfk(player.getUUID());
		Component base = current != null ? current : player.getDisplayName();
		return formatTabListName(base, afk, enabled);
	}

	/**
	 * Appends {@code [AFK]} in gray only when {@code tabLabelEnabled && isAfk} and {@code base} does not
	 * already end with {@code [AFK]} (preventing duplicates when MejtaQoL is also installed).
	 */
	public static Component formatTabListName(Component base, boolean isAfk, boolean tabLabelEnabled) {
		if (!tabLabelEnabled || !isAfk || base == null) {
			return null;
		}
		if (base.getString().endsWith("[AFK]")) {
			return null;
		}
		return base.copy().append(Component.literal(AFK_SUFFIX).withStyle(ChatFormatting.GRAY));
	}

	/** Re-sends {@code player}'s tab list display name to every online viewer allowed to see them. */
	public static void refreshTabList(ServerPlayer player) {
		if (player == null || player.hasDisconnected()) {
			return;
		}
		MinecraftServer server = player.level().getServer();
		if (server == null) {
			return;
		}
		ClientboundPlayerInfoUpdatePacket packet = new ClientboundPlayerInfoUpdatePacket(
				EnumSet.of(ClientboundPlayerInfoUpdatePacket.Action.UPDATE_DISPLAY_NAME), List.of(player));
		for (ServerPlayer viewer : server.getPlayerList().getPlayers()) {
			if (viewer.connection != null && !viewer.hasDisconnected()
					&& MejtaCoreAPI.presence().canSee(viewer, player.getUUID())) {
				viewer.connection.send(packet);
			}
		}
	}
}
