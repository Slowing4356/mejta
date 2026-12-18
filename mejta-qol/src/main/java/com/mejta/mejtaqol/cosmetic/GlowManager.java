package com.mejta.mejtaqol.cosmetic;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import com.mejta.mejtacore.api.MejtaCoreAPI;
import com.mejta.mejtaqol.MejtaQoL;
import com.mejta.mejtaqol.QolPermissions;
import com.mejta.mejtaqol.QolSettings;
import com.mejta.mejtaqol.data.Prefs;
import com.mejta.mejtaqol.util.Cmds;
import com.mejta.mejtaqol.util.Msg;

/**
 * {@code /glow}: toggles a cosmetic glowing outline ({@link ServerPlayer#setGlowingTag(boolean)}),
 * persisted in {@link Prefs} and restored on join while respecting vanish via MejtaCore's PresenceService.
 */
public final class GlowManager {
	private final Prefs prefs;

	public GlowManager(Prefs prefs) {
		this.prefs = prefs;
	}

	public static void register() {
		MejtaCoreAPI.registerRootCommand(MejtaQoL.ID, "glow", (root, ctx) -> root
				.requires(Cmds.available(QolSettings.GLOW_ENABLED, QolPermissions.GLOW))
				.executes(c -> MejtaQoL.glow().toggle(c.getSource().getPlayerOrException())));
	}

	public int toggle(ServerPlayer player) {
		boolean next = !prefs.glowEnabled(player.getUUID());
		prefs.setGlowEnabled(player.getUUID(), next);
		if (next) {
			if (MejtaCoreAPI.presence().isHidden(player.getUUID())) {
				player.setGlowingTag(false);
				player.sendSystemMessage(Msg.info("Glow enabled (suppressed while vanished)."));
			} else {
				player.setGlowingTag(true);
				player.sendSystemMessage(Msg.success("Glow enabled."));
			}
		} else {
			player.setGlowingTag(false);
			player.sendSystemMessage(Msg.info("Glow disabled."));
		}
		return 1;
	}

	/** Applies persisted glow state when a player joins. */
	public void onJoin(ServerPlayer player) {
		sync(player);
	}

	/** Keeps glow in sync with vanish state, permission, and feature toggle. */
	public void tick(MinecraftServer server) {
		if (server == null) {
			return;
		}
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			sync(player);
		}
	}

	public void sync(ServerPlayer player) {
		boolean wantGlow = MejtaQoL.config() != null
				&& MejtaQoL.config().get(QolSettings.GLOW_ENABLED)
				&& prefs.glowEnabled(player.getUUID())
				&& MejtaCoreAPI.hasPermission(player, QolPermissions.GLOW)
				&& !MejtaCoreAPI.presence().isHidden(player.getUUID());
		if (wantGlow) {
			if (!player.hasGlowingTag()) {
				player.setGlowingTag(true);
			}
		} else if (prefs.glowEnabled(player.getUUID()) && player.hasGlowingTag()) {
			// Clear glow if vanished, disabled, or permission revoked
			player.setGlowingTag(false);
		}
	}
}
