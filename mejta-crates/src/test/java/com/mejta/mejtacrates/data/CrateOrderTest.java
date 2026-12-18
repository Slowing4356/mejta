package com.mejta.mejtacrates.data;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;

class CrateOrderTest {
	private static Crate crate(String id, String name) {
		return new Crate(id, name, "GOLD", Optional.empty(), Optional.empty(), List.of());
	}

	private static final List<Crate> CRATES = List.of(
			crate("adventurer", "Adventurer Crate"),
			crate("common", "Common Crate"),
			crate("mythic", "Mythic Crate"),
			crate("vip", "VIP Crate"),
			crate("beta", "Beta Crate"),
			crate("explorer", "Explorer Crate"),
			crate("heroic", "Heroic Crate"));

	private static List<String> ids(List<Crate> crates) {
		return crates.stream().map(Crate::id).toList();
	}

	@Test
	void tierOrderPutsBuiltInLadderFirstAndOthersAlphabetically() {
		assertEquals(List.of("common", "adventurer", "explorer", "heroic", "mythic", "beta", "vip"),
				ids(CrateOrder.sort(CRATES, CrateOrder.TIER, "")));
	}

	@Test
	void alphabeticalOrdersById() {
		assertEquals(List.of("adventurer", "beta", "common", "explorer", "heroic", "mythic", "vip"),
				ids(CrateOrder.sort(CRATES, CrateOrder.ALPHABETICAL, "")));
	}

	@Test
	void nameOrdersByDisplayName() {
		assertEquals(List.of("adventurer", "beta", "common", "explorer", "heroic", "mythic", "vip"),
				ids(CrateOrder.sort(CRATES, CrateOrder.NAME, "")));
		assertEquals(List.of("beta", "common", "vip"),
				ids(CrateOrder.sort(List.of(crate("vip", "VIP Crate"), crate("beta", "Beta Crate"), crate("common", "Common Crate")),
						CrateOrder.NAME, "")));
	}

	@Test
	void customOrderFollowsConfiguredIdsThenAlphabetical() {
		assertEquals(List.of("mythic", "vip", "adventurer", "beta", "common", "explorer", "heroic"),
				ids(CrateOrder.sort(CRATES, CrateOrder.CUSTOM, "Mythic, vip")));
		assertEquals(List.of("adventurer", "beta", "common", "explorer", "heroic", "mythic", "vip"),
				ids(CrateOrder.sort(CRATES, CrateOrder.CUSTOM, "   ")));
	}

	@Test
	void unknownModeFallsBackToTierOrder() {
		assertEquals(ids(CrateOrder.sort(CRATES, CrateOrder.TIER, "")),
				ids(CrateOrder.sort(CRATES, "something-else", "")));
	}
}
