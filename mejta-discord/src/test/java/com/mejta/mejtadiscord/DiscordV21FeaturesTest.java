package com.mejta.mejtadiscord;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import com.mejta.mejtacore.api.rank.Rank;
import com.mejta.mejtadiscord.net.GatewayClient;
import com.mejta.mejtadiscord.sync.RoleSyncService;
import com.mejta.mejtadiscord.sync.RoleSyncService.SyncAction;
import com.mejta.mejtadiscord.sync.RoleSyncService.SyncConfig;
import com.mejta.mejtadiscord.sync.RoleSyncService.SyncDecision;
import com.mejta.mejtadiscord.text.Inbound;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DiscordV21FeaturesTest {

	private static final Rank MEMBER = new Rank("member", "Member", "", "", 0, null, List.of());
	private static final Rank PLUS = new Rank("plus", "Plus", "", "", 10, "member", List.of());
	private static final Rank VIP = new Rank("vip", "VIP", "", "", 20, "plus", List.of());
	private static final Rank VIPPLUS = new Rank("vipplus", "VIP+", "", "", 30, "vip", List.of());

	private static final Map<String, Rank> RANKS = Map.of(
			"member", MEMBER,
			"plus", PLUS,
			"vip", VIP,
			"vipplus", VIPPLUS);

	@Test
	void roleMapJsonParsesMergesWithPriorityAndResolvesHighestWeightWithBooster() {
		JsonElement defaultMap = DiscordSettings.defaultRoleMapJson();
		assertTrue(defaultMap.isJsonObject());
		assertEquals(0, defaultMap.getAsJsonObject().size(), "Default sync.role_map should be empty {}");

		JsonElement roleMapJson = JsonParser.parseString("""
				{
				  "123456789": "plus",
				  "987654321": "VIP",
				  "111222333": "vipplus",
				  "invalid-id": "plus",
				  "555555555": "BAD RANK!"
				}
				""");

		Map<String, String> merged = RoleSyncService.mergeMappings(
				"123456789=member, 444444444=plus",
				Optional.of(roleMapJson));

		// sync.role_map takes priority over legacy sync.role_mappings for 123456789
		assertEquals("plus", merged.get("123456789"));
		assertEquals("vip", merged.get("987654321"));
		assertEquals("vipplus", merged.get("111222333"));
		// Legacy-only entry is preserved
		assertEquals("plus", merged.get("444444444"));
		// Invalid entries are ignored
		assertFalse(merged.containsKey("invalid-id"));
		assertFalse(merged.containsKey("555555555"));

		SyncConfig cfg = new SyncConfig(true, "999999999", "777777777", "vipplus", merged, 5);

		// Member holds both plus and vip roles -> highest weight (vip) wins
		SyncDecision multiRole = RoleSyncService.resolve(
				Set.of("123456789", "987654321"), false, cfg, MEMBER, "",
				id -> Optional.ofNullable(RANKS.get(id)), MEMBER);
		assertEquals(SyncAction.SET_RANK, multiRole.action());
		assertEquals("vip", multiRole.targetRankId());

		// Member holds plus role + is Server Booster -> vipplus (weight 30) beats plus (weight 10)
		SyncDecision booster = RoleSyncService.resolve(
				Set.of("123456789"), true, cfg, PLUS, "plus",
				id -> Optional.ofNullable(RANKS.get(id)), MEMBER);
		assertEquals(SyncAction.SET_RANK, booster.action());
		assertEquals("vipplus", booster.targetRankId());
	}

	@Test
	void closeCode4014DiagnosticNamesExactIntentsAndPortalPath() {
		String chatOnly = GatewayClient.describeFatal(4014, GatewayClient.CHAT_INTENTS);
		assertTrue(chatOnly.contains("4014"));
		assertTrue(chatOnly.contains("Message Content Intent"));
		assertFalse(chatOnly.contains("Server Members Intent"));
		assertTrue(chatOnly.contains("https://discord.com/developers/applications -> Your App -> Bot -> Privileged Gateway Intents"));

		String withSync = GatewayClient.describeFatal(4014, GatewayClient.SYNC_INTENTS);
		assertTrue(withSync.contains("4014"));
		assertTrue(withSync.contains("Message Content Intent"));
		assertTrue(withSync.contains("Server Members Intent"));
		assertTrue(withSync.contains("https://discord.com/developers/applications -> Your App -> Bot -> Privileged Gateway Intents"));

		String requiredSync = GatewayClient.describeRequiredIntents(GatewayClient.SYNC_INTENTS);
		assertTrue(requiredSync.contains("Message Content Intent"));
		assertTrue(requiredSync.contains("Server Members Intent"));
	}

	@Test
	void emptyContentDetectionIdentifiesMissingMessageContentIntent() {
		String channelId = "123456789012345678";
		String botId = "999999999999999999";

		// Non-bot user message in chat channel with empty content, no attachments, no embeds -> TRUE
		JsonObject emptyUserMsg = baseMessage(channelId, "111111111111111111", false, "");
		assertTrue(Inbound.from(emptyUserMsg, channelId, botId).isEmpty());
		assertTrue(Inbound.looksLikeMissingMessageContentIntent(emptyUserMsg, channelId, botId));

		// Non-empty content -> FALSE
		JsonObject normalMsg = baseMessage(channelId, "111111111111111111", false, "hello");
		assertFalse(Inbound.looksLikeMissingMessageContentIntent(normalMsg, channelId, botId));

		// Empty content but has attachment -> FALSE
		JsonObject withAttachment = baseMessage(channelId, "111111111111111111", false, "");
		JsonArray atts = new JsonArray();
		JsonObject att = new JsonObject();
		att.addProperty("filename", "pic.png");
		att.addProperty("url", "https://cdn.discordapp.com/pic.png");
		atts.add(att);
		withAttachment.add("attachments", atts);
		assertFalse(Inbound.looksLikeMissingMessageContentIntent(withAttachment, channelId, botId));

		// Empty content but has embed -> FALSE
		JsonObject withEmbed = baseMessage(channelId, "111111111111111111", false, "");
		JsonArray embeds = new JsonArray();
		embeds.add(new JsonObject());
		withEmbed.add("embeds", embeds);
		assertFalse(Inbound.looksLikeMissingMessageContentIntent(withEmbed, channelId, botId));

		// Bot author -> FALSE
		JsonObject botMsg = baseMessage(channelId, "222222222222222222", true, "");
		assertFalse(Inbound.looksLikeMissingMessageContentIntent(botMsg, channelId, botId));

		// Different channel -> FALSE
		JsonObject otherChannel = baseMessage("888888888888888888", "111111111111111111", false, "");
		assertFalse(Inbound.looksLikeMissingMessageContentIntent(otherChannel, channelId, botId));
	}

	private static JsonObject baseMessage(String channelId, String authorId, boolean isBot, String content) {
		JsonObject d = new JsonObject();
		d.addProperty("channel_id", channelId);
		d.addProperty("type", 0);
		d.addProperty("content", content);
		JsonObject author = new JsonObject();
		author.addProperty("id", authorId);
		author.addProperty("username", "Alice");
		author.addProperty("bot", isBot);
		d.add("author", author);
		return d;
	}
}
