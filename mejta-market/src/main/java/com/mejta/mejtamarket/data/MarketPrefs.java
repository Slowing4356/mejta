package com.mejta.mejtamarket.data;

import java.util.Optional;
import java.util.UUID;

import com.google.gson.JsonObject;

/**
 * Per-player market preferences persisted under {@code prefs/<uuid>}.
 *
 * <p>Controls whether the player has opted in to let the market bot buy their listings and
 * deliver items into their buy orders.
 */
public record MarketPrefs(UUID player, boolean allowBotTrades) {
	public JsonObject toJson() {
		JsonObject o = new JsonObject();
		o.addProperty("player", player.toString());
		o.addProperty("allow_bot_trades", allowBotTrades);
		return o;
	}

	public static Optional<MarketPrefs> fromJson(JsonObject o) {
		try {
			UUID player = UUID.fromString(Json.string(o, "player"));
			boolean allowBotTrades = o.has("allow_bot_trades") && o.get("allow_bot_trades").getAsBoolean();
			return Optional.of(new MarketPrefs(player, allowBotTrades));
		} catch (RuntimeException e) {
			return Optional.empty();
		}
	}
}
