package com.mejta.mejtacorpse.data;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

import com.mejta.mejtacore.api.storage.DataStore;

/** Durable queue of restore deliveries for players who were offline when staff restored a backup. */
public final class RestoreQueue {
	static final String FOLDER = "restores";

	private final DataStore store;

	public RestoreQueue(DataStore store) {
		this.store = store;
	}

	public static String folder(UUID owner) {
		return DataStore.playerKey(FOLDER, owner);
	}

	public static String key(PendingRestore restore) {
		return folder(restore.owner()) + "/" + String.format(Locale.ROOT, "%013d", Math.max(0, restore.createdMillis())) + "-" + restore.id();
	}

	public void saveNow(PendingRestore restore) throws IOException {
		store.writeNow(key(restore), restore.toJson());
	}

	public Optional<PendingRestore> find(UUID owner, String id) {
		String suffix = "-" + id;
		for (String key : store.keys(folder(owner))) {
			if (key.endsWith(suffix)) {
				Optional<PendingRestore> found = read(key);
				if (found.isPresent()) {
					return found;
				}
			}
		}
		return Optional.empty();
	}

	public List<PendingRestore> ofOwner(UUID owner) {
		List<String> keys = new ArrayList<>(store.keys(folder(owner)));
		List<PendingRestore> out = new ArrayList<>();
		for (String key : keys) {
			read(key).ifPresent(out::add);
		}
		return out;
	}

	private Optional<PendingRestore> read(String key) {
		return store.read(key).flatMap(PendingRestore::fromJson);
	}

	public void delete(PendingRestore restore) {
		store.delete(key(restore));
	}
}
