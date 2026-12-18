package com.mejta.mejtasmp.scoreboard;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;

import org.junit.jupiter.api.Test;

import net.minecraft.world.scores.criteria.ObjectiveCriteria;

import com.mejta.mejtasmp.SmpSettings;
import com.mejta.mejtasmp.SmpSettings.TabScore;

class TabListTest {
	@Test
	void tabScoreIncludesPingAndUsesDummyCriteriaWithMsTitle() {
		assertTrue(Arrays.asList(TabScore.values()).contains(TabScore.PING));
		assertTrue(SmpSettings.TAB_SCORE.isValid(TabScore.PING));
		assertEquals("ms", TabList.titleFor(TabScore.PING));
		assertEquals(ObjectiveCriteria.DUMMY, TabList.criteriaFor(TabScore.PING));
	}

	@Test
	void titlesAndCriteriaMatchAllModes() {
		assertEquals("Kills", TabList.titleFor(TabScore.KILLS));
		assertEquals("Deaths", TabList.titleFor(TabScore.DEATHS));
		assertEquals("Health", TabList.titleFor(TabScore.HEALTH));
		assertEquals(ObjectiveCriteria.HEALTH, TabList.criteriaFor(TabScore.HEALTH));
		assertEquals(ObjectiveCriteria.DUMMY, TabList.criteriaFor(TabScore.KILLS));
		assertEquals(ObjectiveCriteria.DUMMY, TabList.criteriaFor(TabScore.DEATHS));
	}
}
