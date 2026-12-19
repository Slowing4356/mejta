package com.mejta.mejtacorpse.data;

import net.minecraft.server.level.ServerPlayer;

/** Experience helpers for storing and restoring a dead player's XP in a corpse. */
public final class CorpseXp {
	private CorpseXp() {
	}

	/** Experience points needed to advance from {@code level} to {@code level + 1} (vanilla formula). */
	public static int neededForNextLevel(int level) {
		int l = Math.max(0, level);
		if (l >= 30) {
			return 112 + (l - 30) * 9;
		}
		if (l >= 15) {
			return 37 + (l - 15) * 5;
		}
		return 7 + l * 2;
	}

	/** Total experience points represented by {@code level} and {@code progress} (0..1 towards the next level). */
	public static int pointsFor(int level, float progress) {
		int l = Math.max(0, level);
		double total = 0;
		for (int i = 0; i < l; i++) {
			total += neededForNextLevel(i);
			if (total >= Integer.MAX_VALUE) {
				return Integer.MAX_VALUE;
			}
		}
		total += Math.max(0.0f, Math.min(1.0f, progress)) * neededForNextLevel(l);
		return (int) Math.min(Integer.MAX_VALUE, Math.round(total));
	}

	/** Restores the stored level, progress and total onto an online player. */
	public static void restore(ServerPlayer player, int level, float progress, int total) {
		if (level <= 0 && progress <= 0.0f && total <= 0) {
			return;
		}
		int l = Math.max(0, level);
		player.setExperienceLevels(l);
		int pointsIntoLevel = (int) Math.round(Math.max(0.0f, Math.min(1.0f, progress)) * neededForNextLevel(l));
		player.setExperiencePoints(pointsIntoLevel);
		player.totalExperience = Math.max(0, total);
	}
}
