package com.mejta.mejtaqol;

import net.minecraft.server.permissions.PermissionLevel;

import com.mejta.mejtacore.api.permission.MejtaPermission;

/**
 * MejtaQoL's permission nodes. Player features default to level 0 (everyone); server owners can raise
 * any of them in {@code config/mejta/mejtacore.permissions.json}. Every action re-checks its node when
 * it happens (a teleport also when its wait ends).
 */
public final class QolPermissions {
	public static final MejtaPermission TPA = MejtaPermission.of("mejtaqol.tpa", PermissionLevel.ALL)
			.describedAs("Use /tpa, /tpaccept, /tpdeny, /tpacancel and /tptoggle");
	public static final MejtaPermission TPAHERE = MejtaPermission.of("mejtaqol.tpahere", PermissionLevel.ALL)
			.describedAs("Use /tpahere");
	public static final MejtaPermission HOME = MejtaPermission.of("mejtaqol.home", PermissionLevel.ALL)
			.describedAs("Use /sethome, /home, /delhome and /homes");
	public static final MejtaPermission HOMES_EXTRA = MejtaPermission.of("mejtaqol.homes.extra", PermissionLevel.MODERATORS)
			.describedAs("Have homes.max_extra homes instead of homes.max");
	public static final MejtaPermission HOMES_OTHERS = MejtaPermission.of("mejtaqol.homes.others", PermissionLevel.ADMINS)
			.describedAs("List, visit and delete other players' homes (/homes <player>)");
	public static final MejtaPermission BACK = MejtaPermission.of("mejtaqol.back", PermissionLevel.ALL)
			.describedAs("Use /back");
	public static final MejtaPermission SPAWN = MejtaPermission.of("mejtaqol.spawn", PermissionLevel.ALL)
			.describedAs("Use /spawn");
	public static final MejtaPermission SETSPAWN = MejtaPermission.of("mejtaqol.setspawn", PermissionLevel.ADMINS)
			.describedAs("Set the /spawn point with /setspawn");
	public static final MejtaPermission WARP = MejtaPermission.of("mejtaqol.warp", PermissionLevel.ALL)
			.describedAs("Use /warp and /warps");
	public static final MejtaPermission WARPS_MANAGE = MejtaPermission.of("mejtaqol.warps.manage", PermissionLevel.ADMINS)
			.describedAs("Create and delete warps with /setwarp and /delwarp");
	public static final MejtaPermission RTP = MejtaPermission.of("mejtaqol.rtp", PermissionLevel.ALL)
			.describedAs("Use /rtp");
	public static final MejtaPermission ENDERCHEST = MejtaPermission.of("mejtaqol.enderchest", PermissionLevel.ALL)
			.describedAs("Open your own ender chest with /enderchest or /ec");
	public static final MejtaPermission WORKBENCH = MejtaPermission.of("mejtaqol.workstation.crafting", PermissionLevel.ALL)
			.describedAs("Use /workbench and /craft");
	public static final MejtaPermission ANVIL = MejtaPermission.of("mejtaqol.workstation.anvil", PermissionLevel.ALL)
			.describedAs("Use /anvil");
	public static final MejtaPermission STONECUTTER = MejtaPermission.of("mejtaqol.workstation.stonecutter", PermissionLevel.ALL)
			.describedAs("Use /stonecutter");
	public static final MejtaPermission GRINDSTONE = MejtaPermission.of("mejtaqol.workstation.grindstone", PermissionLevel.ALL)
			.describedAs("Use /grindstone");
	public static final MejtaPermission SMITHING = MejtaPermission.of("mejtaqol.workstation.smithing", PermissionLevel.ALL)
			.describedAs("Use /smithing");
	public static final MejtaPermission LOOM = MejtaPermission.of("mejtaqol.workstation.loom", PermissionLevel.ALL)
			.describedAs("Use /loom");
	public static final MejtaPermission CARTOGRAPHY = MejtaPermission.of("mejtaqol.workstation.cartography", PermissionLevel.ALL)
			.describedAs("Use /cartography");
	public static final MejtaPermission TRASH = MejtaPermission.of("mejtaqol.trash", PermissionLevel.ALL)
			.describedAs("Use /trash");
	public static final MejtaPermission AFK = MejtaPermission.of("mejtaqol.afk", PermissionLevel.ALL)
			.describedAs("Use /afk");
	public static final MejtaPermission AFK_KICK_EXEMPT = MejtaPermission.of("mejtaqol.afk.kick_exempt", PermissionLevel.MODERATORS)
			.describedAs("Never kicked for being idle (only while op_bypass.enabled is on)");
	public static final MejtaPermission REPLY = MejtaPermission.of("mejtaqol.reply", PermissionLevel.ALL)
			.describedAs("Use /r and /reply");
	public static final MejtaPermission TELEPORT_BYPASS = MejtaPermission.of("mejtaqol.teleport.bypass", PermissionLevel.MODERATORS)
			.describedAs("Teleport without waiting, without cooldowns and while in combat (only while op_bypass.enabled is on)");
	public static final MejtaPermission TELEPORT_WARMUP_SHORT = MejtaPermission.of("mejtaqol.teleport.warmup.short", PermissionLevel.MODERATORS)
			.grantedFrom("plus")
			.describedAs("Use teleport.warmup_short_seconds instead of teleport.warmup_seconds");
	public static final MejtaPermission SHULKER_HAND = MejtaPermission.of("mejtaqol.shulker.hand", PermissionLevel.MODERATORS)
			.grantedFrom("plus")
			.describedAs("Open shulker boxes directly from hand by shift-right-clicking");
	public static final MejtaPermission HAT = MejtaPermission.of("mejtaqol.hat", PermissionLevel.MODERATORS)
			.grantedFrom("basic")
			.describedAs("Use /hat to wear the item in your main hand on your head");
	public static final MejtaPermission SIT = MejtaPermission.of("mejtaqol.sit", PermissionLevel.MODERATORS)
			.grantedFrom("basic")
			.describedAs("Use /sit to sit down where you are standing");
	public static final MejtaPermission NICK = MejtaPermission.of("mejtaqol.nick", PermissionLevel.MODERATORS)
			.grantedFrom("plus")
			.describedAs("Use /nick to set a custom display nickname");
	public static final MejtaPermission CONDENSE = MejtaPermission.of("mejtaqol.condense", PermissionLevel.MODERATORS)
			.grantedFrom("plus")
			.describedAs("Use /condense to compact ingots, gems and similar materials into storage blocks");
	public static final MejtaPermission CRAWL = MejtaPermission.of("mejtaqol.crawl", PermissionLevel.MODERATORS)
			.grantedFrom("basic")
			.describedAs("Use /crawl to toggle a 1-block crawl pose anywhere on land");
	public static final MejtaPermission GLOW = MejtaPermission.of("mejtaqol.glow", PermissionLevel.MODERATORS)
			.grantedFrom("basic")
			.describedAs("Use /glow to toggle a cosmetic glowing outline");
	public static final MejtaPermission RENAME = MejtaPermission.of("mejtaqol.rename", PermissionLevel.MODERATORS)
			.grantedFrom("plus")
			.describedAs("Use /rename to rename the item in your main hand without an anvil");
	public static final MejtaPermission SIGN_COLOR = MejtaPermission.of("mejtaqol.sign.color", PermissionLevel.MODERATORS)
			.grantedFrom("basic")
			.describedAs("Use & color codes (and hex/gradients if permitted) on signs");
	public static final MejtaPermission ANVIL_COLOR = MejtaPermission.of("mejtaqol.anvil.color", PermissionLevel.MODERATORS)
			.grantedFrom("basic")
			.describedAs("Use & color codes (and hex/gradients if permitted) when renaming items in an anvil");
	public static final MejtaPermission DEATHMSG = MejtaPermission.of("mejtaqol.deathmsg", PermissionLevel.MODERATORS)
			.grantedFrom("plus")
			.describedAs("Use /deathmsg to customize your own death message");
	public static final MejtaPermission TRAIL = MejtaPermission.of("mejtaqol.cosmetics.trail", PermissionLevel.MODERATORS)
			.grantedFrom("plus")
			.describedAs("Use /trail to equip a cosmetic particle trail");
	/** @since 2.2.0 */
	public static final MejtaPermission PLAYTIME = MejtaPermission.of("mejtaqol.playtime", PermissionLevel.ALL)
			.describedAs("Use /playtime to view playtime and claim cosmetic milestones");
	/** @since 2.2.0 */
	public static final MejtaPermission LIGHT = MejtaPermission.of("mejtaqol.light", PermissionLevel.MODERATORS)
			.describedAs("Use /light to toggle infinite hidden-particle night vision for builders");
	public static final MejtaPermission ADMIN = MejtaPermission.of("mejtaqol.admin", PermissionLevel.ADMINS)
			.describedAs("Use /mejtaadmin mejtaqol status");

	public static final MejtaPermission[] ALL = {TPA, TPAHERE, HOME, HOMES_EXTRA, HOMES_OTHERS, BACK, SPAWN, SETSPAWN, WARP, WARPS_MANAGE, RTP,
			ENDERCHEST, SHULKER_HAND, WORKBENCH, ANVIL, STONECUTTER, GRINDSTONE, SMITHING, LOOM, CARTOGRAPHY, TRASH,
			HAT, SIT, NICK, CONDENSE, CRAWL, GLOW, RENAME, SIGN_COLOR, ANVIL_COLOR, DEATHMSG, TRAIL, PLAYTIME, LIGHT,
			AFK, AFK_KICK_EXEMPT, REPLY, TELEPORT_BYPASS, TELEPORT_WARMUP_SHORT, ADMIN};

	private QolPermissions() {
	}
}
