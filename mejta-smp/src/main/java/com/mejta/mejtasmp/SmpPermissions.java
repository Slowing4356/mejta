package com.mejta.mejtasmp;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.PermissionLevel;

import com.mejta.mejtacore.api.MejtaCoreAPI;
import com.mejta.mejtacore.api.config.ConfigHandle;

import com.mejta.mejtacore.api.permission.MejtaPermission;

/** MejtaSMP's permission nodes. Levels can be changed in {@code config/mejta/mejtacore.permissions.json}. */
public final class SmpPermissions {
	public static final MejtaPermission SIDEBAR = MejtaPermission.of("mejtasmp.sidebar", PermissionLevel.ALL)
			.describedAs("Pick what your sidebar shows with /sb");
	public static final MejtaPermission LEADERBOARD = MejtaPermission.of("mejtasmp.leaderboard", PermissionLevel.ALL)
			.describedAs("Open /leaderboard");
	public static final MejtaPermission DIMENSION_BYPASS = MejtaPermission.of("mejtasmp.dimensions.bypass", PermissionLevel.ADMINS)
			.describedAs("Use portals to a closed dimension (only while op_bypass.enabled is on)");
	public static final MejtaPermission ANTIALT_BYPASS = MejtaPermission.of("mejtasmp.antialt.bypass", PermissionLevel.MODERATORS)
			.describedAs("Never refused by the account limit, and not counted in it (only while op_bypass.enabled is on)");
	public static final MejtaPermission ANTIALT_ALERTS = MejtaPermission.of("mejtasmp.antialt.alerts", PermissionLevel.MODERATORS)
			.describedAs("Told when the account limit refuses a player (names only, never addresses)");
	public static final MejtaPermission ADMIN = MejtaPermission.of("mejtasmp.admin", PermissionLevel.ADMINS)
			.describedAs("Use /mejtaadmin mejtasmp status, xaero and restart");
	public static final MejtaPermission XAERO_FAIRPLAY = MejtaPermission.of("mejtasmp.xaero.fairplay", PermissionLevel.ALL)
			.describedAs("Standard Xaero's fair-play baseline (locks radar and cave mode unless higher permissions override)");
	public static final MejtaPermission XAERO_MINIMAP = MejtaPermission.of("mejtasmp.xaero.minimap", PermissionLevel.MODERATORS)
			.describedAs("Allow Xaero's Minimap");
	public static final MejtaPermission XAERO_WORLDMAP = MejtaPermission.of("mejtasmp.xaero.worldmap", PermissionLevel.MODERATORS)
			.describedAs("Allow Xaero's World Map");
	public static final MejtaPermission XAERO_RADAR_MOBS = MejtaPermission.of("mejtasmp.xaero.radar.mobs", PermissionLevel.MODERATORS)
			.describedAs("Allow entity radar (mobs/entities) on Xaero's Minimap");
	public static final MejtaPermission XAERO_RADAR_ALL = MejtaPermission.of("mejtasmp.xaero.radar.all", PermissionLevel.MODERATORS)
			.describedAs("Allow full radar (players and mobs) on Xaero's Minimap");
	public static final MejtaPermission XAERO_CAVEMODE = MejtaPermission.of("mejtasmp.xaero.cavemode", PermissionLevel.MODERATORS)
			.describedAs("Allow cave mode on Xaero's Minimap and World Map");

	public static final MejtaPermission[] ALL = {
			SIDEBAR, LEADERBOARD, DIMENSION_BYPASS, ANTIALT_BYPASS, ANTIALT_ALERTS, ADMIN,
			XAERO_FAIRPLAY, XAERO_MINIMAP, XAERO_WORLDMAP, XAERO_RADAR_MOBS, XAERO_RADAR_ALL, XAERO_CAVEMODE
	};

	/** Whether {@code player} has {@code bypass}: bypass permissions only count while {@code op_bypass.enabled} is on. */
	public static boolean bypasses(ServerPlayer player, MejtaPermission bypass) {
		ConfigHandle config = MejtaSMP.configOrNull();
		return config != null && config.get(SmpSettings.OP_BYPASS) && MejtaCoreAPI.hasPermission(player, bypass);
	}

	private SmpPermissions() {
	}
}
