package com.mejta.mejtadiscord;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import com.mejta.mejtacore.api.notify.Notification;
import com.mejta.mejtacore.api.notify.Severity;
import com.mejta.mejtacore.api.storage.DataStore;
import com.mejta.mejtadiscord.alerts.GrimAcBridge;
import com.mejta.mejtadiscord.sync.RoleSyncService;
import com.mejta.mejtadiscord.text.Embeds;
import com.mejta.mejtadiscord.text.Routing;

class DiscordV22FeaturesTest {

	private static final class RecordingDataStore implements DataStore {
		final Map<String, JsonObject> docs = new ConcurrentHashMap<>();
		final AtomicInteger writeNowCalls = new AtomicInteger();

		@Override
		public Optional<JsonObject> read(String key) {
			JsonObject v = docs.get(key);
			return v == null ? Optional.empty() : Optional.of(v.deepCopy());
		}

		@Override
		public void write(String key, JsonObject value) {
			docs.put(key, value.deepCopy());
		}

		@Override
		public CompletableFuture<Void> writeDurable(String key, JsonObject value) {
			write(key, value);
			return CompletableFuture.completedFuture(null);
		}

		@Override
		public void writeNow(String key, JsonObject value) throws IOException {
			writeNowCalls.incrementAndGet();
			write(key, value);
		}

		@Override
		public void delete(String key) {
			docs.remove(key);
		}

		@Override
		public List<String> keys(String folder) {
			String prefix = folder == null || folder.isEmpty() ? "" : folder + "/";
			return docs.keySet().stream().filter(k -> k.startsWith(prefix)).sorted().toList();
		}

		@Override
		public CompletableFuture<Void> flush() {
			return CompletableFuture.completedFuture(null);
		}
	}

	private record SentMessage(String webhook, JsonObject payload, boolean important) {
		JsonObject firstEmbed() {
			return payload.getAsJsonArray("embeds").get(0).getAsJsonObject();
		}
	}

	@Test
	void defaultNotifyRoutingAndLifecycleSettingsAreValid() {
		String defaultRouting = DiscordSettings.NOTIFY_ROUTING.defaultValue();
		assertTrue(DiscordSettings.isValidRouting(defaultRouting), defaultRouting);
		Routing routing = Routing.parse(defaultRouting);
		assertTrue(routing.problems().isEmpty());
		assertEquals(Optional.of("alerts"), routing.route("mejtaac.alert"));
		assertEquals(Optional.of("alerts"), routing.route("mejtaperf.mspt"));
		assertEquals(Optional.of("chat"), routing.route("mejtacrates.win"));
		assertEquals(Optional.of("chat"), routing.route("mejtaquests.community"));
		assertEquals(Optional.of("chat"), routing.route("mejtasmp.restart"));
		assertTrue(routing.route("mejtautils.freeze").isEmpty());

		assertTrue(DiscordSettings.LIFECYCLE_ENABLED.defaultValue());
		assertEquals("chat", DiscordSettings.LIFECYCLE_WEBHOOK.defaultValue());
		assertTrue(DiscordSettings.LIFECYCLE_CRASH_DETECTION.defaultValue());
		assertTrue(DiscordSettings.EVENTS_CRATE_WINS.defaultValue());
		assertTrue(DiscordSettings.EVENTS_COMMUNITY_QUESTS.defaultValue());
		assertTrue(DiscordSettings.isValidWebhookTarget("chat"));
		assertFalse(DiscordSettings.isValidWebhookTarget("unknown"));
	}

	@Test
	void uptimeFormattingCoversSecondsMinutesHoursAndDays() {
		assertEquals("0s", LifecycleBridge.formatUptime(-100L));
		assertEquals("0s", LifecycleBridge.formatUptime(0L));
		assertEquals("45s", LifecycleBridge.formatUptime(45_000L));
		assertEquals("5m", LifecycleBridge.formatUptime(5L * 60_000L));
		assertEquals("5m 12s", LifecycleBridge.formatUptime((5L * 60L + 12L) * 1000L));
		assertEquals("2h 14m", LifecycleBridge.formatUptime((2L * 3600L + 14L * 60L) * 1000L));
		assertEquals("2h 14m", LifecycleBridge.formatUptime((2L * 3600L + 14L * 60L + 35L) * 1000L));
		assertEquals("1d 2h 5m", LifecycleBridge.formatUptime((26L * 3600L + 5L * 60L) * 1000L));
	}

