package com.mejta.mejtadiscord.net;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.Supplier;

import org.slf4j.Logger;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import com.mejta.mejtacore.api.metrics.Metrics;
import com.mejta.mejtadiscord.sync.LinkManager;
import com.mejta.mejtadiscord.sync.LinkStore;
import com.mejta.mejtadiscord.text.Embeds;
import com.mejta.mejtadiscord.text.Redactor;

/**
 * Registers and handles Discord slash commands: {@code /players}, {@code /tps}, and {@code /link}.
 * Runs REST registration and interaction callbacks on a dedicated daemon executor so neither the
 * gateway thread nor the Minecraft server thread ever blocks on HTTP.
 */
public final class SlashCommands {
	/** Snapshot of server state for {@code /players} and {@code /tps}. */
	public record ServerStats(List<String> onlinePlayers, int maxPlayers, double tps, double mspt, long usedMemoryMb,
			long maxMemoryMb) {
		public ServerStats {
			onlinePlayers = onlinePlayers == null ? List.of() : List.copyOf(onlinePlayers);
		}
	}

	private final Supplier<DiscordRestClient> restSupplier;
	private final Supplier<ServerStats> statsSupplier;
	private final Supplier<LinkManager> linkManagerSupplier;
	private final Consumer<LinkStore.LinkRecord> onLinked;
	private final Redactor redactor;
	private final Logger log;
	private final Metrics.Counter commandCounter;
	private volatile ExecutorService executor;

	public SlashCommands(Supplier<DiscordRestClient> restSupplier, Supplier<ServerStats> statsSupplier,
			Supplier<LinkManager> linkManagerSupplier, Consumer<LinkStore.LinkRecord> onLinked,
			Redactor redactor, Logger log, Metrics.Counter commandCounter) {
		this.restSupplier = Objects.requireNonNull(restSupplier, "restSupplier");
		this.statsSupplier = Objects.requireNonNull(statsSupplier, "statsSupplier");
		this.linkManagerSupplier = Objects.requireNonNull(linkManagerSupplier, "linkManagerSupplier");
		this.onLinked = onLinked;
		this.redactor = Objects.requireNonNull(redactor, "redactor");
		this.log = Objects.requireNonNull(log, "log");
		this.commandCounter = commandCounter;
	}

	public synchronized void start() {
		if (executor == null || executor.isShutdown()) {
			executor = Executors.newSingleThreadExecutor(r -> Threads.daemon("MejtaDiscord-Slash", r, redactor, log));
		}
	}

	public synchronized void stop() {
		if (executor != null) {
			executor.shutdownNow();
			executor = null;
		}
	}

	/** Builds the Discord JSON command definitions for {@code /players}, {@code /tps}, and {@code /link}. */
	public static JsonArray buildCommandDefinitions() {
		JsonArray commands = new JsonArray();

		JsonObject players = new JsonObject();
		players.addProperty("name", "players");
		players.addProperty("description", "List online players on the Minecraft server");
		players.addProperty("type", 1);
		commands.add(players);

		JsonObject tps = new JsonObject();
		tps.addProperty("name", "tps");
		tps.addProperty("description", "Show live server TPS, MSPT, player count, and memory usage");
		tps.addProperty("type", 1);
		commands.add(tps);

		JsonObject link = new JsonObject();
		link.addProperty("name", "link");
		link.addProperty("description", "Link your Discord account to your Minecraft account");
		link.addProperty("type", 1);
		JsonArray options = new JsonArray();
		JsonObject codeOpt = new JsonObject();
		codeOpt.addProperty("type", 3); // STRING
		codeOpt.addProperty("name", "code");
		codeOpt.addProperty("description", "The 6-character code from /link in Minecraft");
		codeOpt.addProperty("required", true);
		options.add(codeOpt);
		link.add("options", options);
		commands.add(link);

		return commands;
	}

	/** Registers {@code /players}, {@code /tps}, and {@code /link} asynchronously. */
	public void registerCommandsAsync(String appId, String guildId) {
		ExecutorService exec = executor;
		if (exec == null || exec.isShutdown() || appId == null || appId.isBlank()) {
			return;
		}
		exec.execute(() -> {
			DiscordRestClient rest = restSupplier.get();
			if (rest == null) {
				return;
			}
			boolean ok = rest.registerGuildCommands(appId, guildId, buildCommandDefinitions());
			if (ok) {
				log.info("[MejtaDiscord] Registered Discord slash commands (/players, /tps, /link){}",
						guildId == null || guildId.isBlank() ? " globally" : " for guild " + guildId);
			}
		});
	}

	/** Handles a gateway {@code INTERACTION_CREATE} payload asynchronously. */
	public void handleInteractionAsync(JsonObject interaction) {
		ExecutorService exec = executor;
		if (exec == null || exec.isShutdown() || interaction == null) {
			return;
		}
		exec.execute(() -> handleInteractionBlocking(interaction));
	}

