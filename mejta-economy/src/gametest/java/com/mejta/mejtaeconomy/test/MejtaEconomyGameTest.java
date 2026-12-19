package com.mejta.mejtaeconomy.test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.mojang.authlib.GameProfile;

import net.fabricmc.fabric.api.entity.FakePlayer;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import com.mejta.mejtacore.api.MejtaCoreAPI;
import com.mejta.mejtacore.api.economy.EconomyResult;
import com.mejta.mejtacore.api.economy.EconomyService;
import com.mejta.mejtaeconomy.MejtaEconomy;
import com.mejta.mejtaeconomy.SocialService;

/**
 * Server game test: on a headless server with MejtaCore and MejtaEconomy, money moves through MejtaCore's
 * economy API as other addons use it, the listeners see it and the commands exist.
 */
public class MejtaEconomyGameTest {
	private static final UUID A = UUID.fromString("00000000-0000-4000-8000-0000000ec0a1");
	private static final UUID B = UUID.fromString("00000000-0000-4000-8000-0000000ec0a2");

	@GameTest(maxTicks = 20)
	public void economy(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		EconomyService eco = MejtaCoreAPI.economy();
		helper.assertTrue(eco.isAvailable(), Component.literal("economy available"));
		helper.assertValueEqual(eco.providerId(), Optional.of(MejtaEconomy.ID), Component.literal("provider"));
		for (String name : List.of("balance", "bal", "pay", "baltop", "eco")) {
			helper.assertTrue(server.getCommands().getDispatcher().getRoot().getChild(name) != null, Component.literal("/" + name + " is registered"));
		}
		helper.assertTrue(server.getCommands().getDispatcher().getRoot().getChild("eco").getChild("menu") != null, Component.literal("/eco menu is registered"));

		List<String> changes = new ArrayList<>();
		eco.addListener((player, oldBalance, newBalance, source, reason) -> changes.add(player + ":" + oldBalance + ">" + newBalance));

		helper.assertTrue(eco.ensureAccount(A, Optional.of("eco_a")), Component.literal("account A"));
		long startA = eco.balance(A);
		helper.assertValueEqual(eco.parse("12.5").orElse(-1), 1250L, Component.literal("parse"));
		helper.assertValueEqual(eco.format(1250), "$12.50", Component.literal("format"));

		// Offline deposit creates B's account.
		helper.assertTrue(eco.deposit(B, 1000, "test", "offline sale").success(), Component.literal("deposit to offline B"));
		helper.assertTrue(eco.hasAccount(B), Component.literal("B has an account"));
		helper.assertValueEqual(eco.withdraw(A, startA + 1, "test", "too much").status(), EconomyResult.Status.INSUFFICIENT_FUNDS,
				Component.literal("no overdraft"));

		long before = eco.balance(A) + eco.balance(B);
		EconomyResult paid = eco.transfer(B, A, 400, "test", "purchase");
		helper.assertTrue(paid.success(), Component.literal("transfer"));
		helper.assertValueEqual(eco.balance(A) + eco.balance(B), before, Component.literal("transfer keeps the total"));
		helper.assertValueEqual(eco.transfer(B, A, 100_000, "test", "too much").status(), EconomyResult.Status.INSUFFICIENT_FUNDS,
				Component.literal("transfer refused"));
		helper.assertValueEqual(eco.balance(A) + eco.balance(B), before, Component.literal("refused transfer changes nothing"));
		helper.assertTrue(eco.top(100).stream().anyMatch(e -> e.player().equals(B)), Component.literal("B in top"));
		helper.assertValueEqual(changes.size(), 3, Component.literal("listener saw deposit and both sides of the transfer: " + changes));

		// Clean up so a rerun starts the same way.
		eco.withdraw(A, eco.balance(A) - startA, "test", "cleanup");
		eco.withdraw(B, eco.balance(B), "test", "cleanup");
		helper.succeed();
	}