	@Test
	void lifecycleEmitsOnlineOfflineAndCrashRecoveryInOrder() {
		RecordingDataStore store = new RecordingDataStore();
		List<SentMessage> sent = new ArrayList<>();
		AtomicLong now = new AtomicLong(1_700_000_000_000L);
		LifecycleBridge.Config[] cfgHolder = {
				new LifecycleBridge.Config(true, "chat", true, "Mejta", "")
		};

		LifecycleBridge lifecycle = new LifecycleBridge(store, () -> cfgHolder[0], (w, p, imp) -> {
			sent.add(new SentMessage(w, p, imp));
			return true;
		}, now::get, LoggerFactory.getLogger("LifecycleTest"));

		// 1. Clean first boot: Server Online green embed, no crash embed.
		lifecycle.onStarted("26.1.2", 0);
		assertEquals(1, sent.size());
		assertEquals("chat", sent.get(0).webhook());
		assertTrue(sent.get(0).important());
		JsonObject online = sent.get(0).firstEmbed();
		assertEquals(0x57F287, online.get("color").getAsInt());
		assertEquals("Server Online", online.get("title").getAsString());
		assertTrue(hasField(online, "Minecraft", "26.1.2"));
		assertTrue(hasField(online, "Status", "Ready"));

		LifecycleBridge.State runningState = store.read(LifecycleBridge.STATE_KEY)
				.flatMap(LifecycleBridge.State::fromJson).orElseThrow();
		assertTrue(runningState.running());
		assertEquals(now.get(), runningState.startedAtMillis());

		// Update player count during session.
		lifecycle.updatePlayerCount(12);
		assertEquals(12, store.read(LifecycleBridge.STATE_KEY)
				.flatMap(LifecycleBridge.State::fromJson).orElseThrow().lastPlayerCount());

		// 2. Graceful stop after 2h 14m: synchronous writeNow(running=false) + orange Offline embed.
		sent.clear();
		int writesBeforeStop = store.writeNowCalls.get();
		now.addAndGet((2L * 3600L + 14L * 60L) * 1000L);
		lifecycle.onStopping(12);

		assertEquals(writesBeforeStop + 1, store.writeNowCalls.get(), "writeNow must run synchronously on stop");
		LifecycleBridge.State stoppedState = store.read(LifecycleBridge.STATE_KEY)
				.flatMap(LifecycleBridge.State::fromJson).orElseThrow();
		assertFalse(stoppedState.running());
		assertEquals(12, stoppedState.lastPlayerCount());

		assertEquals(1, sent.size());
		JsonObject offline = sent.get(0).firstEmbed();
		assertEquals(0xFEE75C, offline.get("color").getAsInt());
		assertEquals("Server Offline / Restarting", offline.get("title").getAsString());
		assertTrue(hasField(offline, "Uptime", "2h 14m"));
		assertTrue(hasField(offline, "Online Players", "12"));

		// 3. Next startup after clean stop: no crash embed.
		sent.clear();
		now.addAndGet(10_000L);
		lifecycle.onStarted("26.1.2", 0);
		assertEquals(1, sent.size());
		assertEquals("Server Online", sent.get(0).firstEmbed().get("title").getAsString());

		// 4. Simulate crash (running=true left in store with 7 players), then restart: Crash Recovery BEFORE Server Online.
		lifecycle.updatePlayerCount(7);
		sent.clear();
		now.addAndGet(35L * 60_000L);
		LifecycleBridge afterCrash = new LifecycleBridge(store, () -> cfgHolder[0], (w, p, imp) -> {
			// Verify running=true is only updated after Crash Recovery or check sequence via sent list
			sent.add(new SentMessage(w, p, imp));
			return true;
		}, now::get, LoggerFactory.getLogger("LifecycleTest"));
		afterCrash.onStarted("26.1.2", 0);

		assertEquals(2, sent.size());
		JsonObject crash = sent.get(0).firstEmbed();
		assertEquals(0xED4245, crash.get("color").getAsInt());
		assertEquals("Crash Recovery Detected", crash.get("title").getAsString());
		assertTrue(hasField(crash, "Last Players", "7"));
		assertTrue(hasField(crash, "Last Run Uptime", "35m"));

		JsonObject recoveredOnline = sent.get(1).firstEmbed();
		assertEquals(0x57F287, recoveredOnline.get("color").getAsInt());
		assertEquals("Server Online", recoveredOnline.get("title").getAsString());

		// 5. Crash left running=true, but crash_detection=false -> only Server Online.
		sent.clear();
		cfgHolder[0] = new LifecycleBridge.Config(true, "chat", false, "Mejta", "");
		now.addAndGet(5_000L);
		afterCrash.onStarted("26.1.2", 0);
		assertEquals(1, sent.size());
		assertEquals("Server Online", sent.get(0).firstEmbed().get("title").getAsString());
	}

