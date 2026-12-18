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
				12, 100, "19.8", 42, "&#55FFFF[Plus]", "Steve");
		assertEquals("Ping: 42ms | Rank: [Plus]", footer.getString());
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
}
