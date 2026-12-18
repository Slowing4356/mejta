package com.mejta.mejtacrates.data;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Sort modes for the crate list ({@code list.sort} and {@code list.order} in the settings). */
public final class CrateOrder {
	public static final String TIER = "tier";
	public static final String NAME = "name";
	public static final String ALPHABETICAL = "alphabetical";
	public static final String CUSTOM = "custom";

	private CrateOrder() {
	}

	/**
	 * Returns the crates in the order the given mode asks for: {@code tier} follows the built-in
	 * common -> mythic ladder, {@code name} sorts by shown name, {@code alphabetical} by ID, and {@code custom}
	 * follows the comma-separated IDs in {@code customOrder}. Crates not named by an explicit order follow
	 * alphabetically by ID.
	 */
	public static List<Crate> sort(List<Crate> crates, String mode, String customOrder) {
		List<Crate> sorted = new ArrayList<>(crates);
		String normalised = mode == null ? TIER : mode.strip().toLowerCase(Locale.ROOT);
		switch (normalised) {
			case ALPHABETICAL -> sorted.sort(Comparator.comparing(Crate::id));
			case NAME -> sorted.sort(Comparator.comparing((Crate c) -> c.name().toLowerCase(Locale.ROOT)).thenComparing(Crate::id));
			case CUSTOM -> sorted.sort(byOrder(parseIds(customOrder)));
			case TIER -> sorted.sort(byOrder(DefaultCrates.ids()));
			default -> sorted.sort(byOrder(DefaultCrates.ids()));
		}
		return List.copyOf(sorted);
	}

	private static List<String> parseIds(String order) {
		if (order == null || order.isBlank()) {
			return List.of();
		}
		List<String> ids = new ArrayList<>();
		for (String part : order.split("[,\\s]+")) {
			String id = part.strip().toLowerCase(Locale.ROOT);
			if (!id.isEmpty()) {
				ids.add(id);
			}
		}
		return ids;
	}

	private static Comparator<Crate> byOrder(List<String> order) {
		Map<String, Integer> rank = new HashMap<>();
		for (int i = 0; i < order.size(); i++) {
			rank.putIfAbsent(order.get(i), i);
		}
		return Comparator.comparingInt((Crate c) -> rank.getOrDefault(c.id(), Integer.MAX_VALUE)).thenComparing(Crate::id);
	}
}
