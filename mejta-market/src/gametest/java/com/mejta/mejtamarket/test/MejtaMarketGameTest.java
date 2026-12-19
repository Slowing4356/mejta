package com.mejta.mejtamarket.test;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.mojang.authlib.GameProfile;

import net.fabricmc.fabric.api.entity.FakePlayer;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.BlockState;

import com.mejta.mejtacore.api.MejtaCoreAPI;
import com.mejta.mejtacore.api.audit.AuditActor;
import com.mejta.mejtacore.api.rank.Rank;
import com.mejta.mejtacore.ranks.Ranks;
import com.mejta.mejtamarket.MarketService;
import com.mejta.mejtamarket.MarketSettings;
import com.mejta.mejtamarket.MejtaMarket;
import com.mejta.mejtamarket.bot.BotPolicy;
import com.mejta.mejtamarket.data.BuyOrder;
import com.mejta.mejtamarket.data.Lot;
import com.mejta.mejtamarket.menu.SignInput;
import com.mejta.mejtamarket.price.PriceBook;
import com.mejta.mejtamarket.util.MarketItems;

/**
 * Server game test: a headless server with MejtaCore, MejtaMarket and a test economy. Fake players list,
 * buy, place and fill buy orders; tests opt-in enforcement for bot buy & order delivery, markprice fairness,
 * and per-rank fee scaling. Fake players cannot be saved by the game, so the market uses a no-op save.
 */
public class MejtaMarketGameTest {
	private static final UUID SELLER = UUID.fromString("00000000-0000-4000-8000-00000000a001");
	private static final UUID BUYER = UUID.fromString("00000000-0000-4000-8000-00000000a002");

