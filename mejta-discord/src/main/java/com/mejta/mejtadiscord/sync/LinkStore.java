package com.mejta.mejtadiscord.sync;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import com.mejta.mejtacore.api.storage.DataStore;

/**
 * Bidirectional persistent store of Minecraft UUID &lt;-&gt; Discord User ID links, stored in
 * {@code MejtaCoreAPI.dataStore("mejtadiscord")} under {@code links/<uuid>}. Thread-safe.
 */
public final class LinkStore {
	public static final String PREFIX = "links";

	/**
	 * A persisted account link.
	 *
	 * @param mcUuid         Minecraft player UUID
	 * @param mcName         last known Minecraft username
	 * @param discordId      Discord user snowflake ID
	 * @param discordName    last known Discord username/display name
	 * @param linkedAtMillis epoch millis when linked
	 * @param syncedRankId   rank ID last granted by Discord role sync (empty if none granted by Discord)
	 */
	public record LinkRecord(UUID mcUuid, String mcName, String discordId, String discordName, long linkedAtMillis,
			String syncedRankId) {
		public LinkRecord {
			Objects.requireNonNull(mcUuid, "mcUuid");
			mcName = mcName == null ? "" : mcName;
			discordId = discordId == null ? "" : discordId;
			discordName = discordName == null ? "" : discordName;
			syncedRankId = syncedRankId == null ? "" : syncedRankId;
		}

		public LinkRecord withSyncedRank(String rankId) {
			return new LinkRecord(mcUuid, mcName, discordId, discordName, linkedAtMillis, rankId == null ? "" : rankId);
		}

		public LinkRecord withNames(String newMcName, String newDiscordName) {
			return new LinkRecord(mcUuid, newMcName == null || newMcName.isBlank() ? mcName : newMcName,
					discordId, newDiscordName == null || newDiscordName.isBlank() ? discordName : newDiscordName,
					linkedAtMillis, syncedRankId);
		}

		public JsonObject toJson() {
			JsonObject obj = new JsonObject();
			obj.addProperty("mcUuid", mcUuid.toString());
			obj.addProperty("mcName", mcName);
			obj.addProperty("discordId", discordId);
			obj.addProperty("discordName", discordName);
			obj.addProperty("linkedAtMillis", linkedAtMillis);
			obj.addProperty("syncedRankId", syncedRankId);
			return obj;
		}

		public static Optional<LinkRecord> fromJson(JsonObject obj) {
			if (obj == null) {
				return Optional.empty();
			}
			String uuidStr = string(obj, "mcUuid");
			String discordId = string(obj, "discordId");
			if (uuidStr.isEmpty() || discordId.isEmpty()) {
				return Optional.empty();
			}
			UUID uuid;
			try {
				uuid = UUID.fromString(uuidStr);
			} catch (IllegalArgumentException e) {
				return Optional.empty();
			}
			String mcName = string(obj, "mcName");
			String discordName = string(obj, "discordName");
			long linkedAt = longVal(obj, "linkedAtMillis");
			String syncedRankId = string(obj, "syncedRankId");
			return Optional.of(new LinkRecord(uuid, mcName, discordId, discordName, linkedAt, syncedRankId));
		}

		private static String string(JsonObject obj, String key) {
			JsonElement el = obj.get(key);
			return el != null && el.isJsonPrimitive() ? el.getAsString() : "";
		}

		private static long longVal(JsonObject obj, String key) {
			JsonElement el = obj.get(key);
			if (el != null && el.isJsonPrimitive()) {
				try {
					return el.getAsLong();
				} catch (NumberFormatException ignored) {
					return 0L;
				}
			}
			return 0L;
		}
	}

	private final DataStore dataStore;
	private final Map<UUID, LinkRecord> byUuid = new HashMap<>();
	private final Map<String, UUID> byDiscord = new HashMap<>();

	public LinkStore(DataStore dataStore) {
		this.dataStore = Objects.requireNonNull(dataStore, "dataStore");
	}

