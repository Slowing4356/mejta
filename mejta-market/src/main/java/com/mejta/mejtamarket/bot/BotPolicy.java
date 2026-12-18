package com.mejta.mejtamarket.bot;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.random.RandomGenerator;

/**
 * The market bot's rules, free of the game so they can be tested.
 *
 * <p><b>No arbitrage.</b> The bot buys at {@code reference * buyFactor} or less (rounded down) and sells at
 * {@code reference * sellFactor} or more (rounded up), with {@code buyFactor < 1 < sellFactor}. Buying from
 * the bot and selling back always loses at least the spread, plus the sales tax on the player's side.
 *
 * <p><b>Fair markprice bands.</b> The bot only buys a player's listing when its unit price is within
 * {@code [floor(ref * 0.5), buyPrice]}, and only fills a player's buy order when its unit price is within
 * {@code [sellPrice, ceil(ref * band)]}.
 */
public final class BotPolicy {
	/** Hot Demand buy-order multiplier (+15% bonus). */
	public static final double HOT_DEMAND_BONUS = 1.15;
	private static final long DAY_MILLIS = 86_400_000L;

	public enum Action {
		/** Buy a player's listing that is cheap enough. */
		BUY_LISTING,
		/** Sell into a player's buy order that pays enough. */
		FILL_ORDER,
		/** Put some of the price list's items on sale. */
		LIST_ITEMS,
		/** Open a buy order that players can sell into. */
		PLACE_ORDER
	}

	private BotPolicy() {
	}

	/**
	 * How likely the bot is to act when its timer fires: {@code 1} with up to {@code fullPlayers} online,
	 * {@code 0} from {@code maxPlayers} on, and falling evenly in between.
	 */
	public static double activity(int online, int fullPlayers, int maxPlayers) {
		if (online <= fullPlayers) {
			return 1.0;
		}
		if (online >= maxPlayers || maxPlayers <= fullPlayers) {
			return 0.0;
		}
		return (double) (maxPlayers - online) / (maxPlayers - fullPlayers);
	}

	/** Lowest fair unit price the bot accepts when buying a listing: {@code floor(reference * 0.5)}. */
	public static long minFairBuyPrice(long reference) {
		if (reference <= 0) {
			return 0;
		}
		return Math.max(0L, (long) Math.floor(reference * 0.5));
	}

	/** Highest unit price the bot pays; at least 1 below what it sells for. */
	public static long buyPrice(long reference, double buyFactor) {
		if (reference <= 0) {
			return 0;
		}
		return Math.max(0, (long) Math.floor(reference * Math.min(buyFactor, 0.99)));
	}

	/**
	 * Unit price a bot buy order pays for a daily Hot Demand item (+15% bonus), safely capped
	 * strictly below {@link #sellPrice(long, double, double)} so zero arbitrage exists.
	 */
	public static long hotBuyPrice(long reference, double buyFactor, double sellFactor) {
		long base = buyPrice(reference, buyFactor);
		if (base <= 0) {
			return 0;
		}
		long boosted = (long) Math.floor(base * HOT_DEMAND_BONUS);
		long maxSafe = sellPrice(reference, buyFactor, sellFactor) - 1;
		return Math.max(base, Math.min(boosted, maxSafe));
	}

	/** Deterministic daily rotating subset of {@code items} for Hot Demand (+15% buy orders). */
	public static List<String> hotItems(List<String> items, long now, int count) {
		if (items == null || items.isEmpty() || count <= 0) {
			return List.of();
		}
		List<String> pool = new ArrayList<>(items);
		Collections.sort(pool);
		long day = Math.floorDiv(now, DAY_MILLIS);
		Collections.shuffle(pool, new Random(day * 0x9E3779B97F4A7C15L ^ 0x517CC1B727220A95L));
		return List.copyOf(pool.subList(0, Math.min(count, pool.size())));
	}

	/** Lowest unit price the bot sells for; always above what it pays. */
	public static long sellPrice(long reference, double buyFactor, double sellFactor) {
		if (reference <= 0) {
			return 1;
		}
		long sell = (long) Math.ceil(reference * Math.max(sellFactor, 1.01));
		return Math.max(sell, buyPrice(reference, buyFactor) + 1);
	}

	/** Highest fair unit price the bot accepts when filling a player's buy order: {@code ceil(reference * band)}. */
	public static long maxFairOrderPrice(long reference, double band) {
		if (reference <= 0) {
			return 0;
		}
		return Math.max(1L, (long) Math.ceil(reference * Math.max(1.0, band)));
	}

	/**
	 * Whether a listing of {@code count} items for {@code totalPrice} is strictly within the fair markprice
	 * range {@code [floor(ref * 0.5), buyPrice]} per item.
	 */
	public static boolean isFairListingPrice(long totalPrice, int count, long reference, double buyFactor) {
		if (totalPrice <= 0 || count <= 0 || reference <= 0) {
			return false;
		}
		long min = minFairBuyPrice(reference);
		long max = buyPrice(reference, buyFactor);
		if (max <= 0 || min > max) {
			return false;
		}
		BigInteger total = BigInteger.valueOf(totalPrice);
		BigInteger minTotal = BigInteger.valueOf(min).multiply(BigInteger.valueOf(count));
		BigInteger maxTotal = BigInteger.valueOf(max).multiply(BigInteger.valueOf(count));
		return total.compareTo(minTotal) >= 0 && total.compareTo(maxTotal) <= 0;
	}

