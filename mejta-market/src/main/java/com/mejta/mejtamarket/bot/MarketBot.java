package com.mejta.mejtamarket.bot;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.random.RandomGenerator;

import com.google.gson.JsonElement;

import net.minecraft.ChatFormatting;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import com.mejta.mejtacore.api.MejtaCoreAPI;
import com.mejta.mejtamarket.MarketService;
import com.mejta.mejtamarket.MejtaMarket;
import com.mejta.mejtamarket.MarketSettings;
import com.mejta.mejtamarket.data.BuyOrder;
import com.mejta.mejtamarket.data.Lot;
import com.mejta.mejtamarket.price.PriceBook;
import com.mejta.mejtamarket.util.ItemJson;
import com.mejta.mejtamarket.logic.Search;
import com.mejta.mejtamarket.util.MarketItems;
import com.mejta.mejtamarket.util.Msg;

/**
 * The market bot: now and then, while few players are online, it does one small thing that keeps the
 * market moving. It only trades items on the price list, at prices from {@link BotPolicy} around each
 * item's reference price, within its daily budget and stock (see {@link BotLedger}).
 *
 * <p><b>Demand.</b> Searches count as interest in the price-list items they match ({@link Demand}). The bot
 * lists items with more interest more often, and when someone searches for an item nobody sells, it brings
 * some within about a minute (if it may: same prices, stock, budget and player-count rules as always).
 */
public final class MarketBot {
	private static final int TICKS_PER_MINUTE = 1200;
	/** Searched items the bot will bring soon: item → (ticks left, who searched). */
	private record Restock(int ticksLeft, UUID player) {
	}

	/** Most items one search can show interest in. */
	static final int MAX_MATCHES = 5;
	/** At most this many restocks wait at once. */
	static final int MAX_RESTOCKS = 4;
	/** While below {@code bot.min_orders} (or {@code bot.min_listings} if listing is on), the bot checks this often (ticks). */
	static final int SHELF_TICKS = 600;
	/** Bot buy orders older than 12 hours are rotated out when at {@code bot.max_orders}. */
	static final long STALE_ORDER_MILLIS = 12 * 3_600_000L;

	private final MarketService market;
	private final RandomGenerator random = RandomGenerator.getDefault();
	private int ticksLeft = -1;
	private int shelfTicks;
	private final Map<String, Restock> restocks = new LinkedHashMap<>();

	public MarketBot(MarketService market) {
		this.market = market;
	}

	/** Called every server tick. */
	public void tick(MinecraftServer server) {
		tickRestocks(server);
		if (++shelfTicks >= SHELF_TICKS) {
			shelfTicks = 0;
			tickOrderBoard(server);
			if (market.config().get(MarketSettings.BOT_LIST_ITEMS)) {
				tickShelf(server);
			}
		}
		int active = activePlayers(server);
		if (ticksLeft < 0) {
			reschedule(active);
		}
		if (--ticksLeft > 0) {
			return;
		}
		reschedule(active);
		if (!market.config().get(MarketSettings.BOT_ENABLED) || market.closedReason().isPresent()) {
			return;
		}
		int fullPlayers = market.config().get(MarketSettings.BOT_FULL_PLAYERS);
		if (active >= market.config().get(MarketSettings.BOT_MAX_PLAYERS)) {
			return;
		}
		boolean quiet = active <= fullPlayers;
		act(quiet).ifPresent(what -> MejtaMarket.log().info("{} {}", market.botName(), what));
	}

	/**
	 * Keeps {@code bot.min_orders}..{@code bot.max_orders} active bot buy orders in {@code /orders},
	 * prioritizing daily Hot Demand items (+15% bonus) and rotating out stale orders older than 12 hours.
	 */
	public void tickOrderBoard(MinecraftServer server) {
		if (!market.config().get(MarketSettings.BOT_ENABLED)
				|| !market.config().get(MarketSettings.ORDERS_ENABLED)
				|| market.closedReason().isPresent()) {
			return;
		}
		long now = System.currentTimeMillis();
		int minOrders = market.config().get(MarketSettings.BOT_MIN_ORDERS);
		int maxOrders = Math.max(minOrders, market.config().get(MarketSettings.BOT_MAX_ORDERS));
		if (maxOrders <= 0) {
			return;
		}
		List<BuyOrder> mine = market.store().ordersOf(PriceBook.BOT);
		boolean rotated = false;
		if (mine.size() >= maxOrders) {
			Optional<BuyOrder> stale = mine.stream()
					.filter(o -> now - o.createdMillis() >= STALE_ORDER_MILLIS)
					.min(Comparator.comparingLong(BuyOrder::createdMillis));
			if (stale.isPresent() && market.botCancelOrder(stale.get(), "Rotated")) {
				MejtaMarket.log().info("{} rotated stale order {} ({})", market.botName(), stale.get().id(), stale.get().itemId());
				rotated = true;
			}
		}
		int current = market.store().ordersOf(PriceBook.BOT).size();
		if (current < minOrders || (rotated && current < maxOrders)) {
			List<String> orderable = orderableItems(now);
			if (!orderable.isEmpty()) {
				order(pickOrderItem(orderable, now), now).ifPresent(what -> MejtaMarket.log().info("{} {}", market.botName(), what));
			}
		}
	}

