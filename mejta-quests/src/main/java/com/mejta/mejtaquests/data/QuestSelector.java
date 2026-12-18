package com.mejta.mejtaquests.data;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Random;

/**
 * Deterministic seeded quest rotation: every server restart during the same UTC day or ISO week
 * selects the exact same active quests from the configured pool.
 */
public final class QuestSelector {
	private QuestSelector() {
	}

	/** Selects up to {@code count} quests of {@code cycle} deterministically for {@code periodKey}. */
	public static List<QuestDefinition> select(List<QuestDefinition> pool, QuestCycle cycle, String periodKey, int count) {
		Objects.requireNonNull(pool, "pool");
		Objects.requireNonNull(cycle, "cycle");
		Objects.requireNonNull(periodKey, "periodKey");
		if (count <= 0 || pool.isEmpty()) {
			return List.of();
		}
		List<QuestDefinition> eligible = new ArrayList<>();
		for (QuestDefinition q : pool) {
			if (q.cycle() == cycle) {
				eligible.add(q);
			}
		}
		if (eligible.isEmpty()) {
			return List.of();
		}
		long seed = seedFor(cycle.name() + ":" + periodKey);
		Collections.shuffle(eligible, new Random(seed));
		int limit = Math.min(count, eligible.size());
		return List.copyOf(eligible.subList(0, limit));
	}

	static long seedFor(String key) {
		try {
			MessageDigest md = MessageDigest.getInstance("SHA-256");
			byte[] digest = md.digest(key.getBytes(StandardCharsets.UTF_8));
			long seed = 0L;
			for (int i = 0; i < 8; i++) {
				seed = (seed << 8) | (digest[i] & 0xFFL);
			}
			return seed;
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException("SHA-256 unavailable", e);
		}
	}
}
