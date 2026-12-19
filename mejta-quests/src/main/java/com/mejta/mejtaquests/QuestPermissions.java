package com.mejta.mejtaquests;

import net.minecraft.server.permissions.PermissionLevel;

import com.mejta.mejtacore.api.permission.MejtaPermission;

/** MejtaQuests' permission nodes. Server owners can change their levels in {@code mejtacore.permissions.json}. */
public final class QuestPermissions {
	public static final MejtaPermission USE = MejtaPermission.of("mejtaquests.use", PermissionLevel.ALL)
			.describedAs("View active daily and weekly quests and claim completed rewards (/quests)");
	public static final MejtaPermission ADMIN = MejtaPermission.of("mejtaquests.admin", PermissionLevel.ADMINS)
			.describedAs("Reset players' quest progress, reload the quest pool, restart community events, and view quest status (/quests admin)");

	public static final MejtaPermission[] ALL = {USE, ADMIN};

	private QuestPermissions() {
	}
}