	/** Keeps a few of the bot's listings on sale when {@code bot.list_items_on_ah} is enabled. */
	private void tickShelf(MinecraftServer server) {
		if (!market.config().get(MarketSettings.BOT_ENABLED) || market.closedReason().isPresent()
				|| market.store().listedBy(PriceBook.BOT).size() >= market.config().get(MarketSettings.BOT_MIN_LISTINGS)) {
			return;
		}
		double chance = BotPolicy.activity(activePlayers(server), market.config().get(MarketSettings.BOT_FULL_PLAYERS),
				market.config().get(MarketSettings.BOT_MAX_PLAYERS));
		long now = System.currentTimeMillis();
		List<String> listable = listableItems(now);
		if (listable.isEmpty() || random.nextDouble() >= chance) {
			return;
		}
		list(pickByDemand(listable, now), now).ifPresent(what -> MejtaMarket.log().info("{} {}", market.botName(), what));
	}

	private void reschedule(int activePlayers) {
		int minutes = BotPolicy.nextDelayMinutes(random, activePlayers,
				market.config().get(MarketSettings.BOT_INTERVAL_MIN), market.config().get(MarketSettings.BOT_INTERVAL_MAX),
				market.config().get(MarketSettings.BOT_BUSY_INTERVAL_MIN), market.config().get(MarketSettings.BOT_BUSY_INTERVAL_MAX),
				market.config().get(MarketSettings.BOT_FULL_PLAYERS), market.config().get(MarketSettings.BOT_MAX_PLAYERS));
		ticksLeft = minutes * TICKS_PER_MINUTE;
	}

	/**
	 * A player searched the market. Notes their interest in the price-list items the search matches and,
	 * if one of them is not on sale at all, plans to bring some soon.
	 *
	 * @return the item the bot plans to bring, if any
	 */
	public Optional<String> searched(ServerPlayer player, String query) {
		if (query == null || query.isBlank()) {
			return Optional.empty();
		}
		long now = System.currentTimeMillis();
		List<String> matches = new ArrayList<>();
		for (String id : market.priceList().items()) {
			Optional<Item> item = MarketItems.byId(id);
			if (item.isPresent() && Search.matches(query, id, new ItemStack(item.get()).getHoverName().getString(), "")) {
				matches.add(id);
				if (matches.size() >= MAX_MATCHES) {
					break;
				}
			}
		}
		for (String id : matches) {
			market.demand().searched(player.getUUID(), id, now);
		}
		if (!market.config().get(MarketSettings.BOT_LIST_ITEMS)
				|| !market.config().get(MarketSettings.BOT_ENABLED)
				|| market.closedReason().isPresent()
				|| restocks.size() >= MAX_RESTOCKS) {
			return Optional.empty();
		}
		double chance = BotPolicy.activity(activePlayers(player.level().getServer()), market.config().get(MarketSettings.BOT_FULL_PLAYERS),
				market.config().get(MarketSettings.BOT_MAX_PLAYERS));
		if (random.nextDouble() >= chance) {
			return Optional.empty();
		}
		int dailyStock = market.config().get(MarketSettings.BOT_DAILY_STOCK);
		for (String id : matches) {
			boolean onSale = market.store().listed().stream().anyMatch(l -> l.itemId().equals(id) && !l.expired(now));
			if (!onSale && !restocks.containsKey(id) && market.ledger().stockLeft(id, now, dailyStock) > 0) {
				// 20 to 60 seconds: soon enough to notice, not so fast it looks like a vending machine.
				restocks.put(id, new Restock(400 + random.nextInt(801), player.getUUID()));
				return Optional.of(id);
			}
		}
		return Optional.empty();
	}