	@GameTest(maxTicks = 20)
	public void tradeAndSocial(GameTestHelper helper) {
		MinecraftServer server = helper.getLevel().getServer();
		for (String name : List.of("trade", "mail", "ignore")) {
			helper.assertTrue(server.getCommands().getDispatcher().getRoot().getChild(name) != null,
					Component.literal("/" + name + " is registered"));
		}
		SocialService social = MejtaEconomy.social();
		social.setPlayerSaver(p -> true);
		UUID aId = UUID.fromString("00000000-0000-4000-8000-0000000ec0b1");
		UUID bId = UUID.fromString("00000000-0000-4000-8000-0000000ec0b2");
		FakePlayer a = FakePlayer.get(helper.getLevel(), new GameProfile(aId, "trade_a"));
		FakePlayer b = FakePlayer.get(helper.getLevel(), new GameProfile(bId, "trade_b"));
		social.trackPlayerForTests(a);
		social.trackPlayerForTests(b);
		a.getInventory().clearContent();
		b.getInventory().clearContent();
		a.getInventory().setItem(0, new ItemStack(Items.DIAMOND, 5));
		b.getInventory().setItem(0, new ItemStack(Items.EMERALD, 3));

		helper.assertTrue(social.requestTrade(a, b).isEmpty(), Component.literal("request sent"));
		helper.assertTrue(social.acceptTrade(b, a).isEmpty(), Component.literal("request accepted"));
		helper.assertTrue(social.addOffer(a, 0).isEmpty(), Component.literal("A offers diamonds"));
		helper.assertTrue(social.addOffer(b, 0).isEmpty(), Component.literal("B offers emeralds"));
		helper.assertTrue(social.confirmTrade(a).isEmpty(), Component.literal("A confirms"));
		helper.assertTrue(social.sessionOf(a.getUUID()).isPresent(), Component.literal("trade still waiting for B"));
		helper.assertTrue(social.confirmTrade(b).isEmpty(), Component.literal("B confirms; swap completes"));
		helper.assertTrue(social.sessionOf(a.getUUID()).isEmpty(), Component.literal("trade closed"));
		helper.assertValueEqual(count(a, Items.DIAMOND), 0, Component.literal("A gave diamonds"));
		helper.assertValueEqual(count(a, Items.EMERALD), 3, Component.literal("A got emeralds"));
		helper.assertValueEqual(count(b, Items.DIAMOND), 5, Component.literal("B got diamonds"));
		helper.assertValueEqual(count(b, Items.EMERALD), 0, Component.literal("B gave emeralds"));

		// A missing offered item aborts the swap without moving anything.
		a.getInventory().setItem(0, new ItemStack(Items.IRON_INGOT, 2));
		b.getInventory().setItem(0, ItemStack.EMPTY);
		helper.assertTrue(social.requestTrade(a, b).isEmpty(), Component.literal("second request"));
		helper.assertTrue(social.acceptTrade(b, a).isEmpty(), Component.literal("second accepted"));
		helper.assertTrue(social.addOffer(a, 0).isEmpty(), Component.literal("A offers iron"));
		a.getInventory().clearContent();
		b.getInventory().setItem(0, new ItemStack(Items.GOLD_INGOT, 1));
		helper.assertTrue(social.addOffer(b, 0).isEmpty(), Component.literal("B offers gold"));
		helper.assertTrue(social.confirmTrade(a).isEmpty(), Component.literal("A confirms second"));
		helper.assertTrue(social.confirmTrade(b).isPresent(), Component.literal("missing iron cancels swap"));
		helper.assertValueEqual(count(b, Items.GOLD_INGOT), 1, Component.literal("B kept gold after failed swap"));
		helper.assertValueEqual(count(a, Items.IRON_INGOT), 0, Component.literal("A did not receive gold"));
		social.cancelTrade(a, "test cleanup");
		social.setPlayerSaver(null);
		helper.succeed();
	}

	private static int count(FakePlayer player, net.minecraft.world.item.Item item) {
		int n = 0;
		for (int i = 0; i < SocialService.MAIN_SLOTS; i++) {
			ItemStack s = player.getInventory().getItem(i);
			if (s.is(item)) {
				n += s.getCount();
			}
		}
		return n;
	}
}
