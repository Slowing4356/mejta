package com.mejta.mejtaqol.cosmetic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import com.mejta.mejtacore.api.storage.DataStore;
import com.mejta.mejtaqol.cosmetic.PlaytimeMilestones.Milestone;
import com.mejta.mejtaqol.cosmetic.PlaytimeMilestones.MilestoneState;
import com.mejta.mejtaqol.data.Prefs;

class PlaytimeMilestonesTest {
	@Test
	void defaultMilestonesCoverExpectedHoursAndCosmeticTags() {
		List<Milestone> defaults = PlaytimeMilestones.defaultMilestones();
		assertEquals(List.of("5h", "25h", "50h", "100h", "250h"),
				defaults.stream().map(Milestone::id).toList());
		assertEquals(List.of(5, 25, 50, 100, 250),
				defaults.stream().map(Milestone::hours).toList());
		for (Milestone m : defaults) {
			assertTrue(m.hasChatTag(), m.id());
			assertFalse(m.hasCommand(), m.id());
			assertEquals(m.hours() * PlaytimeMilestones.TICKS_PER_HOUR, m.requiredTicks());
		}
	}

	@Test
	void parsesSortsAndValidatesMilestonesJson() {
		JsonArray raw = JsonParser.parseString("""
				[
				  {"id": "100h", "hours": 100, "chat_tag": "&d[Dedicated]", "command": "crates give {player} mythic 1"},
				  {"id": "5h", "name": "Five Hours", "hours": 5, "chat_tag": "&7[Novice]"},
				  {"id": "5h", "hours": 10, "chat_tag": "&c[Dup]"},
				  {"id": "", "hours": 20},
				  {"id": "bad_hours", "hours": 0}
				]
				""").getAsJsonArray();
		List<Milestone> parsed = PlaytimeMilestones.parseMilestones(raw);
		assertEquals(2, parsed.size());
		assertEquals("5h", parsed.get(0).id());
		assertEquals("Five Hours", parsed.get(0).name());
		assertEquals("100h", parsed.get(1).id());
		assertEquals("crates give {player} mythic 1", parsed.get(1).command());

		// Missing or non-array falls back to defaults; explicit empty array stays empty
		assertEquals(5, PlaytimeMilestones.parseMilestones(null).size());
		assertEquals(5, PlaytimeMilestones.parseMilestones(new JsonObject()).size());
		assertTrue(PlaytimeMilestones.parseMilestones(new JsonArray()).isEmpty());
	}

	@Test
	void computesMilestoneStatesAndFormatsCommands() {
		Milestone m = new Milestone("25h", "25 Hours", 25, "&a[Traveler]", "/crates give {player} rare 1", "");
		long req = m.requiredTicks();
		assertEquals(MilestoneState.LOCKED, PlaytimeMilestones.stateOf(m, req - 1, false));
		assertEquals(MilestoneState.CLAIMABLE, PlaytimeMilestones.stateOf(m, req, false));
		assertEquals(MilestoneState.CLAIMED, PlaytimeMilestones.stateOf(m, req, true));
		assertEquals(MilestoneState.CLAIMED, PlaytimeMilestones.stateOf(m, 0L, true));

		assertEquals("crates give Steve rare 1", PlaytimeMilestones.formatCommand(m.command(), "Steve"));
		assertEquals("5h 30m", PlaytimeMilestones.formatPlaytime((5 * 60L + 30L) * 1200L));
	}

	@Test
	void prefsPersistsClaimedMilestonesAcrossReload() {
		Map<String, JsonObject> backing = new HashMap<>();
		DataStore store = new DataStore() {
			@Override
			public Optional<JsonObject> read(String key) {
				JsonObject o = backing.get(key);
				return o == null ? Optional.empty() : Optional.of(o.deepCopy());
			}

			@Override
			public void write(String key, JsonObject data) {
				backing.put(key, data.deepCopy());
			}

			@Override
			public CompletableFuture<Void> writeDurable(String key, JsonObject data) {
				write(key, data);
				return CompletableFuture.completedFuture(null);
			}

			@Override
			public void writeNow(String key, JsonObject data) {
				write(key, data);
			}

			@Override
			public void delete(String key) {
				backing.remove(key);
			}

			@Override
			public List<String> keys(String folder) {
				return List.copyOf(backing.keySet());
			}

			@Override
			public CompletableFuture<Void> flush() {
				return CompletableFuture.completedFuture(null);
			}
		};

		Prefs prefs = new Prefs(store);
		UUID id = UUID.randomUUID();
		assertTrue(prefs.claimedMilestones(id).isEmpty());
		assertTrue(prefs.addClaimedMilestone(id, "5h"));
		assertFalse(prefs.addClaimedMilestone(id, "5h"));
		assertTrue(prefs.addClaimedMilestone(id, "25h"));

		prefs.forget(id);
		assertTrue(prefs.hasClaimedMilestone(id, "5h"));
		assertTrue(prefs.hasClaimedMilestone(id, "25h"));
		assertEquals(Set.of("5h", "25h"), prefs.claimedMilestones(id));

		prefs.clearClaimedMilestones(id);
		prefs.forget(id);
		assertTrue(prefs.claimedMilestones(id).isEmpty());
	}
}