	private void tickRestocks(MinecraftServer server) {
		if (restocks.isEmpty()) {
			return;
		}
		List<Map.Entry<String, Restock>> due = new ArrayList<>();
		for (Map.Entry<String, Restock> e : List.copyOf(restocks.entrySet())) {
			Restock r = e.getValue();
			if (r.ticksLeft() <= 1) {
				restocks.remove(e.getKey());
				due.add(e);
			} else {
				restocks.put(e.getKey(), new Restock(r.ticksLeft() - 1, r.player()));
			}
		}
		for (Map.Entry<String, Restock> e : due) {
			if (!market.config().get(MarketSettings.BOT_LIST_ITEMS)
					|| !market.config().get(MarketSettings.BOT_ENABLED)
					|| market.closedReason().isPresent()) {
				return;
			}
			long now = System.currentTimeMillis();
			makeRoom(now);
			Optional<Lot> listed = listLot(e.getKey(), now);
			ServerPlayer p = server.getPlayerList().getPlayer(e.getValue().player());
			if (listed.isPresent() && p != null && market.config().get(MarketSettings.ANNOUNCE_SALES)) {
				p.sendSystemMessage(Msg.highlight(market.botName() + " ").append(Msg.info("just listed " + listed.get().count() + " x "
						+ listed.get().itemName() + " for " + MarketService.money(listed.get().price()) + ". "))
						.append(Msg.button("Show", "/ah search " + listed.get().itemName(), ChatFormatting.GREEN)));
			}
		}
	}

	/** At its listing limit, the bot withdraws its listing that players care least about, to list a searched item. */
	private void makeRoom(long now) {
		List<Lot> mine = market.store().listedBy(PriceBook.BOT);
		if (mine.size() < market.config().get(MarketSettings.BOT_MAX_LISTINGS) || mine.isEmpty()) {
			return;
		}
		mine.stream().min(Comparator.comparingDouble((Lot l) -> market.demand().of(l.itemId(), now)).thenComparingLong(Lot::createdMillis))
				.ifPresent(market::botWithdraw);
	}

	/** Online players who are visible and not AFK: the ones who could trade. */
	static int activePlayers(MinecraftServer server) {
		return (int) MejtaCoreAPI.presence().publiclyOnline(server).stream().filter(p -> !MejtaCoreAPI.status().isAfk(p.getUUID())).count();
	}

	/**
	 * Does one thing now, whatever the number of players.
	 *
	 * @return what it did, or empty if there was nothing it may do
	 */
	public Optional<String> act() {
		return act(false);
	}

	/** Does one thing now; when {@code preferBuys} is true, buying from players is weighted higher. */
	public Optional<String> act(boolean preferBuys) {
		if (market.closedReason().isPresent()) {
			return Optional.empty();
		}
		long now = System.currentTimeMillis();
		Optional<Lot> cheap = cheapestListing(now);
		Optional<BuyOrder> paying = bestOrder(now);
		boolean mayList = market.config().get(MarketSettings.BOT_LIST_ITEMS);
		List<String> listable = mayList ? listableItems(now) : List.of();
		List<String> orderable = market.config().get(MarketSettings.ORDERS_ENABLED) ? orderableItems(now) : List.of();
		BotPolicy.Action action = BotPolicy.choose(random, cheap.isPresent(), paying.isPresent(), !listable.isEmpty(), !orderable.isEmpty(),
				preferBuys);
		if (action == null) {
			return Optional.empty();
		}
		return switch (action) {
			case BUY_LISTING -> buyListing(cheap.get(), now);
			case FILL_ORDER -> fillOrder(paying.get(), now);
			case LIST_ITEMS -> list(pickByDemand(listable, now), now);
			case PLACE_ORDER -> order(pickOrderItem(orderable, now), now);
		};
	}

	private long available(long now) {
		return market.ledger().available(now, MarketService.whole(market.config().get(MarketSettings.BOT_DAILY_BUDGET)),
				MarketService.whole(market.config().get(MarketSettings.BOT_BUDGET_CAP)));
	}

	private double buyFactor() {
		return market.config().get(MarketSettings.BOT_BUY_FACTOR);
	}

	private double sellFactor() {
		return market.config().get(MarketSettings.BOT_SELL_FACTOR);
	}

	private double priceBand() {
		return market.config().get(MarketSettings.PRICE_MAX_FACTOR);
	}