	@GameTest(maxTicks = 20)
	public void market(GameTestHelper helper) throws Exception {
		ServerLevel level = helper.getLevel();
		MarketService market = MejtaMarket.market();
		market.setSaver(p -> {
		});
		FakePlayer seller = FakePlayer.get(level, new GameProfile(SELLER, "market_seller"));
		FakePlayer buyer = FakePlayer.get(level, new GameProfile(BUYER, "market_buyer"));
		seller.getInventory().clearContent();
		buyer.getInventory().clearContent();
		// Clean up any leftover state from previous test runs so repeated runGameTest executions are idempotent.
		for (Lot l : List.copyOf(market.store().listedBy(SELLER))) {
			market.cancel(seller, l.id(), false);
		}
		for (Lot l : List.copyOf(market.store().listedBy(PriceBook.BOT))) {
			market.botWithdraw(l);
		}
		for (BuyOrder o : List.copyOf(market.store().ordersOf(BUYER))) {
			market.cancelOrder(buyer, o.id(), false);
		}
		for (BuyOrder o : List.copyOf(market.store().ordersOf(PriceBook.BOT))) {
			market.botCancelOrder(o, "Test reset");
		}
		seller.getInventory().clearContent();
		buyer.getInventory().clearContent();
		TestEconomy.BALANCES.put(SELLER, 0L);
		TestEconomy.BALANCES.put(BUYER, 100_000L);
		helper.assertTrue(market.closedReason().isEmpty(), Component.literal("market open with the test economy"));

		MinecraftServer server = level.getServer();
		helper.assertTrue(server.getCommands().getDispatcher().getRoot().getChild("ah").getChild("markprice") != null,
				Component.literal("/ah markprice is registered"));
		helper.assertTrue(server.getCommands().getDispatcher().getRoot().getChild("ah").getChild("marktprice") == null,
				Component.literal("/ah marktprice alias is removed"));
		helper.assertTrue(server.getCommands().getDispatcher().getRoot().getChild("ah").getChild("price") == null,
				Component.literal("/ah price alias is removed"));
		var sellerSource = seller.createCommandSourceStack()
				.withPermission(net.minecraft.server.permissions.PermissionSet.ALL_PERMISSIONS);
		helper.assertValueEqual(server.getCommands().getDispatcher().execute("ah markprice diamond_ore 64x", sellerSource), 1,
				Component.literal("/ah markprice item amount works"));
		helper.assertValueEqual(server.getCommands().getDispatcher().execute("ah markprice 64x diamond_ore", sellerSource), 1,
				Component.literal("/ah markprice amount item works"));
		helper.assertValueEqual(server.getCommands().getDispatcher().execute("ah markprice diamond_ore", sellerSource), 1,
				Component.literal("/ah markprice item defaults to a stack amount"));

		// Default opt-in is ON (v2.1.0+) and fees/bot defaults match v2.1.0
		helper.assertTrue(market.allowBotTrades(UUID.randomUUID()), Component.literal("new player opt-in defaults to true"));
		helper.assertTrue(!market.config().get(MarketSettings.BOT_LIST_ITEMS), Component.literal("bot.list_items_on_ah defaults to false"));
		helper.assertValueEqual(market.config().get(MarketSettings.BOT_MIN_ORDERS), 10, Component.literal("bot.min_orders defaults to 10"));
		helper.assertValueEqual(market.config().get(MarketSettings.BOT_MAX_ORDERS), 20, Component.literal("bot.max_orders defaults to 20"));
		helper.assertValueEqual(market.config().get(MarketSettings.LISTING_FEE), 0.5, Component.literal("fees.listing_percent defaults to 0.5"));
		helper.assertValueEqual(market.config().get(MarketSettings.SALES_TAX), 3.0, Component.literal("fees.sales_tax_percent defaults to 3.0"));

		// Listing: 10 of 16 diamonds, for 50.00. The listing fee (0.5 %) is paid by the seller.
		TestEconomy.BALANCES.put(SELLER, 25L);
		Inventory sInv = seller.getInventory();
		sInv.setItem(0, new ItemStack(Items.DIAMOND, 16));
		Optional<Lot> listed = market.list(seller, 5_000, 10);
		helper.assertTrue(listed.isPresent(), Component.literal("listed"));
		helper.assertValueEqual(sInv.getItem(0).getCount(), 6, Component.literal("10 diamonds left the inventory"));
		helper.assertValueEqual(listed.get().state(), Lot.State.LISTED, Component.literal("listing is on sale"));
		helper.assertValueEqual(TestEconomy.BALANCES.get(SELLER), 0L, Component.literal("listing fee 0.25 paid"));
		helper.assertTrue(market.store().raw().read("lots/" + listed.get().id()).isPresent(), Component.literal("listing on disk"));

		// Buying: the buyer pays 50.00, gets the diamonds; the seller gets 48.50 (3 % tax). A second buy finds nothing.
		helper.assertValueEqual(market.buy(buyer, listed.get().id()), MarketService.BuyResult.BOUGHT, Component.literal("bought"));
		helper.assertValueEqual(MarketItems.countPlain(buyer.getInventory(), "minecraft:diamond"), 10, Component.literal("buyer has 10 diamonds"));
		helper.assertValueEqual(TestEconomy.BALANCES.get(BUYER), 95_000L, Component.literal("buyer paid 50.00"));
		helper.assertValueEqual(TestEconomy.BALANCES.get(SELLER), 4_850L, Component.literal("seller got 48.50 after 3% tax"));
		helper.assertTrue(market.store().lot(listed.get().id()).isEmpty(), Component.literal("lot gone after collecting"));
		helper.assertValueEqual(market.buy(buyer, listed.get().id()), MarketService.BuyResult.GONE, Component.literal("cannot buy twice"));

		// A failed save puts the items back and lists nothing.
		market.setSaver(p -> {
			throw new IllegalStateException("test: save fails");
		});
		int before = market.store().listed().size();
		helper.assertTrue(market.list(seller, 1_000, 6).isEmpty(), Component.literal("listing refused when the save fails"));
		helper.assertValueEqual(sInv.getItem(0).getCount(), 6, Component.literal("items back after a failed save"));
		helper.assertValueEqual(market.store().listed().size(), before, Component.literal("nothing listed after a failed save"));
		market.setSaver(p -> {
		});

		// Buy order: 32 cobblestone at 1.00, filled by the seller from 40; the buyer collects them.
		Optional<BuyOrder> order = market.placeOrder(buyer, Items.COBBLESTONE, 32, 100);
		helper.assertTrue(order.isPresent(), Component.literal("order placed"));
		long afterOrder = TestEconomy.BALANCES.get(BUYER);
		helper.assertValueEqual(afterOrder, 95_000L - 3_200L - 16L, Component.literal("32.00 set aside plus 0.16 fee (0.5%)"));
		sInv.setItem(9, new ItemStack(Items.COBBLESTONE, 40));
		helper.assertValueEqual(market.fill(seller, order.get().id(), 64), MarketService.FillResult.FILLED, Component.literal("filled"));
		helper.assertValueEqual(MarketItems.countPlain(sInv, "minecraft:cobblestone"), 8, Component.literal("32 cobblestone left the filler"));
		helper.assertValueEqual(TestEconomy.BALANCES.get(SELLER), 4_850L + 3_104L, Component.literal("filler got 31.04 after 3% tax"));
		helper.assertTrue(market.store().order(order.get().id()).isEmpty(), Component.literal("filled order closed"));
		helper.assertValueEqual(market.collectAll(buyer), 32, Component.literal("buyer collected 32"));
		helper.assertValueEqual(MarketItems.countPlain(buyer.getInventory(), "minecraft:cobblestone"), 32, Component.literal("buyer has 32 cobblestone"));
		helper.assertValueEqual(TestEconomy.BALANCES.get(BUYER), afterOrder, Component.literal("nothing refunded from a filled order"));

		// Bot opt-in & fair markprice enforcement on botBuy (diamond markprice = 100.00 -> fair buy range [50.00, 75.00])
		Optional<Lot> fairLot = market.list(seller, 6_000, 1);
		helper.assertTrue(fairLot.isPresent(), Component.literal("fair diamond listed"));
		helper.assertTrue(market.setAllowBotTrades(SELLER, false), Component.literal("seller opted out of bot trades"));
		helper.assertTrue(!market.botBuy(fairLot.get()), Component.literal("bot refuses to buy listing when opted out"));
		helper.assertTrue(market.setAllowBotTrades(SELLER, true), Component.literal("seller opted back in to bot trades"));
		helper.assertTrue(market.allowBotTrades(SELLER), Component.literal("seller opt-in persisted"));

		// Too cheap (< 0.5x markprice) is refused even with opt-in
		Optional<Lot> underpricedLot = market.list(seller, 1_000, 1);
		helper.assertTrue(underpricedLot.isPresent(), Component.literal("underpriced diamond listed"));
		helper.assertTrue(!market.botBuy(underpricedLot.get()), Component.literal("bot refuses listing below 0.5x markprice"));

		// Fair-priced listing with opt-in succeeds
		long paidBefore = market.ledger().paidOut();
		long sellerBefore = TestEconomy.BALANCES.get(SELLER);
		helper.assertTrue(market.botBuy(fairLot.get()), Component.literal("bot bought opted-in fair diamond"));
		helper.assertValueEqual(market.ledger().paidOut() - paidBefore, 6_000L, Component.literal("bot paid 60.00 from its budget"));
		helper.assertValueEqual(TestEconomy.BALANCES.get(SELLER), sellerBefore + 5_820L, Component.literal("seller got 58.20 after 3% tax"));
		helper.assertTrue(market.store().lot(fairLot.get().id()).isEmpty(), Component.literal("bot's purchase destroyed"));

		// Bot opt-in & fair markprice enforcement on botFill (diamond markprice = 100.00 -> fair order range [115.00, 300.00])
		Optional<BuyOrder> fairOrder = market.placeOrder(buyer, Items.DIAMOND, 1, 12_000);
		helper.assertTrue(fairOrder.isPresent(), Component.literal("fair buy order placed"));
		helper.assertTrue(market.setAllowBotTrades(BUYER, false), Component.literal("buyer opted out of bot delivery"));
		helper.assertTrue(!market.botFill(fairOrder.get(), 1), Component.literal("bot refuses to deliver into order when opted out"));
		helper.assertTrue(market.setAllowBotTrades(BUYER, true), Component.literal("buyer opted back in to bot delivery"));
		Optional<BuyOrder> cheapOrder = market.placeOrder(buyer, Items.DIAMOND, 1, 8_000);
		helper.assertTrue(cheapOrder.isPresent(), Component.literal("under-sellPrice buy order placed"));
		helper.assertTrue(!market.botFill(cheapOrder.get(), 1), Component.literal("bot refuses order below sellPrice"));
		Optional<BuyOrder> overpricedOrder = market.placeOrder(buyer, Items.DIAMOND, 1, 35_000);
		helper.assertTrue(overpricedOrder.isPresent(), Component.literal("over-band buy order placed"));
		helper.assertTrue(!market.botFill(overpricedOrder.get(), 1), Component.literal("bot refuses order above band x markprice"));

		helper.assertTrue(market.botFill(fairOrder.get(), 1), Component.literal("bot delivered into opted-in fair order"));
		helper.assertValueEqual(market.collectAll(buyer), 1, Component.literal("buyer collected bot-delivered diamond"));
		helper.assertValueEqual(MarketItems.countPlain(buyer.getInventory(), "minecraft:diamond"), 11, Component.literal("buyer now has 11 diamonds"));

		// Instant order-match liquidity hint when listing within >= 90% of an open buy order
		Optional<BuyOrder> emeraldOrder = market.placeOrder(buyer, Items.EMERALD, 4, 4_000);
		helper.assertTrue(emeraldOrder.isPresent(), Component.literal("emerald buy order placed"));
		int heldSlot = seller.getInventory().getSelectedSlot();
		ItemStack savedHeld = sInv.getItem(heldSlot).copy();
		sInv.setItem(heldSlot, new ItemStack(Items.EMERALD, 2));
		Optional<Lot> hintLot = market.list(seller, 4_200, 1);
		helper.assertTrue(hintLot.isPresent(), Component.literal("listed emerald near buy order"));
		helper.assertValueEqual(market.matchingOrderHint(hintLot.get()).map(BuyOrder::id).orElse(""), emeraldOrder.get().id(),
				Component.literal("order-match hint finds matching buy order >= 90%"));
		Optional<Lot> noHintLot = market.list(seller, 10_000, 1);
		helper.assertTrue(noHintLot.isPresent(), Component.literal("listed overpriced emerald"));
		helper.assertTrue(market.matchingOrderHint(noHintLot.get()).isEmpty(),
				Component.literal("no order-match hint when order pays < 90%"));
		market.cancel(seller, hintLot.get().id(), false);
		market.cancel(seller, noHintLot.get().id(), false);
		market.cancelOrder(buyer, emeraldOrder.get().id(), false);
		sInv.clearContent();
		sInv.setItem(heldSlot, savedHeld);

		// Per-rank lower auction fees: configure a rank with 1% sales tax & 0% listing fee
		Ranks.get().loadRanks(List.of(
				new Rank("free", "Free", "", "#AAAAAA", 0, null, List.of("mejtamarket.listings.max.10")),
				new Rank("vip", "VIP", "", "#55FF55", 10, "free", List.of("mejtamarket.fees.sales_tax.1.0", "mejtamarket.fees.listing.0.0"))), "free");
		helper.assertTrue(MejtaCoreAPI.ranks().setRank(level.getServer(), AuditActor.system("test"), SELLER, "market_seller", "vip", "test"),
				Component.literal("assigned vip rank"));
		helper.assertValueEqual(market.listingFeePercent(SELLER), 0.0, Component.literal("vip listing fee is 0%"));
		helper.assertValueEqual(market.salesTaxPercent(SELLER), 1.0, Component.literal("vip sales tax is 1%"));
		long vipSellerBefore = TestEconomy.BALANCES.get(SELLER);
		Optional<Lot> vipLot = market.list(seller, 1_000, 1);
		helper.assertTrue(vipLot.isPresent(), Component.literal("vip listed with 0% fee"));
		helper.assertValueEqual(TestEconomy.BALANCES.get(SELLER), vipSellerBefore, Component.literal("no listing fee charged"));
		helper.assertValueEqual(market.buy(buyer, vipLot.get().id()), MarketService.BuyResult.BOUGHT, Component.literal("vip lot bought"));
		helper.assertValueEqual(TestEconomy.BALANCES.get(SELLER), vipSellerBefore + 990L, Component.literal("vip seller got 9.90 after 1% tax"));

		// A search tracks Demand without listing items onto /ah when bot.list_items_on_ah is false
		Optional<String> coming = MejtaMarket.bot().searched(buyer, "oak log");
		helper.assertTrue(coming.isEmpty(), Component.literal("bot does not list searched oak logs on /ah by default"));
		helper.assertTrue(market.demand().of("minecraft:oak_log", System.currentTimeMillis()) > 0.9, Component.literal("search counted as demand"));

		// Bot keeps 10-20 order board stocked with Hot Demand (+15%) and zero /ah listings by default
		for (int i = 0; i < 12; i++) {
			MejtaMarket.bot().tickOrderBoard(level.getServer());
		}
		List<BuyOrder> botOrders = market.store().ordersOf(PriceBook.BOT);
		helper.assertTrue(botOrders.size() >= 10 && botOrders.size() <= 20,
				Component.literal("bot maintains 10-20 active buy orders, got " + botOrders.size()));
		helper.assertTrue(market.store().listedBy(PriceBook.BOT).isEmpty(),
				Component.literal("no bot listings on /ah by default"));
		long now = System.currentTimeMillis();
		long hotCount = botOrders.stream().filter(o -> market.isHotOrder(o, now)).count();
		helper.assertTrue(hotCount >= 1, Component.literal("hot demand bot buy orders present on /orders"));
		for (int i = 0; i < 5; i++) {
			MejtaMarket.bot().act();
		}
		helper.assertTrue(market.store().listedBy(PriceBook.BOT).isEmpty(),
				Component.literal("bot.act() never puts listings on /ah by default"));

		// Stale (>12h) bot order rotation when at bot.max_orders (20)
		long staleCreated = now - 13 * 3_600_000L;
		BuyOrder staleOrder = BuyOrder.open("stal0001", PriceBook.BOT, market.botName(), "minecraft:dirt", "Dirt", "BLOCKS",
				16, 18, staleCreated, staleCreated + 48 * 3_600_000L);
		try {
			market.store().saveNow(staleOrder);
		} catch (Exception e) {
			throw new RuntimeException(e);
		}
		for (String id : market.priceList().items()) {
			if (market.store().ordersOf(PriceBook.BOT).size() >= 20) {
				break;
			}
			if (market.store().ordersOf(PriceBook.BOT).stream().noneMatch(o -> o.itemId().equals(id))) {
				MarketItems.byId(id).ifPresent(item -> market.reference(id)
						.ifPresent(r -> market.botOrder(item, 4, BotPolicy.buyPrice(r, 0.75))));
			}
		}
		helper.assertValueEqual(market.store().ordersOf(PriceBook.BOT).size(), 20, Component.literal("at max_orders (20)"));
		MejtaMarket.bot().tickOrderBoard(level.getServer());
		helper.assertTrue(market.store().order("stal0001").isEmpty(), Component.literal("stale >12h bot order rotated out at max_orders"));

		// Every registered item has a base markprice, including items outside the bot's price list.
		int checked = 0;
		for (var key : BuiltInRegistries.ITEM.keySet()) {
			String id = key.toString();
			if (id.equals("minecraft:air")) {
				continue;
			}
			helper.assertTrue(market.basePrice(id).isPresent(), Component.literal("base markprice for " + id));
			checked++;
		}
		helper.assertTrue(checked > 1000, Component.literal("checked " + checked + " registered items"));
		helper.assertTrue(!market.priceList().contains("minecraft:diamond_ore"), Component.literal("diamond_ore uses the heuristic"));
		helper.assertTrue(market.reference("minecraft:diamond_ore").isPresent(), Component.literal("diamond_ore has a markprice"));

		// Sign input: the typed first line comes back once, trimmed; the world is left alone.
		String[] typed = {null};
		BlockPos signPos = SignInput.open(buyer, List.of("a", "b", "c"), t -> typed[0] = t);
		BlockState blockBefore = level.getBlockState(signPos);
		helper.assertTrue(SignInput.capture(buyer, signPos, new String[] {"  diamond ", "", "", ""}), Component.literal("sign answer caught"));
		helper.assertTrue(!SignInput.capture(buyer, signPos, new String[] {"again", "", "", ""}), Component.literal("sign answer caught once"));
		helper.succeedWhen(() -> {
			helper.assertValueEqual(typed[0], "diamond", Component.literal("typed text handed back"));
			helper.assertValueEqual(level.getBlockState(signPos), blockBefore, Component.literal("real block unchanged"));
		});
	}
}
