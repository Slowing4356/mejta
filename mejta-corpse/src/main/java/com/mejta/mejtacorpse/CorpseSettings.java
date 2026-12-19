package com.mejta.mejtacorpse;

import com.mejta.mejtacore.api.config.ConfigSpec;
import com.mejta.mejtacore.api.config.Setting;

/** MejtaCorpse's settings, in {@code config/mejta/mejtacorpse.json}. Keys are stable. */
public final class CorpseSettings {
	public enum ExpireAction {
		/** The items fall to the ground where the corpse lay. */
		DROP_ITEMS,
		/** The items are deleted. */
		DELETE_ITEMS
	}

	public static final Setting<Boolean> ENABLED = Setting.bool("enabled", true)
			.describedAs("Players leave a corpse holding their items when they die. Off: items drop as in vanilla (existing corpses stay)");
	public static final Setting<Integer> PUBLIC_AFTER_MINUTES = Setting.integer("access.public_after_minutes", -1, -1, 10_080)
			.describedAs("Minutes after which anyone may loot a corpse. -1 = only the owner (and staff), 0 = anyone at once");
	public static final Setting<Boolean> OWNER_REMOTE_OPEN = Setting.bool("access.owner_remote_open", false)
			.describedAs("Owners may open their corpses from anywhere with /corpse. Corpses in the void can always be opened this way");
	public static final Setting<Integer> MAX_DISTANCE = Setting.integer("access.max_distance", 6, 2, 16)
			.describedAs("How close (in blocks) a player must stay to keep a corpse's menu open");
	public static final Setting<Integer> EXPIRE_MINUTES = Setting.integer("expire.minutes", 0, 0, 525_600)
			.describedAs("Minutes until a corpse that still holds items expires. 0 = never");
	public static final Setting<ExpireAction> EXPIRE_ACTION = Setting.enumeration("expire.action", ExpireAction.DROP_ITEMS)
			.describedAs("What happens to the items of an expired corpse");
	public static final Setting<Boolean> SHOW_SKIN = Setting.bool("display.player_skin", true)
			.describedAs("The corpse wears the dead player's skin (off: the default skin)");
	public static final Setting<Boolean> SHOW_NAME = Setting.bool("display.show_name", true)
			.describedAs("Show \"<player>'s corpse\" above the corpse");
	public static final Setting<Boolean> SHOW_ARMOR = Setting.bool("display.show_armor", true)
			.describedAs("The corpse wears the armour it holds, so you can see it (a display copy; taking it from the menu removes it)");
	public static final Setting<Boolean> DEATH_MESSAGE = Setting.bool("notify.death_message", true)
			.describedAs("Tell a player where their corpse is when they die");
	public static final Setting<Boolean> DEATH_COORDS_REQUIRE_PERM = Setting.bool("notify.death_coords_require_perm", true)
			.describedAs("Require mejtacorpse.deathcoords for clickable copy-to-clipboard death coordinates (off: everyone gets them)");
	public static final Setting<Boolean> AUDIT_LOOTING = Setting.bool("audit.looting", true)
			.describedAs("Record in MejtaCore's audit log when someone other than the owner takes items from a corpse");
	public static final Setting<Integer> BACKUP_PER_PLAYER = Setting.integer("backup.per_player", 10, 0, 100)
			.describedAs("Deaths per player whose items are backed up, so staff can restore them after the corpse is gone (oldest go first). 0 = no new backups");
	public static final Setting<Integer> BACKUP_KEEP_DAYS = Setting.integer("backup.keep_days", 0, 0, 3650)
			.describedAs("Days after which a death backup is deleted (checked when its owner dies or joins). 0 = only newer deaths replace it");
	public static final Setting<Boolean> BACKUP_NOTIFY_OWNER = Setting.bool("backup.notify_owner", true)
			.describedAs("Tell a player when staff restore the items of one of their deaths");
	public static final Setting<Boolean> XP_ENABLED = Setting.bool("xp.enabled", true)
			.describedAs("Store the dead player's experience in their corpse and restore it when the corpse is emptied (off: XP drops as in vanilla)");
	public static final Setting<Boolean> CARRYON_IMMUNITY = Setting.bool("compat.carryon_immunity", true)
			.describedAs("Prevent CarryOn and similar pickup mods from picking up, carrying, or moving corpse entities");
	public static final Setting<Boolean> COMPASS_ENABLED = Setting.bool("compass.enabled", true)
			.describedAs("Sync vanilla Recovery Compasses to newly created corpses and enable /corpse compass");
	public static final Setting<Boolean> COMPASS_ACTIONBAR_HUD = Setting.bool("compass.actionbar_hud", true)
			.describedAs("Show distance and direction to the nearest active corpse in the action bar when holding a Recovery Compass (requires mejtacorpse.compass)");

	public static final ConfigSpec SPEC = ConfigSpec.builder(1)
			.add(ENABLED, PUBLIC_AFTER_MINUTES, OWNER_REMOTE_OPEN, MAX_DISTANCE, EXPIRE_MINUTES, EXPIRE_ACTION, SHOW_SKIN, SHOW_NAME,
					SHOW_ARMOR, DEATH_MESSAGE, DEATH_COORDS_REQUIRE_PERM, AUDIT_LOOTING, BACKUP_PER_PLAYER, BACKUP_KEEP_DAYS, BACKUP_NOTIFY_OWNER,
					XP_ENABLED, CARRYON_IMMUNITY, COMPASS_ENABLED, COMPASS_ACTIONBAR_HUD)
			.build();

	private CorpseSettings() {
	}
}
