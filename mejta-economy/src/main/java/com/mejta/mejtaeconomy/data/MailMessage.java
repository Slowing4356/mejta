package com.mejta.mejtaeconomy.data;

import java.util.UUID;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/** One offline message in a player's mailbox. */
public record MailMessage(int id, UUID from, String fromName, long millis, String text, boolean read) {
	public MailMessage {
		fromName = fromName == null || fromName.isBlank() ? "Unknown" : fromName;
		text = text == null ? "" : text;
	}

	public MailMessage withRead(boolean value) {
		return new MailMessage(id, from, fromName, millis, text, value);
	}

	public JsonObject toJson() {
		JsonObject o = new JsonObject();
		o.addProperty("id", id);
		o.addProperty("from", from.toString());
		o.addProperty("from_name", fromName);
		o.addProperty("time", millis);
		o.addProperty("text", text);
		o.addProperty("read", read);
		return o;
	}

	public static MailMessage fromJson(JsonObject o) {
		try {
			JsonElement from = o.get("from");
			return new MailMessage(o.get("id").getAsInt(), UUID.fromString(from.getAsString()),
					o.has("from_name") ? o.get("from_name").getAsString() : "Unknown",
					o.has("time") ? o.get("time").getAsLong() : 0L,
					o.has("text") ? o.get("text").getAsString() : "",
					o.has("read") && o.get("read").getAsBoolean());
		} catch (RuntimeException e) {
			return null;
		}
	}
}
