package com.mejta.mejtamarket.bot;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.random.RandomGenerator;

import org.junit.jupiter.api.Test;

class BotPolicyTest {
	@Test
	void buyingFromTheBotAndSellingBackAlwaysLoses() {
		for (long ref = 1; ref < 5_000; ref += 7) {
			for (double buy : new double[] {0.10, 0.75, 0.95}) {
				for (double sell : new double[] {1.05, 1.15, 5.0}) {
					assertTrue(BotPolicy.buyPrice(ref, buy) < BotPolicy.sellPrice(ref, buy, sell), ref + " " + buy + " " + sell);
				}
			}
		}
	}

	@Test
	void fairListingPriceEnforcesMarkpriceRange() {
		long ref = 10_000; // 100.00
		double buyFactor = 0.75;
		assertEquals(5_000, BotPolicy.minFairBuyPrice(ref));
		assertEquals(7_500, BotPolicy.buyPrice(ref, buyFactor));

		// Below floor(ref * 0.5) is rejected
		assertFalse(BotPolicy.isFairListingPrice(4_999, 1, ref, buyFactor));
		assertFalse(BotPolicy.isFairListingPrice(1_000, 1, ref, buyFactor));
		// Above buyPrice is rejected
		assertFalse(BotPolicy.isFairListingPrice(7_501, 1, ref, buyFactor));
		// Bounds inclusive are accepted
		assertTrue(BotPolicy.isFairListingPrice(5_000, 1, ref, buyFactor));
		assertTrue(BotPolicy.isFairListingPrice(6_000, 1, ref, buyFactor));
		assertTrue(BotPolicy.isFairListingPrice(7_500, 1, ref, buyFactor));
		// Multi-item lot checks total against [min * count, max * count]
		assertFalse(BotPolicy.isFairListingPrice(14_999, 3, ref, buyFactor));
		assertTrue(BotPolicy.isFairListingPrice(15_000, 3, ref, buyFactor));
		assertTrue(BotPolicy.isFairListingPrice(22_500, 3, ref, buyFactor));
		assertFalse(BotPolicy.isFairListingPrice(22_501, 3, ref, buyFactor));
	}

	@Test
	void fairOrderPriceEnforcesMarkpriceRangeAndNoArbitrage() {
		long ref = 10_000; // 100.00
		double buyFactor = 0.75;
		double sellFactor = 1.15;
		double band = 2.0;
		assertEquals(11_500, BotPolicy.sellPrice(ref, buyFactor, sellFactor));
		assertEquals(20_000, BotPolicy.maxFairOrderPrice(ref, band));

		// Below sellPrice is rejected (prevents buy-low-from-bot arbitrage)
		assertFalse(BotPolicy.isFairOrderPrice(7_500, ref, buyFactor, sellFactor, band));
		assertFalse(BotPolicy.isFairOrderPrice(11_499, ref, buyFactor, sellFactor, band));
		// Above ceil(ref * band) is rejected
		assertFalse(BotPolicy.isFairOrderPrice(20_001, ref, buyFactor, sellFactor, band));
		// Bounds inclusive are accepted
		assertTrue(BotPolicy.isFairOrderPrice(11_500, ref, buyFactor, sellFactor, band));
		assertTrue(BotPolicy.isFairOrderPrice(15_000, ref, buyFactor, sellFactor, band));
		assertTrue(BotPolicy.isFairOrderPrice(20_000, ref, buyFactor, sellFactor, band));
	}

	@Test
	void activityFadesWithPlayers() {
		assertEquals(1.0, BotPolicy.activity(2, 3, 10));
		assertEquals(0.5, BotPolicy.activity(6, 2, 10), 1e-9);
		assertEquals(0.0, BotPolicy.activity(10, 3, 10));
	}

