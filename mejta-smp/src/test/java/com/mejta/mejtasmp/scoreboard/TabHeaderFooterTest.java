package com.mejta.mejtasmp.scoreboard;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import org.junit.jupiter.api.Test;

import net.minecraft.network.chat.Component;

import com.mejta.mejtacore.api.rank.Rank;
import com.mejta.mejtasmp.SmpSettings;

class TabHeaderFooterTest {
	@Test
	void formatsTpsFromAverageTickTimeNanos() {
		assertEquals("20.0", TabHeaderFooter.formatTps(0L));
		assertEquals("20.0", TabHeaderFooter.formatTps(-100L));
		assertEquals("20.0", TabHeaderFooter.formatTps(10_000_000L));
		assertEquals("20.0", TabHeaderFooter.formatTps(50_000_000L));
		assertEquals("16.0", TabHeaderFooter.formatTps(62_500_000L));
		assertEquals("10.0", TabHeaderFooter.formatTps(100_000_000L));
	}

	@Test
	void rendersDefaultHeaderAndFooterWithNewlinesAndPlaceholders() {
		Component header = TabHeaderFooter.render(
				SmpSettings.TAB_HEADER.defaultValue(),
				12, 100, "19.8", 42, "&#55FFFF[Plus]", "Steve");
		assertEquals("MEJTA SMP\nOnline: 12/100 | TPS: 19.8", header.getString());

		Component footer = TabHeaderFooter.render(
				SmpSettings.TAB_FOOTER.defaultValue(),
				12, 100, "19.8", 42, "&#55FFFF[Plus]", "Steve",
				TabHeaderFooter.selectTip(SmpSettings.TAB_FOOTER_TIPS.defaultValue(), 0));
		assertEquals("Ping: 42ms | Rank: [Plus]\n/quests \u2014 Daily & weekly rewards", footer.getString());
	}

	@Test
	void rendersPlayerPlaceholderAndGradientRank() {
		Rank nitro = new Rank("nitro", "Nitro", "<gradient:#FF73FA:#FFD700>[Nitro]</gradient>", "#FF73FA", 30, "plus", List.of());
		String rankStr = TabHeaderFooter.rankText(nitro);
		Component rendered = TabHeaderFooter.render("&7Hi &f{player} &8- {rank}", 1, 20, "20.0", 5, rankStr, "Alex");
		assertEquals("Hi Alex - [Nitro]", rendered.getString());
		assertTrue(rendered.toString().contains("color=#"), "gradient color should be parsed by TextFormatter");
	}

	@Test
	void rankTextFallsBackToColoredDisplayNameWhenPrefixBlank() {
		Rank free = new Rank("free", "Free", "", "#AAAAAA", 0, null, List.of());
		assertEquals("&#AAAAAAFree", TabHeaderFooter.rankText(free));
		assertEquals("Free", TabHeaderFooter.render("{rank}", 1, 10, "20.0", 0, TabHeaderFooter.rankText(free), "Alex").getString());

		Rank plain = new Rank("guest", "Guest", "", "", 0, null, List.of());
		assertEquals("Guest", TabHeaderFooter.rankText(plain));
		assertEquals("", TabHeaderFooter.rankText(null));
	}

	@Test
	void emptyOrNullTemplateReturnsEmptyComponent() {
		assertEquals("", TabHeaderFooter.render("", 1, 10, "20.0", 0, "Free", "Alex").getString());
		assertEquals("", TabHeaderFooter.render(null, 1, 10, "20.0", 0, "Free", "Alex").getString());
	}

	@Test
	void parsesAndCyclesTipsAcrossIntervals() {
		String raw = " Tip one | | Tip two |Tip three ";
		assertEquals(List.of("Tip one", "Tip two", "Tip three"), TabHeaderFooter.parseTips(raw));
		assertEquals("Tip one", TabHeaderFooter.selectTip(raw, 0));
		assertEquals("Tip two", TabHeaderFooter.selectTip(raw, 1));
		assertEquals("Tip three", TabHeaderFooter.selectTip(raw, 2));
		assertEquals("Tip one", TabHeaderFooter.selectTip(raw, 3));
		assertEquals("", TabHeaderFooter.selectTip("  |  ", 0));
		assertEquals("", TabHeaderFooter.selectTip(null, 0));

		assertEquals(0, TabHeaderFooter.tipIndexForTick(0, 15));
		assertEquals(0, TabHeaderFooter.tipIndexForTick(299, 15));
		assertEquals(1, TabHeaderFooter.tipIndexForTick(300, 15));
		assertEquals(2, TabHeaderFooter.tipIndexForTick(600, 15));

		Component header = TabHeaderFooter.render("Header &e{tip}", 1, 10, "20.0", 5, "Free", "Alex", "Tip two");
		assertEquals("Header Tip two", header.getString());
	}

	@Test
	void rendersBalancePlaceholderWithFallbackToZero() {
		Component withBalance = TabHeaderFooter.render(
				"&7Balance: &a{balance} &8| &e{tip}", 1, 10, "20.0", 5, "Free", "Alex", "Tip one", "$42.50");
		assertEquals("Balance: $42.50 | Tip one", withBalance.getString());

		Component emptyBalance = TabHeaderFooter.render("&7Balance: &a{balance}", 1, 10, "20.0", 5, "Free", "Alex", "", "");
		assertEquals("Balance: 0", emptyBalance.getString());

		Component nullBalance = TabHeaderFooter.render("&7Balance: &a{balance}", 1, 10, "20.0", 5, "Free", "Alex", "", null);
		assertEquals("Balance: 0", nullBalance.getString());

		Component omittedBalance = TabHeaderFooter.render("&7Balance: &a{balance}", 1, 10, "20.0", 5, "Free", "Alex");
		assertEquals("Balance: 0", omittedBalance.getString());
	}
}