	/** Loads all persisted link records from {@code links/*} into the in-memory bidirectional index. */
	public synchronized int loadAll() {
		byUuid.clear();
		byDiscord.clear();
		int loaded = 0;
		for (String key : dataStore.keys(PREFIX)) {
			Optional<JsonObject> raw = dataStore.read(key);
			if (raw.isEmpty()) {
				continue;
			}
			Optional<LinkRecord> parsed = LinkRecord.fromJson(raw.get());
			if (parsed.isEmpty()) {
				continue;
			}
			LinkRecord rec = parsed.get();
			byUuid.put(rec.mcUuid(), rec);
			byDiscord.put(rec.discordId(), rec.mcUuid());
			loaded++;
		}
		return loaded;
	}

	public synchronized Optional<LinkRecord> byMc(UUID mcUuid) {
		return mcUuid == null ? Optional.empty() : Optional.ofNullable(byUuid.get(mcUuid));
	}

	public synchronized Optional<LinkRecord> byDiscord(String discordId) {
		if (discordId == null || discordId.isEmpty()) {
			return Optional.empty();
		}
		UUID uuid = byDiscord.get(discordId);
		return uuid == null ? Optional.empty() : Optional.ofNullable(byUuid.get(uuid));
	}

	public synchronized Optional<LinkRecord> byMcName(String mcName) {
		if (mcName == null || mcName.isBlank()) {
			return Optional.empty();
		}
		for (LinkRecord rec : byUuid.values()) {
			if (rec.mcName().equalsIgnoreCase(mcName)) {
				return Optional.of(rec);
			}
		}
		return Optional.empty();
	}

	public synchronized Collection<LinkRecord> all() {
		return List.copyOf(new ArrayList<>(byUuid.values()));
	}

	public synchronized int count() {
		return byUuid.size();
	}

	/** Stores or updates a link record, maintaining 1:1 bidirectional consistency. */
	public synchronized void put(LinkRecord record) {
		Objects.requireNonNull(record, "record");
		// Remove stale reverse entry if this MC UUID was previously linked to another Discord ID.
		LinkRecord prevByUuid = byUuid.get(record.mcUuid());
		if (prevByUuid != null && !prevByUuid.discordId().equals(record.discordId())) {
			byDiscord.remove(prevByUuid.discordId());
		}
		// Remove stale forward entry if this Discord ID was previously linked to another MC UUID.
		UUID prevUuidForDiscord = byDiscord.get(record.discordId());
		if (prevUuidForDiscord != null && !prevUuidForDiscord.equals(record.mcUuid())) {
			byUuid.remove(prevUuidForDiscord);
			dataStore.delete(DataStore.playerKey(PREFIX, prevUuidForDiscord));
		}
		byUuid.put(record.mcUuid(), record);
		byDiscord.put(record.discordId(), record.mcUuid());
		dataStore.write(DataStore.playerKey(PREFIX, record.mcUuid()), record.toJson());
	}

	/** Updates only the tracked Discord-synced rank ID for an existing link. */
	public synchronized Optional<LinkRecord> updateSyncedRank(UUID mcUuid, String syncedRankId) {
		LinkRecord existing = byUuid.get(mcUuid);
		if (existing == null) {
			return Optional.empty();
		}
		String next = syncedRankId == null ? "" : syncedRankId;
		if (existing.syncedRankId().equals(next)) {
			return Optional.of(existing);
		}
		LinkRecord updated = existing.withSyncedRank(next);
		byUuid.put(mcUuid, updated);
		dataStore.write(DataStore.playerKey(PREFIX, mcUuid), updated.toJson());
		return Optional.of(updated);
	}

	public synchronized Optional<LinkRecord> removeByMc(UUID mcUuid) {
		if (mcUuid == null) {
			return Optional.empty();
		}
		LinkRecord removed = byUuid.remove(mcUuid);
		if (removed != null) {
			byDiscord.remove(removed.discordId());
			dataStore.delete(DataStore.playerKey(PREFIX, mcUuid));
		}
		return Optional.ofNullable(removed);
	}

	public synchronized Optional<LinkRecord> removeByDiscord(String discordId) {
		if (discordId == null || discordId.isEmpty()) {
			return Optional.empty();
		}
		UUID uuid = byDiscord.remove(discordId);
		if (uuid == null) {
			return Optional.empty();
		}
		LinkRecord removed = byUuid.remove(uuid);
		dataStore.delete(DataStore.playerKey(PREFIX, uuid));
		return Optional.ofNullable(removed);
	}
}
