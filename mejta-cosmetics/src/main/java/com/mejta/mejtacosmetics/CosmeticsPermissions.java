package com.mejta.mejtacosmetics;

import net.minecraft.server.permissions.PermissionLevel;

import com.mejta.mejtacore.api.permission.MejtaPermission;

/**
 * MejtaCosmetics permission nodes. Server owners can assign tag/effect nodes to ranks in
 * {@code mejtacore.json} or {@code mejtacore.rankperms.json}.
 */
public final class CosmeticsPermissions {
	public static final MejtaPermission USE = MejtaPermission.of("mejtacosmetics.use", PermissionLevel.ALL)
			.describedAs("Open /cosmetics and /tags menus");
	public static final MejtaPermission ADMIN = MejtaPermission.of("mejtacosmetics.admin", PermissionLevel.ADMINS)
			.describedAs("Reload cosmetics configuration and inspect status");

	public static final MejtaPermission ARROW_TRAIL = MejtaPermission.of("mejtacosmetics.effect.arrow_trail", PermissionLevel.ADMINS)
			.describedAs("Equip visual arrow particle trails");
	public static final MejtaPermission ELYTRA_TRAIL = MejtaPermission.of("mejtacosmetics.effect.elytra_trail", PermissionLevel.ADMINS)
			.describedAs("Equip visual elytra flight particle trails");
	public static final MejtaPermission JOIN_FIREWORK = MejtaPermission.of("mejtacosmetics.effect.join_firework", PermissionLevel.ADMINS)
			.describedAs("Trigger a harmless visual firework burst when joining");
	public static final MejtaPermission DEATH_BURST = MejtaPermission.of("mejtacosmetics.effect.death_burst", PermissionLevel.ADMINS)
			.describedAs("Trigger a subtle visual particle burst on death");

	public static final MejtaPermission TAG_BUILDER = MejtaPermission.of("mejtacosmetics.tag.builder", PermissionLevel.ADMINS)
			.describedAs("Unlock the [Builder] chat tag");
	public static final MejtaPermission TAG_CHEF = MejtaPermission.of("mejtacosmetics.tag.chef", PermissionLevel.ADMINS)
			.describedAs("Unlock the [Chef] chat tag");
	public static final MejtaPermission TAG_EXPLORER = MejtaPermission.of("mejtacosmetics.tag.explorer", PermissionLevel.ADMINS)
			.describedAs("Unlock the [Explorer] chat tag");
	public static final MejtaPermission TAG_HOLIDAY = MejtaPermission.of("mejtacosmetics.tag.holiday", PermissionLevel.ADMINS)
			.describedAs("Unlock the [Holiday] chat tag");

	public static final MejtaPermission[] ALL = {
			USE, ADMIN, ARROW_TRAIL, ELYTRA_TRAIL, JOIN_FIREWORK, DEATH_BURST,
			TAG_BUILDER, TAG_CHEF, TAG_EXPLORER, TAG_HOLIDAY
	};

	private CosmeticsPermissions() {
	}
}
