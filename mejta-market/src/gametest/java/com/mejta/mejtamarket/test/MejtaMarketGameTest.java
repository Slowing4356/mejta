package com.mejta.mejtamarket.test;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.mojang.authlib.GameProfile;

import net.fabricmc.fabric.api.entity.FakePlayer;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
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
import com.mejta.mejtamarket.MejtaMarket;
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
	public void market(GameTestHelper helper) {
		ServerLevel level = helper.getLevel();
		MarketService market = MejtaMarket.market();
		market.setSaver(p -> {
		});
		FakePlayer seller = FakePlayer.get(level, new GameProfile(SELLER, "market_seller"));
		FakePlayer buyer = FakePlayer.get(level, new GameProfile(BUYER, "market_buyer"));
		seller.getInventory().clearContent();
		buyer.getInventory().clearContent();
		TestEconomy.BALANCES.put(SELLER, 0L);
		TestEconomy.BALANCES.put(BUYER, 100_000L);
		helper.assertTrue(market.closedReason().isEmpty(), Component.literal("market open with the test economy"));

		// Default opt-in is OFF
		helper.assertTrue(!market.allowBotTrades(SELLER), Component.literal("seller opt-in defaults to false"));
		helper.assertTrue(!market.allowBotTrades(BUYER), Component.literal("buyer opt-in defaults to false"));

		// Listing: 10 of 16 diamonds, for 50.00. The listing fee (1 %) is paid by the seller.
		TestEconomy.BALANCES.put(SELLER, 50L);
		Inventory sInv = seller.getInventory();
		sInv.setItem(0, new ItemStack(Items.DIAMOND, 16));
		Optional<Lot> listed = market.list(seller, 5_000, 10);
		helper.assertTrue(listed.isPresent(), Component.literal("listed"));
		helper.assertValueEqual(sInv.getItem(0).getCount(), 6, Component.literal("10 diamonds left the inventory"));
		helper.assertValueEqual(listed.get().state(), Lot.State.LISTED, Component.literal("listing is on sale"));
		helper.assertValueEqual(TestEconomy.BALANCES.get(SELLER), 0L, Component.literal("listing fee 0.50 paid"));
		helper.assertTrue(market.store().raw().read("lots/" + listed.get().id()).isPresent(), Component.literal("listing on disk"));

		// Buying: the buyer pays 50.00, gets the diamonds; the seller gets 47.50 (5 % tax). A second buy finds nothing.
		helper.assertValueEqual(market.buy(buyer, listed.get().id()), MarketService.BuyResult.BOUGHT, Component.literal("bought"));
		helper.assertValueEqual(MarketItems.countPlain(buyer.getInventory(), "minecraft:diamond"), 10, Component.literal("buyer has 10 diamonds"));
		helper.assertValueEqual(TestEconomy.BALANCES.get(BUYER), 95_000L, Component.literal("buyer paid 50.00"));
		helper.assertValueEqual(TestEconomy.BALANCES.get(SELLER), 4_750L, Component.literal("seller got 47.50 after tax"));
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
		helper.assertValueEqual(afterOrder, 95_000L - 3_200L - 32L, Component.literal("32.00 set aside plus 0.32 fee"));
		sInv.setItem(9, new ItemStack(Items.COBBLESTONE, 40));
		helper.assertValueEqual(market.fill(seller, order.get().id(), 64), MarketService.FillResult.FILLED, Component.literal("filled"));
		helper.assertValueEqual(MarketItems.countPlain(sInv, "minecraft:cobblestone"), 8, Component.literal("32 cobblestone left the filler"));
		helper.assertValueEqual(TestEconomy.BALANCES.get(SELLER), 4_750L + 3_040L, Component.literal("filler got 30.40 after tax"));
		helper.assertTrue(market.store().order(order.get().id()).isEmpty(), Component.literal("filled order closed"));
		helper.assertValueEqual(market.collectAll(buyer), 32, Component.literal("buyer collected 32"));
		helper.assertValueEqual(MarketItems.countPlain(buyer.getInventory(), "minecraft:cobblestone"), 32, Component.literal("buyer has 32 cobblestone"));
		helper.assertValueEqual(TestEconomy.BALANCES.get(BUYER), afterOrder, Component.literal("nothing refunded from a filled order"));

		// Bot opt-in & fair markprice enforcement on botBuy (diamond markprice = 100.00 -> fair buy range [50.00, 75.00])
		Optional<Lot> fairLot = market.list(seller, 6_000, 1);
		helper.assertTrue(fairLot.isPresent(), Component.literal("fair diamond listed"));
		helper.assertTrue(!market.botBuy(fairLot.get()), Component.literal("bot refuses to buy listing without opt-in"));
		helper.assertTrue(market.setAllowBotTrades(SELLER, true), Component.literal("seller opted in to bot trades"));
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
		helper.assertValueEqual(TestEconomy.BALANCES.get(SELLER), sellerBefore + 5_700L, Component.literal("seller got 57.00 after 5% tax"));
		helper.assertTrue(market.store().lot(fairLot.get().id()).isEmpty(), Component.literal("bot's purchase destroyed"));

		// Bot opt-in & fair markprice enforcement on botFill (diamond markprice = 100.00 -> fair order range [115.00, 200.00])
		Optional<BuyOrder> fairOrder = market.placeOrder(buyer, Items.DIAMOND, 1, 12_000);
		helper.assertTrue(fairOrder.isPresent(), Component.literal("fair buy order placed"));
		helper.assertTrue(!market.botFill(fairOrder.get(), 1), Component.literal("bot refuses to deliver into order without opt-in"));
		helper.assertTrue(market.setAllowBotTrades(BUYER, true), Component.literal("buyer opted in to bot delivery"));
		Optional<BuyOrder> cheapOrder = market.placeOrder(buyer, Items.DIAMOND, 1, 8_000);
		helper.assertTrue(cheapOrder.isPresent(), Component.literal("under-sellPrice buy order placed"));
		helper.assertTrue(!market.botFill(cheapOrder.get(), 1), Component.literal("bot refuses order below sellPrice"));
		Optional<BuyOrder> overpricedOrder = market.placeOrder(buyer, Items.DIAMOND, 1, 25_000);
		helper.assertTrue(overpricedOrder.isPresent(), Component.literal("over-band buy order placed"));
		helper.assertTrue(!market.botFill(overpricedOrder.get(), 1), Component.literal("bot refuses order above band x markprice"));

		helper.assertTrue(market.botFill(fairOrder.get(), 1), Component.literal("bot delivered into opted-in fair order"));
		helper.assertValueEqual(market.collectAll(buyer), 1, Component.literal("buyer collected bot-delivered diamond"));
		helper.assertValueEqual(MarketItems.countPlain(buyer.getInventory(), "minecraft:diamond"), 11, Component.literal("buyer now has 11 diamonds"));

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

		// Bot keeps listings stocked at markprice sellPrice (botList)
		Optional<Lot> botStock = market.botList(Items.IRON_INGOT, 4, 1_200 * 4L);
		helper.assertTrue(botStock.isPresent(), Component.literal("bot listed iron ingots"));
		helper.assertValueEqual(botStock.get().seller(), PriceBook.BOT, Component.literal("bot lot owned by MarketBot"));

		// A search for a price-list item nobody sells counts as interest, and the bot plans to bring some.
		Optional<String> coming = MejtaMarket.bot().searched(buyer, "oak log");
		helper.assertValueEqual(coming.orElse("none"), "minecraft:oak_log", Component.literal("bot plans to list searched oak logs"));
		helper.assertTrue(market.demand().of("minecraft:oak_log", System.currentTimeMillis()) > 0.9, Component.literal("search counted as demand"));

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
