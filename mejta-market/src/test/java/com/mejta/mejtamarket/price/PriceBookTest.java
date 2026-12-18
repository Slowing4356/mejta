package com.mejta.mejtamarket.price;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.OptionalLong;
import java.util.UUID;

import org.junit.jupiter.api.Test;

class PriceBookTest {
	private static final PriceBook.Params PARAMS = new PriceBook.Params(14, 3, 0.15, 0.4, 3.0, 0.12);
	private static final long NOW = 100 * PriceBook.DAY;
	private static final UUID A = new UUID(0, 1);
	private static final UUID B = new UUID(0, 2);
	private static final UUID C = new UUID(0, 3);

	@Test
	void basePriceUntilEnoughDistinctTrades() {
		PriceBook book = new PriceBook();
		// Ten trades between the same two players on one day are one sample.
		for (int i = 0; i < 10; i++) {
			book.record("x", NOW, 500, 1, A, B);
		}
		assertTrue(book.observed("x", NOW, PARAMS).isEmpty());
		assertEquals(100, book.reference("x", NOW, OptionalLong.of(100), PARAMS).getAsLong());
	}

	@Test
	void botTradesNeverCount() {
		PriceBook book = new PriceBook();
		book.record("x", NOW, 900, 1, PriceBook.BOT, A);
		book.record("x", NOW, 900, 1, B, PriceBook.BOT);
		book.record("x", NOW, 900, 1, C, PriceBook.BOT);
		assertTrue(book.observed("x", NOW, PARAMS).isEmpty());
	}

	@Test
	void volumeWeightedSamplesMoveThePrice() {
		PriceBook book = new PriceBook();
		// Three distinct pairs on one day: 100, 100, and a big 200 trade.
		book.record("x", NOW, 100, 1, A, B);
		book.record("x", NOW, 100, 1, B, C);
		book.record("x", NOW, 2000, 10, C, A);
		assertEquals(183, book.observed("x", NOW, PARAMS).getAsLong());
	}

	@Test
	void referenceMovesAtMostTheDailyLimitAndStaysInTheBand() {
		PriceBook book = new PriceBook();
		assertEquals(100, book.reference("x", NOW, OptionalLong.of(100), PARAMS).getAsLong());
		// Players suddenly trade at 10x.
		book.record("x", NOW, 1000, 1, A, B);
		book.record("x", NOW, 1000, 1, B, C);
		book.record("x", NOW, 1000, 1, C, A);
		// Asked every minute for a day: rounding must not add up to more than 15 %.
		long last = 100;
		for (long t = NOW; t <= NOW + PriceBook.DAY; t += 60_000) {
			last = book.reference("x", t, OptionalLong.of(100), PARAMS).getAsLong();
		}
		assertTrue(last >= 105 && last <= 115, "after one day: " + last);
		// Weeks later it is capped at 3x the base price.
		long later = book.reference("x", NOW + 13 * PriceBook.DAY, OptionalLong.of(100), PARAMS).getAsLong();
		assertEquals(300, later);
	}

	@Test
	void listingsPushDownOrdersPushUpAndQuietDriftsBackToBase() {
		PriceBook book = new PriceBook();
		long now = NOW;
		assertEquals(100, book.reference("x", now, OptionalLong.of(100), PARAMS).getAsLong());
		// Several buy orders and no listings: target 112 (within the 15%/day limit).
		long up = book.reference("x", now + PriceBook.DAY, OptionalLong.of(100), PARAMS, new PriceBook.Signal(0, 5)).getAsLong();
		assertEquals(112, up);
		// Several listings and no orders: target 88.
		PriceBook other = new PriceBook();
		assertEquals(100, other.reference("y", now, OptionalLong.of(100), PARAMS).getAsLong());
		long down = other.reference("y", now + PriceBook.DAY, OptionalLong.of(100), PARAMS, new PriceBook.Signal(5, 0)).getAsLong();
		assertEquals(88, down);
		// With no trades or orders, the price drifts back to the base price.
		long back = book.reference("x", now + 10 * PriceBook.DAY, OptionalLong.of(100), PARAMS, PriceBook.Signal.NONE).getAsLong();
		assertEquals(100, back);
	}

	@Test
	void tracks24hChangeFromPriceHistory() {
		PriceBook book = new PriceBook();
		assertEquals(100, book.reference("x", NOW, OptionalLong.of(100), PARAMS).getAsLong());
		long later = book.reference("x", NOW + PriceBook.DAY, OptionalLong.of(100), PARAMS, new PriceBook.Signal(0, 5)).getAsLong();
		assertEquals(112, later);
		assertEquals(0.12, book.change24h("x", NOW + PriceBook.DAY, later).orElseThrow(), 0.01);
	}

	@Test
	void trimmedVolumeAverageIgnoresOutliers() {
		PriceBook book = new PriceBook();
		UUID[] p = {A, B, C, new UUID(0, 4), new UUID(0, 5)};
		long[] prices = {10, 100, 101, 102, 100_000};
		for (int i = 0; i < prices.length; i++) {
			book.record("x", NOW, prices[i], 1, p[i], p[(i + 1) % p.length]);
		}
		assertEquals(101, book.observed("x", NOW, PARAMS).getAsLong());
	}

	@Test
	void survivesJsonAndReadsOldTradeRows() {
		PriceBook book = new PriceBook();
		book.record("x", NOW, 300, 3, A, B);
		book.reference("x", NOW, OptionalLong.of(100), PARAMS);
		PriceBook copy = PriceBook.fromJson(book.toJson());
		assertEquals(book.toJson(), copy.toJson());

		// Old rows had no count: [millis, unitPrice, buyer, seller].
		com.google.gson.JsonObject root = new com.google.gson.JsonObject();
		com.google.gson.JsonObject trades = new com.google.gson.JsonObject();
		com.google.gson.JsonArray rows = new com.google.gson.JsonArray();
		com.google.gson.JsonArray row = new com.google.gson.JsonArray();
		row.add(NOW);
		row.add(500);
		row.add(A.toString());
		row.add(B.toString());
		rows.add(row);
		trades.add("x", rows);
		root.add("trades", trades);
		PriceBook old = PriceBook.fromJson(root);
		assertEquals(500, old.recent("x", NOW, 14, 5).get(0).unitPrice());
		assertEquals(1, old.recent("x", NOW, 14, 5).get(0).count());
	}
}