	/** Buys an opted-in player's fair-priced listing if within budget. */
	public Optional<String> buyListing(Lot lot, long now) {
		if (lot == null || lot.seller().equals(PriceBook.BOT) || lot.expired(now)
				|| !market.allowBotTrades(lot.seller())
				|| lot.price() > available(now)
				|| !market.priceList().contains(lot.itemId())
				|| !plain(lot)) {
			return Optional.empty();
		}
		OptionalLong ref = market.reference(lot.itemId());
		if (ref.isEmpty() || !BotPolicy.isFairListingPrice(lot.price(), lot.count(), ref.getAsLong(), buyFactor())) {
			return Optional.empty();
		}
		return market.botBuy(lot)
				? Optional.of("bought " + lot.count() + " x " + lot.itemId() + " from " + lot.sellerName())
				: Optional.empty();
	}

	/** Delivers items into an opted-in player's fair-priced buy order. */
	public Optional<String> fillOrder(BuyOrder order, long now) {
		if (order == null || order.owner().equals(PriceBook.BOT) || order.expired(now)
				|| !market.allowBotTrades(order.owner())
				|| !market.priceList().contains(order.itemId())) {
			return Optional.empty();
		}
		OptionalLong ref = market.reference(order.itemId());
		if (ref.isEmpty() || !BotPolicy.isFairOrderPrice(order.unitPrice(), ref.getAsLong(), buyFactor(), sellFactor(), priceBand())) {
			return Optional.empty();
		}
		int stock = market.ledger().stockLeft(order.itemId(), now, market.config().get(MarketSettings.BOT_DAILY_STOCK));
		int count = Math.min(stock, Math.min(order.remaining(), 64));
		if (count <= 0) {
			return Optional.empty();
		}
		return market.botFill(order, count)
				? Optional.of("sold " + count + " x " + order.itemId() + " into " + order.ownerName() + "'s buy order")
				: Optional.empty();
	}

	/** A player listing of a price-list item, opted-in, plain, affordable and within fair markprice range: the best deal. */
	private Optional<Lot> cheapestListing(long now) {
		long budget = available(now);
		Lot best = null;
		double bestRatio = Double.MAX_VALUE;
		for (Lot lot : market.store().listed()) {
			if (lot.seller().equals(PriceBook.BOT) || lot.expired(now) || lot.price() > budget
					|| !market.allowBotTrades(lot.seller())
					|| !market.priceList().contains(lot.itemId())
					|| !plain(lot)) {
				continue;
			}
			OptionalLong ref = market.reference(lot.itemId());
			if (ref.isEmpty() || !BotPolicy.isFairListingPrice(lot.price(), lot.count(), ref.getAsLong(), buyFactor())) {
				continue;
			}
			double ratio = (double) lot.price() / lot.count() / ref.getAsLong();
			if (ratio < bestRatio) {
				bestRatio = ratio;
				best = lot;
			}
		}
		return Optional.ofNullable(best);
	}

	/** Whether the lot holds the plain item (no enchantments, names or damage): the only kind the bot buys. */
	private boolean plain(Lot lot) {
		Optional<Item> item = MarketItems.byId(lot.itemId());
		if (item.isEmpty() || market.server() == null) {
			return false;
		}
		try {
			JsonElement plain = ItemJson.encode(market.server().registryAccess(), new ItemStack(item.get()));
			return plain.equals(lot.item());
		} catch (RuntimeException e) {
			return false;
		}
	}

	/** A player buy order for a price-list item, opted-in, within fair markprice range, with stock left: the best paying. */
	private Optional<BuyOrder> bestOrder(long now) {
		int dailyStock = market.config().get(MarketSettings.BOT_DAILY_STOCK);
		return market.store().openOrders().stream()
				.filter(o -> !o.owner().equals(PriceBook.BOT) && !o.expired(now)
						&& market.allowBotTrades(o.owner())
						&& market.priceList().contains(o.itemId())
						&& market.ledger().stockLeft(o.itemId(), now, dailyStock) > 0)
				.filter(o -> {
					OptionalLong ref = market.reference(o.itemId());
					return ref.isPresent() && BotPolicy.isFairOrderPrice(o.unitPrice(), ref.getAsLong(), buyFactor(), sellFactor(), priceBand());
				})
				.max(Comparator.comparingDouble(o -> (double) o.unitPrice() / market.reference(o.itemId()).orElse(1)));
	}