	/**
	 * Whether a player buy order's {@code unitPrice} is strictly within the fair markprice range
	 * {@code [sellPrice, ceil(ref * band)]}.
	 */
	public static boolean isFairOrderPrice(long unitPrice, long reference, double buyFactor, double sellFactor, double band) {
		if (unitPrice <= 0 || reference <= 0) {
			return false;
		}
		long min = sellPrice(reference, buyFactor, sellFactor);
		long max = maxFairOrderPrice(reference, band);
		return min <= max && unitPrice >= min && unitPrice <= max && buyPrice(reference, buyFactor) < min;
	}

	/** Minutes until the next action: uniformly between the two limits (in either order). */
	public static int nextDelayMinutes(RandomGenerator random, int min, int max) {
		int lo = Math.max(1, Math.min(min, max));
		int hi = Math.max(lo, Math.max(min, max));
		return lo + random.nextInt(hi - lo + 1);
	}

	/** A min..max range of minutes between bot actions. */
	public record DelayRange(int minMinutes, int maxMinutes) {
	}

	/**
	 * The action interval for the current number of active players: the quiet range up to
	 * {@code fullPlayers}, scaling towards the busy range as the player count approaches {@code maxPlayers}.
	 */
	public static DelayRange intervalRange(int activePlayers, int quietMin, int quietMax, int busyMin, int busyMax,
			int fullPlayers, int maxPlayers) {
		int qLo = Math.max(1, Math.min(quietMin, quietMax));
		int qHi = Math.max(qLo, Math.max(quietMin, quietMax));
		int bLo = Math.max(1, Math.min(busyMin, busyMax));
		int bHi = Math.max(bLo, Math.max(busyMin, busyMax));
		if (activePlayers <= fullPlayers) {
			return new DelayRange(qLo, qHi);
		}
		if (maxPlayers <= fullPlayers) {
			return new DelayRange(bLo, bHi);
		}
		double progress = Math.min(1.0, (double) (activePlayers - fullPlayers) / (maxPlayers - fullPlayers));
		int lo = (int) Math.ceil(qLo + progress * (bLo - qLo));
		int hi = (int) Math.ceil(qHi + progress * (bHi - qHi));
		lo = Math.max(1, lo);
		hi = Math.max(lo, hi);
		return new DelayRange(lo, hi);
	}

	/** Minutes until the next action, scaled by the number of active players. */
	public static int nextDelayMinutes(RandomGenerator random, int activePlayers, int quietMin, int quietMax, int busyMin,
			int busyMax, int fullPlayers, int maxPlayers) {
		DelayRange range = intervalRange(activePlayers, quietMin, quietMax, busyMin, busyMax, fullPlayers, maxPlayers);
		return nextDelayMinutes(random, range.minMinutes(), range.maxMinutes());
	}

	/**
	 * How many items the bot moves in one action: about a tenth of what it may spend, in whole stacks'
	 * worth of small portions, at least 1 and at most {@code maxCount}.
	 *
	 * @return {@code 0} if not even one item is affordable
	 */
	public static int quantity(RandomGenerator random, long unitPrice, long spendable, int maxCount) {
		if (unitPrice <= 0 || spendable < unitPrice || maxCount <= 0) {
			return 0;
		}
		long affordable = Math.min(maxCount, spendable / unitPrice);
		// Spend up to a tenth of the budget at once, so one action never empties it.
		long portion = Math.max(1, Math.min(affordable, Math.max(1, spendable / 10 / unitPrice)));
		long count = 1 + random.nextLong(portion);
		return (int) Math.min(count, affordable);
	}

	/**
	 * Picks what to do. Actions whose preconditions fail get no weight; buying and selling to players
	 * first (that is what keeps a quiet market moving), then keeping listings and orders stocked.
	 *
	 * @return {@code null} if nothing can be done
	 */
	public static Action choose(RandomGenerator random, boolean cheapListing, boolean payingOrder, boolean mayList, boolean mayOrder) {
		return choose(random, cheapListing, payingOrder, mayList, mayOrder, false);
	}

	/**
	 * Picks what to do. When {@code preferBuys} is true (few players online), buying player listings and
	 * filling buy orders are weighted higher and the bot's own listings/orders lower.
	 */
	public static Action choose(RandomGenerator random, boolean cheapListing, boolean payingOrder, boolean mayList, boolean mayOrder,
			boolean preferBuys) {
		int wBuy = cheapListing ? (preferBuys ? 6 : 4) : 0;
		int wFill = payingOrder ? (preferBuys ? 6 : 4) : 0;
		int wList = mayList ? (preferBuys ? 1 : 2) : 0;
		int wOrder = mayOrder ? (preferBuys ? 1 : 2) : 0;
		int total = wBuy + wFill + wList + wOrder;
		if (total == 0) {
			return null;
		}
		int r = random.nextInt(total);
		if ((r -= wBuy) < 0) {
			return Action.BUY_LISTING;
		}
		if ((r -= wFill) < 0) {
			return Action.FILL_ORDER;
		}
		if ((r -= wList) < 0) {
			return Action.LIST_ITEMS;
		}
		return Action.PLACE_ORDER;
	}
}