	@Test
	void botActsFasterWithFewPlayersAndSlowsTowardsMaxPlayers() {
		assertEquals(new BotPolicy.DelayRange(1, 3), BotPolicy.intervalRange(2, 1, 3, 6, 10, 2, 10));
		assertEquals(new BotPolicy.DelayRange(3, 6), BotPolicy.intervalRange(5, 1, 3, 6, 10, 2, 10));
		assertEquals(new BotPolicy.DelayRange(6, 10), BotPolicy.intervalRange(9, 1, 3, 6, 10, 2, 10));
		assertEquals(new BotPolicy.DelayRange(6, 10), BotPolicy.intervalRange(10, 1, 3, 6, 10, 2, 10));
	}

	@Test
	void quietModeWeightsBuyingPlayersHigher() {
		RandomGenerator r = RandomGenerator.of("L64X128MixRandom");
		int buys = 0;
		int rounds = 2000;
		for (int i = 0; i < rounds; i++) {
			BotPolicy.Action action = BotPolicy.choose(r, true, true, true, true, true);
			if (action == BotPolicy.Action.BUY_LISTING || action == BotPolicy.Action.FILL_ORDER) {
				buys++;
			}
		}
		assertTrue(buys > rounds * 0.6, "buys=" + buys);
	}

	@Test
	void quantityStaysAffordableAndSmall() {
		RandomGenerator r = RandomGenerator.of("L64X128MixRandom");
		for (int i = 0; i < 1000; i++) {
			int q = BotPolicy.quantity(r, 75, 10_000, 64);
			assertTrue(q >= 1 && q * 75L <= 1_000 + 75 && q <= 64, "q=" + q);
		}
		assertEquals(0, BotPolicy.quantity(r, 100, 99, 64));
	}

	@Test
	void hotDemandBonusNeverCausesArbitrage() {
		for (long ref = 1; ref < 5_000; ref += 7) {
			for (double buy : new double[] {0.10, 0.75, 0.95}) {
				for (double sell : new double[] {1.05, 1.15, 5.0}) {
					long base = BotPolicy.buyPrice(ref, buy);
					long hot = BotPolicy.hotBuyPrice(ref, buy, sell);
					long sellPrice = BotPolicy.sellPrice(ref, buy, sell);
					assertTrue(hot >= base, ref + " " + buy + " " + sell);
					assertTrue(hot < sellPrice, ref + " " + buy + " " + sell);
				}
			}
		}
		assertEquals(8_625, BotPolicy.hotBuyPrice(10_000, 0.75, 1.15));
		assertEquals(104, BotPolicy.hotBuyPrice(100, 0.95, 1.05));
		assertEquals(0, BotPolicy.hotBuyPrice(1, 0.75, 1.15));
	}

	@Test
	void hotItemsAreDeterministicPerDayAndRotate() {
		List<String> pool = List.of("a", "b", "c", "d", "e", "f", "g", "h", "i", "j");
		long day0 = 1_700_000_000_000L;
		List<String> first = BotPolicy.hotItems(pool, day0, 4);
		assertEquals(4, first.size());
		assertEquals(first, BotPolicy.hotItems(pool, day0 + 3_600_000L, 4));
		List<String> nextDay = BotPolicy.hotItems(pool, day0 + 86_400_000L, 4);
		assertEquals(4, nextDay.size());
		assertFalse(first.equals(nextDay));
		assertTrue(BotPolicy.hotItems(pool, day0, 0).isEmpty());
	}

	@Test
	void choosesOnlyPossibleActions() {
		RandomGenerator r = RandomGenerator.of("L64X128MixRandom");
		for (int i = 0; i < 200; i++) {
			assertEquals(BotPolicy.Action.PLACE_ORDER, BotPolicy.choose(r, false, false, false, true));
		}
		for (int i = 0; i < 500; i++) {
			BotPolicy.Action action = BotPolicy.choose(r, true, true, false, true);
			assertTrue(action != null && action != BotPolicy.Action.LIST_ITEMS, "unexpected action " + action);
		}
		assertEquals(null, BotPolicy.choose(r, false, false, false, false));
	}
}
