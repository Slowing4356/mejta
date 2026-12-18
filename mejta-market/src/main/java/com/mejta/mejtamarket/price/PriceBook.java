package com.mejta.mejtamarket.price;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.OptionalLong;
import java.util.UUID;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * Reference prices of items, worked out from what players really paid each other and from
 * supply and demand on the market.
 *
 * <p>Built to be hard to manipulate:
 * <ul>
 * <li>Only trades between two different players count; the bot's own trades never do.</li>
 * <li>All trades of one buyer and seller pair on one day count as one sample (their volume-weighted
 * average, volume capped), so two accounts trading back and forth add a single sample per day.</li>
 * <li>Until {@link Params#minSamples} samples exist, the item's base price is used.</li>
 * <li>The samples' top and bottom fifth are dropped, then the rest are combined by volume.</li>
 * <li>Open player listings push the price down and open player buy orders push it up (the bot's
 * own orders and listings do not count).</li>
 * <li>A reference price stays within {@link Params#minFactor}..{@link Params#maxFactor} of the base
 * price, moves at most {@link Params#maxDailyChange} per day, and drifts back towards the base
 * price when nobody trades.</li>
 * </ul>
 * Not thread-safe; used on the server thread.
 */
public final class PriceBook {
	/** Stands for the market bot as buyer or seller. */
	public static final UUID BOT = new UUID(0L, 0x6d61726b6574L);
	static final long DAY = 86_400_000L;
	static final long SNAPSHOT_GAP = 6 * 3_600_000L;
	/** Trades kept per item, newest last. */
	static final int MAX_TRADES = 256;
	/** Price snapshots kept per item (enough for the history window at one every six hours). */
	static final int MAX_POINTS = 512;
	/** Most one buyer/seller/day pair's volume can weigh in the average. */
	static final double MAX_GROUP_WEIGHT = 64.0;

	/**
	 * @param historyDays      trades older than this are ignored
	 * @param minSamples       samples needed before trades count
	 * @param maxDailyChange   e.g. {@code 0.15} for at most 15 % per day
	 * @param minFactor        lowest reference price as a share of the base price, e.g. {@code 0.4}
	 * @param maxFactor        highest reference price as a multiple of the base price, e.g. {@code 3.0}
	 * @param pressureStrength how far order/listing imbalance can push the target, e.g. {@code 0.12}
	 */
	public record Params(int historyDays, int minSamples, double maxDailyChange, double minFactor, double maxFactor,
			double pressureStrength) {
	}

	/** Active player supply and demand for one item. */
	public record Signal(long listings, long orders) {
		public static final Signal NONE = new Signal(0, 0);
	}

	public record Trade(long millis, long unitPrice, int count, UUID buyer, UUID seller) {
		public boolean countsForPrices() {
			return !buyer.equals(seller) && !buyer.equals(BOT) && !seller.equals(BOT) && unitPrice > 0;
		}
	}

	private record State(long price, long millis) {
	}

	private record Point(long millis, long price) {
	}

	private record Sample(long price, double weight) {
	}

	private final Map<String, Deque<Trade>> trades = new HashMap<>();
	private final Map<String, State> references = new HashMap<>();
	private final Map<String, Deque<Point>> history = new HashMap<>();

	/** Notes a sale of {@code count} items for {@code totalPrice} in all. */
	public void record(String item, long millis, long totalPrice, int count, UUID buyer, UUID seller) {
		if (count <= 0 || totalPrice <= 0) {
			return;
		}
		Deque<Trade> list = trades.computeIfAbsent(item, k -> new ArrayDeque<>());
		list.addLast(new Trade(millis, Math.max(1, totalPrice / count), count, buyer, seller));
		while (list.size() > MAX_TRADES) {
			list.removeFirst();
		}
	}

	/** What recent player trades say an item is worth, or empty without enough samples. */
	public OptionalLong observed(String item, long now, Params params) {
		Deque<Trade> list = trades.get(item);
		if (list == null) {
			return OptionalLong.empty();
		}
		long since = now - params.historyDays() * DAY;
		Map<String, List<Trade>> groups = new HashMap<>();
		for (Trade t : list) {
			if (t.millis() >= since && t.millis() <= now && t.countsForPrices()) {
				groups.computeIfAbsent(t.buyer() + "/" + t.seller() + "/" + Math.floorDiv(t.millis(), DAY), k -> new ArrayList<>()).add(t);
			}
		}
		if (groups.size() < params.minSamples()) {
			return OptionalLong.empty();
		}
		List<Sample> samples = new ArrayList<>(groups.size());
		for (List<Trade> group : groups.values()) {
			long weighted = 0;
			long volume = 0;
			for (Trade t : group) {
				weighted += t.unitPrice() * (long) t.count();
				volume += t.count();
			}
			if (volume <= 0) {
				continue;
			}
			long price = Math.max(1, weighted / volume);
			samples.add(new Sample(price, Math.min(MAX_GROUP_WEIGHT, (double) volume)));
		}
		if (samples.size() < params.minSamples()) {
			return OptionalLong.empty();
		}
		samples.sort(Comparator.comparingLong(Sample::price));
		int trim = samples.size() / 5;
		List<Sample> kept = samples.subList(trim, samples.size() - trim);
		double weightedPrice = 0;
		double totalWeight = 0;
		for (Sample s : kept) {
			weightedPrice += s.price() * s.weight();
			totalWeight += s.weight();
		}
		if (totalWeight <= 0) {
			return OptionalLong.empty();
		}
		return OptionalLong.of(Math.max(1, Math.round(weightedPrice / totalWeight)));
	}

	/**
	 * The item's reference price now, moved towards what trades and supply/demand say as far as the
	 * daily limit allows.
	 *
	 * @param base the item's base price (admin price list or heuristic), if known
	 * @param signal current player listings and buy orders for the item
	 * @return empty if the item has neither a base price nor enough trades
	 */
	public OptionalLong reference(String item, long now, OptionalLong base, Params params, Signal signal) {
		OptionalLong seen = observed(item, now, params);
		long target;
		if (seen.isPresent()) {
			target = seen.getAsLong();
		} else if (base.isPresent()) {
			target = base.getAsLong();
		} else {
			State old = references.get(item);
			return old == null ? OptionalLong.empty() : OptionalLong.of(old.price());
		}
		if (signal != null && params.pressureStrength() > 0 && (signal.listings() > 0 || signal.orders() > 0)) {
			double imbalance = Math.tanh((signal.orders() - signal.listings()) * 0.5);
			target = Math.max(1, Math.round(target * (1.0 + params.pressureStrength() * imbalance)));
		}
		if (base.isPresent() && base.getAsLong() > 0) {
			long anchor = base.getAsLong();
			long low = Math.max(1, (long) Math.floor(anchor * params.minFactor()));
			long high = Math.max(low, (long) Math.ceil(anchor * params.maxFactor()));
			target = clamp(target, low, high);
		}
		State old = references.get(item);
		long price;
		if (old == null) {
			// The first reference is the base price when there is one: trades and demand only ever nudge it.
			price = base.isPresent() ? base.getAsLong() : target;
		} else {
			double days = Math.max(0, now - old.millis()) / (double) DAY;
			double factor = Math.pow(1.0 + Math.max(0.0001, params.maxDailyChange()), days);
			// Rounded towards the old price, so frequent calls cannot each sneak in a whole extra unit.
			long low = Math.max(1, Math.min(old.price(), (long) Math.ceil(old.price() / factor)));
			long high = Math.max(old.price(), (long) Math.floor(old.price() * factor));
			price = clamp(target, low, high);
			if (price == old.price()) {
				snapshot(item, now, price);
				// Unchanged: keep the old time, so slow drifts still add up across many small steps.
				return OptionalLong.of(price);
			}
		}
		references.put(item, new State(price, now));
		snapshot(item, now, price);
		return OptionalLong.of(price);
	}

	/** Convenience overload without supply/demand signals. */
	public OptionalLong reference(String item, long now, OptionalLong base, Params params) {
		return reference(item, now, base, params, Signal.NONE);
	}

	private void snapshot(String item, long now, long price) {
		Deque<Point> points = history.computeIfAbsent(item, k -> new ArrayDeque<>());
		Point last = points.peekLast();
		if (last == null || price != last.price() || now - last.millis() >= SNAPSHOT_GAP) {
			points.addLast(new Point(now, price));
			while (points.size() > MAX_POINTS) {
				points.removeFirst();
			}
		}
	}

	/** The last reference price worked out for the item, without updating it. */
	public OptionalLong lastReference(String item) {
		State s = references.get(item);
		return s == null ? OptionalLong.empty() : OptionalLong.of(s.price());
	}

	/** The item's recorded price at or before {@code now - 24 hours}, if the history reaches back that far. */
	public OptionalLong price24hAgo(String item, long now) {
		Deque<Point> points = history.get(item);
		if (points == null) {
			return OptionalLong.empty();
		}
		long cutoff = now - DAY;
		long price = 0;
		boolean found = false;
		for (Point p : points) {
			if (p.millis() <= cutoff) {
				price = p.price();
				found = true;
			} else {
				break;
			}
		}
		return found ? OptionalLong.of(price) : OptionalLong.empty();
	}

	/** Optional percentage change from 24 hours ago to {@code current}, if a snapshot exists that old. */
	public OptionalDouble change24h(String item, long now, long current) {
		OptionalLong old = price24hAgo(item, now);
		if (old.isEmpty() || old.getAsLong() <= 0) {
			return OptionalDouble.empty();
		}
		return OptionalDouble.of((double) (current - old.getAsLong()) / old.getAsLong());
	}

	/** Trades of the item still within the history window, newest first (for the price history view). */
	public List<Trade> recent(String item, long now, int historyDays, int limit) {
		Deque<Trade> list = trades.get(item);
		List<Trade> out = new ArrayList<>();
		if (list == null) {
			return out;
		}
		long since = now - historyDays * DAY;
		var it = list.descendingIterator();
		while (it.hasNext() && out.size() < limit) {
			Trade t = it.next();
			if (t.millis() >= since) {
				out.add(t);
			}
		}
		return out;
	}

	/** Drops trades and snapshots older than the history window and items left without any. */
	public void prune(long now, int historyDays) {
		long since = now - historyDays * DAY;
		trades.values().forEach(list -> list.removeIf(t -> t.millis() < since));
		trades.values().removeIf(Deque::isEmpty);
		history.values().forEach(points -> {
			// Keep one point at or before the window so a 24h comparison still works near the edge.
			while (points.size() > 1 && points.peekFirst().millis() < since) {
				points.removeFirst();
			}
		});
		history.values().removeIf(Deque::isEmpty);
	}

	static long median(List<Long> values) {
		List<Long> sorted = new ArrayList<>(values);
		Collections.sort(sorted);
		int n = sorted.size();
		if (n % 2 == 1) {
			return sorted.get(n / 2);
		}
		long a = sorted.get(n / 2 - 1);
		long b = sorted.get(n / 2);
		return a + (b - a) / 2;
	}

	private static long clamp(long value, long low, long high) {
		return Math.max(low, Math.min(high, value));
	}

	public JsonObject toJson() {
		JsonObject root = new JsonObject();
		JsonObject t = new JsonObject();
		trades.forEach((item, list) -> {
			JsonArray arr = new JsonArray();
			for (Trade trade : list) {
				JsonArray row = new JsonArray();
				row.add(trade.millis());
				row.add(trade.unitPrice());
				row.add(trade.count());
				row.add(trade.buyer().toString());
				row.add(trade.seller().toString());
				arr.add(row);
			}
			t.add(item, arr);
		});
		root.add("trades", t);
		JsonObject r = new JsonObject();
		references.forEach((item, s) -> {
			JsonArray row = new JsonArray();
			row.add(s.price());
			row.add(s.millis());
			r.add(item, row);
		});
		root.add("references", r);
		JsonObject h = new JsonObject();
		history.forEach((item, points) -> {
			JsonArray arr = new JsonArray();
			for (Point p : points) {
				JsonArray row = new JsonArray();
				row.add(p.millis());
				row.add(p.price());
				arr.add(row);
			}
			h.add(item, arr);
		});
		root.add("history", h);
		return root;
	}

	/** Reads what {@link #toJson} wrote; damaged entries are skipped. */
	public static PriceBook fromJson(JsonObject root) {
		PriceBook book = new PriceBook();
		if (root.has("trades") && root.get("trades").isJsonObject()) {
			for (Map.Entry<String, JsonElement> e : root.getAsJsonObject("trades").entrySet()) {
				if (!e.getValue().isJsonArray()) {
					continue;
				}
				Deque<Trade> list = new ArrayDeque<>();
				for (JsonElement row : e.getValue().getAsJsonArray()) {
					try {
						JsonArray a = row.getAsJsonArray();
						if (a.size() >= 5) {
							list.addLast(new Trade(a.get(0).getAsLong(), a.get(1).getAsLong(), Math.max(1, a.get(2).getAsInt()),
									UUID.fromString(a.get(3).getAsString()), UUID.fromString(a.get(4).getAsString())));
						} else {
							// Old format: [millis, unitPrice, buyer, seller]
							list.addLast(new Trade(a.get(0).getAsLong(), a.get(1).getAsLong(), 1,
									UUID.fromString(a.get(2).getAsString()), UUID.fromString(a.get(3).getAsString())));
						}
					} catch (RuntimeException ignored) {
						// damaged row: skipped
					}
				}
				if (!list.isEmpty()) {
					book.trades.put(e.getKey(), list);
				}
			}
		}
		if (root.has("references") && root.get("references").isJsonObject()) {
			for (Map.Entry<String, JsonElement> e : root.getAsJsonObject("references").entrySet()) {
				try {
					JsonArray a = e.getValue().getAsJsonArray();
					book.references.put(e.getKey(), new State(a.get(0).getAsLong(), a.get(1).getAsLong()));
				} catch (RuntimeException ignored) {
					// damaged entry: worked out again
				}
			}
		}
		if (root.has("history") && root.get("history").isJsonObject()) {
			for (Map.Entry<String, JsonElement> e : root.getAsJsonObject("history").entrySet()) {
				if (!e.getValue().isJsonArray()) {
					continue;
				}
				Deque<Point> points = new ArrayDeque<>();
				for (JsonElement row : e.getValue().getAsJsonArray()) {
					try {
						JsonArray a = row.getAsJsonArray();
						points.addLast(new Point(a.get(0).getAsLong(), a.get(1).getAsLong()));
					} catch (RuntimeException ignored) {
						// damaged point: skipped
					}
				}
				if (!points.isEmpty()) {
					book.history.put(e.getKey(), points);
				}
			}
		}
		return book;
	}
}