	private List<String> listableItems(long now) {
		List<String> out = new ArrayList<>();
		long botListings = market.store().listedBy(PriceBook.BOT).size();
		if (botListings >= market.config().get(MarketSettings.BOT_MAX_LISTINGS)) {
			return out;
		}
		int dailyStock = market.config().get(MarketSettings.BOT_DAILY_STOCK);
		List<String> listed = market.store().listedBy(PriceBook.BOT).stream().map(Lot::itemId).toList();
		for (String id : market.priceList().items()) {
			if (!listed.contains(id) && market.ledger().stockLeft(id, now, dailyStock) > 0 && MarketItems.byId(id).isPresent()) {
				out.add(id);
			}
		}
		return out;
	}

	private List<String> orderableItems(long now) {
		List<String> out = new ArrayList<>();
		List<BuyOrder> mine = market.store().ordersOf(PriceBook.BOT);
		int maxOrders = Math.max(market.config().get(MarketSettings.BOT_MIN_ORDERS),
				market.config().get(MarketSettings.BOT_MAX_ORDERS));
		if (mine.size() >= maxOrders) {
			return out;
		}
		long budget = available(now);
		List<String> ordered = mine.stream().map(BuyOrder::itemId).toList();
		for (String id : market.priceList().items()) {
			if (ordered.contains(id) || MarketItems.byId(id).isEmpty()) {
				continue;
			}
			OptionalLong ref = market.reference(id);
			if (ref.isEmpty()) {
				continue;
			}
			long unit = orderUnitPrice(id, ref.getAsLong(), now);
			if (unit > 0 && budget >= unit) {
				out.add(id);
			}
		}
		return out;
	}

	private long orderUnitPrice(String itemId, long reference, long now) {
		return market.isHotItem(itemId, now)
				? BotPolicy.hotBuyPrice(reference, buyFactor(), sellFactor())
				: BotPolicy.buyPrice(reference, buyFactor());
	}

	private String pickOrderItem(List<String> orderable, long now) {
		List<String> hot = orderable.stream().filter(id -> market.isHotItem(id, now)).toList();
		return pickByDemand(hot.isEmpty() ? orderable : hot, now);
	}

	/** A random item, more likely the more players searched for it lately. */
	String pickByDemand(List<String> items, long now) {
		double total = 0;
		double[] weights = new double[items.size()];
		for (int i = 0; i < items.size(); i++) {
			weights[i] = market.demand().weight(items.get(i), now);
			total += weights[i];
		}
		double r = random.nextDouble() * total;
		for (int i = 0; i < items.size(); i++) {
			r -= weights[i];
			if (r < 0) {
				return items.get(i);
			}
		}
		return items.get(items.size() - 1);
	}

	private Optional<String> list(String itemId, long now) {
		return listLot(itemId, now).map(l -> "listed " + l.count() + " x " + itemId + " for " + MarketService.money(l.price()));
	}

	private Optional<Lot> listLot(String itemId, long now) {
		Optional<Item> item = MarketItems.byId(itemId);
		OptionalLong ref = market.reference(itemId);
		if (item.isEmpty() || ref.isEmpty()) {
			return Optional.empty();
		}
		int stack = new ItemStack(item.get()).getMaxStackSize();
		int stock = market.ledger().stockLeft(itemId, now, market.config().get(MarketSettings.BOT_DAILY_STOCK));
		int max = Math.min(stock, stack);
		if (max <= 0) {
			return Optional.empty();
		}
		// A quarter stack to a full stack, so the bot's lots look like a player's.
		int count = Math.min(max, Math.max(1, stack / 4) + random.nextInt(Math.max(1, stack - stack / 4 + 1)));
		long unit = BotPolicy.sellPrice(ref.getAsLong(), buyFactor(), sellFactor());
		long price;
		try {
			price = Math.multiplyExact(unit, (long) count);
		} catch (ArithmeticException e) {
			return Optional.empty();
		}
		return market.botList(item.get(), count, price);
	}

	private Optional<String> order(String itemId, long now) {
		Optional<Item> item = MarketItems.byId(itemId);
		OptionalLong ref = market.reference(itemId);
		if (item.isEmpty() || ref.isEmpty()) {
			return Optional.empty();
		}
		long unit = orderUnitPrice(itemId, ref.getAsLong(), now);
		int count = BotPolicy.quantity(random, unit, available(now), new ItemStack(item.get()).getMaxStackSize());
		if (count <= 0) {
			return Optional.empty();
		}
		boolean hot = market.isHotItem(itemId, now);
		return market.botOrder(item.get(), count, unit)
				.map(o -> "ordered " + o.amount() + " x " + itemId + " at " + MarketService.money(o.unitPrice()) + " each"
						+ (hot ? " [Hot Demand +15%]" : ""));
	}
}
