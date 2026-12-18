package com.mejta.mejtaqol.cosmetic;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Pose;

import com.mejta.mejtacore.api.MejtaCoreAPI;
import com.mejta.mejtaqol.MejtaQoL;
import com.mejta.mejtaqol.QolPermissions;
import com.mejta.mejtaqol.QolSettings;
import com.mejta.mejtaqol.util.Cmds;
import com.mejta.mejtaqol.util.Msg;

/**
 * {@code /crawl}: toggles a 1-block crawl pose ({@link Pose#SWIMMING}) anywhere on land via
 * {@link com.mejta.mejtaqol.mixin.CrawlPoseMixin}. Auto-disables on disconnect, death, flight, or toggling again.
 */
public final class CrawlManager {
	private final Set<UUID> crawling = ConcurrentHashMap.newKeySet();

	public static void register() {
		MejtaCoreAPI.registerRootCommand(MejtaQoL.ID, "crawl", (root, ctx) -> root
				.requires(Cmds.available(QolSettings.CRAWL_ENABLED, QolPermissions.CRAWL))
				.executes(c -> MejtaQoL.crawl().toggle(c.getSource().getPlayerOrException())));
	}

	public int toggle(ServerPlayer player) {
		UUID id = player.getUUID();
		if (crawling.remove(id)) {
			player.setPose(Pose.STANDING);
			player.sendSystemMessage(Msg.info("You stopped crawling."));
			return 1;
		}
		if (player.isPassenger() || player.isSleeping()) {
			player.sendSystemMessage(Msg.error("You can't crawl right now."));
			return 0;
		}
		if (player.getAbilities().flying || player.isFallFlying()) {
			player.sendSystemMessage(Msg.error("You can't crawl while flying."));
			return 0;
		}
		if (!player.onGround() || player.isInWater()) {
			player.sendSystemMessage(Msg.error("You must be standing on solid ground to crawl."));
			return 0;
		}
		crawling.add(id);
		player.setPose(Pose.SWIMMING);
		player.sendSystemMessage(Msg.success("You are now crawling. Use /crawl again to stand up."));
		return 1;
	}

	public boolean isCrawling(UUID playerId) {
		return crawling.contains(playerId);
	}

	public boolean isCrawling(ServerPlayer player) {
		return player != null && crawling.contains(player.getUUID());
	}

	public void stop(ServerPlayer player) {
		if (player != null && crawling.remove(player.getUUID())) {
			if (player.getPose() == Pose.SWIMMING && !player.isInWater()) {
				player.setPose(Pose.STANDING);
			}
		}
	}

	public void onLeave(UUID playerId) {
		crawling.remove(playerId);
	}

	public void onDeath(UUID playerId) {
		crawling.remove(playerId);
	}

	public void clear() {
		crawling.clear();
	}
}