	@Test
	void crateWinAndCommunityQuestEmbedsAndGatingWork() {
		UUID steveUuid = UUID.fromString("12345678-1234-1234-1234-123456789abc");
		Instant ts = Instant.parse("2026-12-18T12:00:00Z");

		MejtaDiscord.Snapshot enabledSnap = snapshot(true, true);
		MejtaDiscord.Snapshot cratesOffSnap = snapshot(false, true);
		MejtaDiscord.Snapshot questsOffSnap = snapshot(true, false);

		Notification crateWin = Notification.builder("mejtacrates", "mejtacrates.win")
				.severity(Severity.INFO)
				.title("Rare Crate Win!")
				.message("Steve opened Mythic Crate and won an Elytra!")
				.field("player", "Steve")
				.field("uuid", steveUuid.toString())
				.field("crate", "Mythic Crate")
				.field("reward", "Unbreakable Elytra")
				.field("chance", "1.5")
				.timestamp(ts)
				.build();

		assertTrue(DiscordNotifications.accepts(crateWin, enabledSnap));
		assertFalse(DiscordNotifications.accepts(crateWin, cratesOffSnap));

		JsonObject cratePayload = DiscordNotifications.renderPayload(crateWin, enabledSnap);
		JsonObject crateEmbed = cratePayload.getAsJsonArray("embeds").get(0).getAsJsonObject();
		assertEquals(Embeds.COLOR_CRATE_WIN, crateEmbed.get("color").getAsInt());
		assertEquals("Rare Crate Win!", crateEmbed.get("title").getAsString());
		assertEquals("https://mc-heads.net/avatar/" + steveUuid + "/64",
				crateEmbed.getAsJsonObject("thumbnail").get("url").getAsString());
		assertTrue(hasField(crateEmbed, "Player", "Steve"));
		assertTrue(hasField(crateEmbed, "Crate", "Mythic Crate"));
		assertTrue(hasField(crateEmbed, "Reward", "Unbreakable Elytra"));
		assertTrue(hasField(crateEmbed, "Chance", "1.5%"));

		// Name-only crate win fallback uses mc-heads.net username URL
		JsonObject nameOnlyCrate = Embeds.crateWin("Mejta", "", "", "", null, "Alex", "Vote Crate", "Diamond x16", "5%", ts);
		JsonObject nameOnlyEmbed = nameOnlyCrate.getAsJsonArray("embeds").get(0).getAsJsonObject();
		assertEquals("https://mc-heads.net/avatar/Alex/64",
				nameOnlyEmbed.getAsJsonObject("thumbnail").get("url").getAsString());

		Notification communityQuest = Notification.builder("mejtaquests", "mejtaquests.community")
				.severity(Severity.INFO)
				.title("Community Goal Reached!")
				.message("The server mined 1,000,000 stone together!")
				.field("goal", "Mine 1,000,000 Stone")
				.field("key_all", "2x Mythic Key")
				.field("Contributors", "42 players")
				.timestamp(ts)
				.build();

		assertTrue(DiscordNotifications.accepts(communityQuest, enabledSnap));
		assertFalse(DiscordNotifications.accepts(communityQuest, questsOffSnap));

		JsonObject questPayload = DiscordNotifications.renderPayload(communityQuest, enabledSnap);
		JsonObject questEmbed = questPayload.getAsJsonArray("embeds").get(0).getAsJsonObject();
		assertEquals(Embeds.COLOR_COMMUNITY_QUEST, questEmbed.get("color").getAsInt());
		assertEquals("Community Goal Reached!", questEmbed.get("title").getAsString());
		assertTrue(hasField(questEmbed, "Goal", "Mine 1,000,000 Stone"));
		assertTrue(hasField(questEmbed, "Key-All Reward", "2x Mythic Key"));
		assertTrue(hasField(questEmbed, "Contributors", "42 players"));
	}

	private static MejtaDiscord.Snapshot snapshot(boolean crateWins, boolean communityQuests) {
		return new MejtaDiscord.Snapshot(
				true,
				Routing.parse(DiscordSettings.NOTIFY_ROUTING.defaultValue()),
				Severity.INFO,
				"Mejta",
				"",
				true,
				"{player}",
				"",
				true,
				true,
				true,
				true,
				"[Discord] {user}: {message}",
				256,
				10,
				30,
				List.of(),
				true,
				"",
				"",
				new RoleSyncService.SyncConfig(false, "", "", "", Map.of(), 5),
				new GrimAcBridge.Config(true, "alerts", 1, 3, "Mejta", ""),
				new LifecycleBridge.Config(true, "chat", true, "Mejta", ""),
				crateWins,
				communityQuests);
	}

	private static boolean hasField(JsonObject embed, String name, String value) {
		JsonArray fields = embed.getAsJsonArray("fields");
		assertNotNull(fields, "embed missing fields: " + embed);
		for (var el : fields) {
			JsonObject f = el.getAsJsonObject();
			if (name.equals(f.get("name").getAsString()) && value.equals(f.get("value").getAsString())) {
				return true;
			}
		}
		return false;
	}
}
