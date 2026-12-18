package com.mejta.mejtacosmetics.data;

import java.util.Locale;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * Per-player cosmetic selections persisted in {@code DataStore} under {@code players/<uuid>}.
 */
public record PlayerCosmeticsData(
		String chatTagId,
		String arrowTrail,
		String elytraTrail,
		boolean joinFirework,
		String deathBurst) {
	public static final PlayerCosmeticsData EMPTY = new PlayerCosmeticsData("", "", "", false, "");

	public PlayerCosmeticsData {
		chatTagId = normalize(chatTagId);
		arrowTrail = normalize(arrowTrail);
		elytraTrail = normalize(elytraTrail);
		deathBurst = normalize(deathBurst);
	}

	public PlayerCosmeticsData withChatTagId(String id) {
		return new PlayerCosmeticsData(id, arrowTrail, elytraTrail, joinFirework, deathBurst);
	}

	public PlayerCosmeticsData withArrowTrail(String style) {
		return new PlayerCosmeticsData(chatTagId, style, elytraTrail, joinFirework, deathBurst);
	}

	public PlayerCosmeticsData withElytraTrail(String style) {
		return new PlayerCosmeticsData(chatTagId, arrowTrail, style, joinFirework, deathBurst);
	}

	public PlayerCosmeticsData withJoinFirework(boolean enabled) {
		return new PlayerCosmeticsData(chatTagId, arrowTrail, elytraTrail, enabled, deathBurst);
	}

	public PlayerCosmeticsData withDeathBurst(String style) {
		return new PlayerCosmeticsData(chatTagId, arrowTrail, elytraTrail, joinFirework, style);
	}

	public boolean isEmpty() {
		return chatTagId.isEmpty() && arrowTrail.isEmpty() && elytraTrail.isEmpty() && !joinFirework && deathBurst.isEmpty();
	}

	public JsonObject toJson() {
		JsonObject o = new JsonObject();
		if (!chatTagId.isEmpty()) {
			o.addProperty("chat_tag", chatTagId);
		}
		if (!arrowTrail.isEmpty()) {
			o.addProperty("arrow_trail", arrowTrail);
		}
		if (!elytraTrail.isEmpty()) {
			o.addProperty("elytra_trail", elytraTrail);
		}
		if (joinFirework) {
			o.addProperty("join_firework", true);
		}
		if (!deathBurst.isEmpty()) {
			o.addProperty("death_burst", deathBurst);
		}
		return o;
	}

	public static PlayerCosmeticsData fromJson(JsonObject o) {
		if (o == null) {
			return EMPTY;
		}
		String tag = str(o, "chat_tag");
		String arrow = str(o, "arrow_trail");
		String elytra = str(o, "elytra_trail");
		boolean firework = o.has("join_firework") && o.get("join_firework").isJsonPrimitive() && o.get("join_firework").getAsBoolean();
		String death = str(o, "death_burst");
		return new PlayerCosmeticsData(tag, arrow, elytra, firework, death);
	}

	private static String normalize(String raw) {
		return raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
	}

	private static String str(JsonObject o, String key) {
		JsonElement el = o.get(key);
		return el != null && el.isJsonPrimitive() ? el.getAsString() : "";
	}
}