	/** Synchronous interaction handler (also directly unit-testable). */
	public boolean handleInteractionBlocking(JsonObject interaction) {
		if (interaction == null) {
			return false;
		}
		int type = interaction.has("type") && interaction.get("type").isJsonPrimitive() ? interaction.get("type").getAsInt() : -1;
		if (type != 2) { // APPLICATION_COMMAND
			return false;
		}
		String id = string(interaction, "id");
		String token = string(interaction, "token");
		JsonObject data = object(interaction, "data");
		String name = string(data, "name").toLowerCase(Locale.ROOT);
		if (id.isEmpty() || token.isEmpty() || name.isEmpty()) {
			return false;
		}
		if (commandCounter != null) {
			commandCounter.increment();
		}
		JsonObject response = switch (name) {
			case "players" -> buildPlayersResponse();
			case "tps" -> buildTpsResponse();
			case "link" -> buildLinkResponse(interaction, data);
			default -> Embeds.interactionMessage("Unknown command: /" + name, true);
		};
		DiscordRestClient rest = restSupplier.get();
		return rest != null && rest.respondInteraction(id, token, response);
	}

	private JsonObject buildPlayersResponse() {
		ServerStats stats = statsSupplier.get();
		if (stats == null) {
			return Embeds.interactionMessage("Server status is unavailable right now.", true);
		}
		int count = stats.onlinePlayers().size();
		String title = "Online Players (" + count + " / " + stats.maxPlayers() + ")";
		String description = count == 0
				? "No players are currently online."
				: String.join(", ", stats.onlinePlayers());
		int color = count > 0 ? Embeds.COLOR_JOIN : Embeds.COLOR_NEUTRAL;
		JsonObject embed = Embeds.buildEmbed(title, description, color, Map.of(), "", "MejtaDiscord", Instant.now());
		return Embeds.interactionEmbed(embed, false);
	}

	private JsonObject buildTpsResponse() {
		ServerStats stats = statsSupplier.get();
		if (stats == null) {
			return Embeds.interactionMessage("Server status is unavailable right now.", true);
		}
		double tps = Math.clamp(stats.tps(), 0.0, 20.0);
		double mspt = Math.max(0.0, stats.mspt());
		int color = tps >= 19.0 ? Embeds.COLOR_JOIN : tps >= 15.0 ? Embeds.COLOR_WARNING : Embeds.COLOR_CRITICAL;
		Map<String, String> fields = new LinkedHashMap<>();
		fields.put("TPS", String.format(Locale.ROOT, "%.1f / 20.0", tps));
		fields.put("MSPT", String.format(Locale.ROOT, "%.1f ms", mspt));
		fields.put("Players", stats.onlinePlayers().size() + " / " + stats.maxPlayers());
		fields.put("Memory", stats.usedMemoryMb() + " MB / " + stats.maxMemoryMb() + " MB");
		JsonObject embed = Embeds.buildEmbed("Server Performance", "", color, fields, "", "MejtaDiscord", Instant.now());
		return Embeds.interactionEmbed(embed, false);
	}

	private JsonObject buildLinkResponse(JsonObject interaction, JsonObject data) {
		LinkManager lm = linkManagerSupplier.get();
		if (lm == null) {
			return Embeds.interactionMessage("Account linking is unavailable right now.", true);
		}
		String code = findStringOption(data, "code");
		JsonObject member = object(interaction, "member");
		JsonObject user = member != null ? object(member, "user") : object(interaction, "user");
		String userId = string(user, "id");
		String userName = string(member, "nick");
		if (userName.isEmpty()) {
			userName = string(user, "global_name");
		}
		if (userName.isEmpty()) {
			userName = string(user, "username");
		}
		LinkManager.LinkResult result = lm.completeLink(code, userId, userName);
		if (result.success() && result.record() != null && onLinked != null) {
			onLinked.accept(result.record());
		}
		return Embeds.interactionMessage(result.message(), true);
	}

	private static String findStringOption(JsonObject data, String optionName) {
		if (data == null || !data.has("options") || !data.get("options").isJsonArray()) {
			return "";
		}
		for (JsonElement el : data.getAsJsonArray("options")) {
			if (!el.isJsonObject()) {
				continue;
			}
			JsonObject opt = el.getAsJsonObject();
			if (optionName.equalsIgnoreCase(string(opt, "name"))) {
				return string(opt, "value");
			}
		}
		return "";
	}

	private static JsonObject object(JsonObject o, String key) {
		return o != null && o.has(key) && o.get(key).isJsonObject() ? o.getAsJsonObject(key) : null;
	}

	private static String string(JsonObject o, String key) {
		return o != null && o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : "";
	}
}
