package com.mejta.mejtadiscord.net;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;

import com.mejta.mejtadiscord.sync.LinkManager;
import com.mejta.mejtadiscord.sync.LinkStore;
import com.mejta.mejtadiscord.text.Redactor;

class DiscordRestAndSlashCommandsTest {
	private static final Logger LOG = LoggerFactory.getLogger("RestSlashTest");
	private static final String TOKEN = "MTIzNDU2Nzg5MDEyMzQ1Njc4.GabcDE.secretBotTokenValue1234567890";

	record CapturedRequest(String method, String path, String auth, String body) {
	}

	HttpServer server;
	String baseUrl;
	final List<CapturedRequest> requests = new CopyOnWriteArrayList<>();
	final AtomicInteger member429Once = new AtomicInteger();
	DiscordRestClient rest;

	@BeforeEach
	void start() throws Exception {
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/", exchange -> {
			String method = exchange.getRequestMethod();
			String path = exchange.getRequestURI().getPath();
			String auth = exchange.getRequestHeaders().getFirst("Authorization");
			String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
			requests.add(new CapturedRequest(method, path, auth, body));

			int status = 200;
			String resp = "{}";
			if (path.equals("/guilds/100/members/200")) {
				if (member429Once.getAndIncrement() == 0) {
					status = 429;
					resp = "{\"retry_after\": 0.05}";
				} else {
					resp = """
							{"nick":"BoosterNick","roles":["111","222"],"premium_since":"2026-01-10T12:00:00.000000+00:00",
							 "user":{"id":"200","username":"booster","global_name":"Booster"}}
							""";
				}
			} else if (path.equals("/guilds/100/members/201")) {
				resp = """
						{"roles":["111"],"premium_since":null,"user":{"id":"201","username":"regular"}}
						""";
			} else if (path.equals("/guilds/100/members/404")) {
				status = 404;
				resp = "{\"message\":\"Unknown Member\"}";
			} else if (path.equals("/guilds/100/members/500")) {
				status = 500;
				resp = "server error";
			} else if (path.startsWith("/interactions/") && path.endsWith("/callback")) {
				status = 204;
				resp = "";
			}

			byte[] outBytes = resp.getBytes(StandardCharsets.UTF_8);
			exchange.sendResponseHeaders(status, outBytes.length == 0 ? -1 : outBytes.length);
			if (outBytes.length > 0) {
				try (OutputStream out = exchange.getResponseBody()) {
					out.write(outBytes);
				}
			}
			exchange.close();
		});
		server.start();
		baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
		Redactor redactor = new Redactor();
		redactor.setSecrets(List.of(TOKEN));
		rest = new DiscordRestClient(HttpClient.newHttpClient(), redactor, LOG, () -> TOKEN, baseUrl);
	}

	@AfterEach
	void stop() {
		server.stop(0);
	}

	@Test
	void fetchesMembersDetectsBoostRetries429AndDistinguishes404() {
		Optional<DiscordRestClient.GuildMember> booster = rest.fetchMember("100", "200");
		assertTrue(booster.isPresent());
		assertEquals("200", booster.get().userId());
		assertEquals("BoosterNick", booster.get().username());
		assertEquals(Set.of("111", "222"), booster.get().roleIds());
		assertTrue(booster.get().boosting(), "premium_since != null means boosting");
		assertEquals("Bot " + TOKEN, requests.get(0).auth());

		Optional<DiscordRestClient.GuildMember> regular = rest.fetchMember("100", "201");
		assertTrue(regular.isPresent());
		assertFalse(regular.get().boosting());
		assertEquals(Set.of("111"), regular.get().roleIds());

		assertEquals(DiscordRestClient.MemberFetch.FetchStatus.NOT_FOUND, rest.fetchMemberStatus("100", "404").status());
		assertEquals(DiscordRestClient.MemberFetch.FetchStatus.ERROR, rest.fetchMemberStatus("100", "500").status());
	}

	@Test
	void registersGuildAndGlobalSlashCommands() {
		JsonArray defs = SlashCommands.buildCommandDefinitions();
		assertEquals(3, defs.size());
		assertTrue(rest.registerGuildCommands("999", "100", defs));
		CapturedRequest guildReq = requests.get(requests.size() - 1);
		assertEquals("PUT", guildReq.method());
		assertEquals("/applications/999/guilds/100/commands", guildReq.path());
		assertEquals("Bot " + TOKEN, guildReq.auth());

		assertTrue(rest.registerGuildCommands("999", "", defs));
		CapturedRequest globalReq = requests.get(requests.size() - 1);
		assertEquals("/applications/999/commands", globalReq.path());
	}

	@Test
	void handlesPlayersTpsAndLinkSlashCommands() {
		// In-memory LinkManager
		var backing = new com.mejta.mejtacore.api.storage.DataStore() {
			final java.util.Map<String, JsonObject> docs = new java.util.concurrent.ConcurrentHashMap<>();

			@Override
			public Optional<JsonObject> read(String key) {
				return Optional.ofNullable(docs.get(key));
			}

			@Override
			public void write(String key, JsonObject value) {
				docs.put(key, value);
			}

			@Override
			public java.util.concurrent.CompletableFuture<Void> writeDurable(String key, JsonObject value) {
				write(key, value);
				return java.util.concurrent.CompletableFuture.completedFuture(null);
			}

			@Override
			public void writeNow(String key, JsonObject value) {
				write(key, value);
			}

			@Override
			public void delete(String key) {
				docs.remove(key);
			}

			@Override
			public List<String> keys(String folder) {
				return List.copyOf(docs.keySet());
			}

			@Override
			public java.util.concurrent.CompletableFuture<Void> flush() {
				return java.util.concurrent.CompletableFuture.completedFuture(null);
			}
		};
		LinkStore store = new LinkStore(backing);
		LinkManager linkManager = new LinkManager(store);
		UUID playerUuid = UUID.fromString("12345678-1234-1234-1234-1234567890ab");
		String code = linkManager.generateCode(playerUuid, "Alex");

		AtomicReference<LinkStore.LinkRecord> linkedCallback = new AtomicReference<>();
		SlashCommands slash = new SlashCommands(
				() -> rest,
				() -> new SlashCommands.ServerStats(List.of("Alex", "Steve"), 40, 19.9, 12.4, 1024, 4096),
				() -> linkManager,
				linkedCallback::set,
				new Redactor(), LOG, null);

		// /players
		assertTrue(slash.handleInteractionBlocking(interaction("i1", "tok1", "players", null, "555", "alex_dc")));
		JsonObject playersResp = JsonParser.parseString(requests.get(requests.size() - 1).body()).getAsJsonObject();
		assertEquals(4, playersResp.get("type").getAsInt());
		JsonObject playersEmbed = playersResp.getAsJsonObject("data").getAsJsonArray("embeds").get(0).getAsJsonObject();
		assertEquals("Online Players (2 / 40)", playersEmbed.get("title").getAsString());
		assertEquals("Alex, Steve", playersEmbed.get("description").getAsString());

		// /tps
		assertTrue(slash.handleInteractionBlocking(interaction("i2", "tok2", "tps", null, "555", "alex_dc")));
		JsonObject tpsResp = JsonParser.parseString(requests.get(requests.size() - 1).body()).getAsJsonObject();
		JsonObject tpsEmbed = tpsResp.getAsJsonObject("data").getAsJsonArray("embeds").get(0).getAsJsonObject();
		assertEquals("Server Performance", tpsEmbed.get("title").getAsString());
		assertEquals(4, tpsEmbed.getAsJsonArray("fields").size());

		// /link <code>
		assertTrue(slash.handleInteractionBlocking(interaction("i3", "tok3", "link", code, "555", "alex_dc")));
		JsonObject linkResp = JsonParser.parseString(requests.get(requests.size() - 1).body()).getAsJsonObject();
		assertEquals(64, linkResp.getAsJsonObject("data").get("flags").getAsInt(), "ephemeral response");
		assertTrue(linkResp.getAsJsonObject("data").get("content").getAsString().contains("Alex"));
		assertEquals(playerUuid, linkedCallback.get().mcUuid());
		assertEquals("555", linkedCallback.get().discordId());
	}

	private static JsonObject interaction(String id, String token, String name, String codeOption, String userId, String username) {
		JsonObject root = new JsonObject();
		root.addProperty("type", 2);
		root.addProperty("id", id);
		root.addProperty("token", token);
		JsonObject data = new JsonObject();
		data.addProperty("name", name);
		if (codeOption != null) {
			JsonArray opts = new JsonArray();
			JsonObject opt = new JsonObject();
			opt.addProperty("name", "code");
			opt.addProperty("value", codeOption);
			opts.add(opt);
			data.add("options", opts);
		}
		root.add("data", data);
		JsonObject user = new JsonObject();
		user.addProperty("id", userId);
		user.addProperty("username", username);
		JsonObject member = new JsonObject();
		member.add("user", user);
		root.add("member", member);
		return root;
	}
}
