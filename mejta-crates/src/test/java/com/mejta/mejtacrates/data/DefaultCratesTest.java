package com.mejta.mejtacrates.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;

import com.mejta.mejtacrates.CrateSettings;

class DefaultCratesTest {
	@Test
	void allFiveTieredCratesExistWithExpectedCountsAndWeights() {
		List<String> expectedIds = List.of("common", "adventurer", "explorer", "heroic", "mythic");
		assertEquals(expectedIds, DefaultCrates.ids());

		List<Crate> crates = DefaultCrates.buildAll(null, 2);
		assertEquals(5, crates.size());
		Map<String, Crate> byId = crates.stream().collect(Collectors.toMap(Crate::id, Function.identity()));
		assertEquals(expectedIds, crates.stream().map(Crate::id).toList());

		for (Crate crate : crates) {
			int count = crate.rewards().size();
			assertTrue(count >= 20 && count <= 30, crate.id() + " reward count out of range: " + count);
			assertTrue(crate.icon().isPresent(), crate.id() + " missing icon");

			double totalWeight = Roll.totalWeight(crate.rewards());
			assertEquals(1000.0, totalWeight, 1e-9, crate.id() + " total weight");

			double minWeight = crate.rewards().stream().mapToDouble(Reward::weight).min().orElseThrow();
			double topChaseChance = minWeight / totalWeight;
			assertTrue(topChaseChance <= 0.01, crate.id() + " top chase chance too high: " + topChaseChance);

			List<Reward> broadcasts = crate.rewards().stream()
					.filter(r -> r.broadcast().orElse(false))
					.toList();
			assertFalse(broadcasts.isEmpty(), crate.id() + " must have at least one broadcast chase reward");
			for (Reward r : broadcasts) {
				assertTrue(r.weight() / totalWeight <= 0.01,
						crate.id() + " broadcast reward must have <= 1% rarity");
			}

			// Even when economy is unavailable (money rewards excluded), chase rewards remain <= 1.0%
			List<Reward> nonMoney = crate.eligible(r -> !r.paysMoney());
			double nonMoneyTotal = Roll.totalWeight(nonMoney);
			assertTrue(minWeight / nonMoneyTotal <= 0.01, crate.id() + " non-money chase chance too high");

			// Round-trips cleanly through Crate JSON
			List<String> problems = new ArrayList<>();
			Crate parsed = Crate.fromJson(crate.id(), crate.toJson(), problems);
			assertTrue(problems.isEmpty(), crate.id() + " JSON problems: " + problems);
			assertEquals(crate, parsed);
		}

		assertEquals(24, byId.get("common").rewards().size());
		assertEquals(25, byId.get("adventurer").rewards().size());
		assertEquals(26, byId.get("explorer").rewards().size());
		assertEquals(26, byId.get("heroic").rewards().size());
		assertEquals(26, byId.get("mythic").rewards().size());
	}

	@Test
	void defaultsReferenceTieredCratesInsteadOfExample() {
		assertEquals("explorer", CrateSettings.KEYALL_CRATE.defaultValue());
		List<ClaimTier> claims = CrateSettings.claims(null);
		assertEquals(List.of("explorer", "heroic", "mythic"),
				claims.stream().map(ClaimTier::crate).toList());
	}
}
