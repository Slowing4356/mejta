package com.mejta.mejtadiscord.sync;

import java.security.SecureRandom;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.LongSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Generates short-lived 6-character alphanumeric link codes ({@code /link}) and completes or removes
 * Discord &lt;-&gt; Minecraft account links via {@link LinkStore}. Thread-safe.
 */
public final class LinkManager {
	public static final int CODE_LENGTH = 6;
	public static final long CODE_TTL_MS = 10L * 60L * 1000L; // 10 minutes
	/** Unambiguous uppercase alphanumeric alphabet (no 0/O, 1/I). */
	private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
	private static final Pattern CHAT_LINK_CMD = Pattern.compile("^!link\\s+([A-Za-z0-9]{4,16})\\s*$", Pattern.CASE_INSENSITIVE);

	public record PendingCode(String code, UUID mcUuid, String mcName, long expiresAtMillis) {
	}

	public record LinkResult(boolean success, String message, LinkStore.LinkRecord record) {
		public static LinkResult ok(LinkStore.LinkRecord record) {
			return new LinkResult(true, "Linked Discord account to Minecraft player " + record.mcName() + ".", record);
		}

		public static LinkResult fail(String message) {
			return new LinkResult(false, message, null);
		}
	}

	private final LinkStore store;
	private final LongSupplier clock;
	private final SecureRandom random = new SecureRandom();
	private final Map<String, PendingCode> pendingByCode = new HashMap<>();
	private final Map<UUID, String> codeByUuid = new HashMap<>();

	public LinkManager(LinkStore store) {
		this(store, System::currentTimeMillis);
	}

	public LinkManager(LinkStore store, LongSupplier clockMillis) {
		this.store = Objects.requireNonNull(store, "store");
		this.clock = Objects.requireNonNull(clockMillis, "clockMillis");
	}

	public LinkStore store() {
		return store;
	}

	/**
	 * Generates a 6-character alphanumeric link code valid for 10 minutes. Any previous pending code
	 * for the same player is replaced.
	 */
	public synchronized String generateCode(UUID mcUuid, String mcName) {
		Objects.requireNonNull(mcUuid, "mcUuid");
		long now = clock.getAsLong();
		purgeExpired(now);
		String previous = codeByUuid.remove(mcUuid);
		if (previous != null) {
			pendingByCode.remove(previous);
		}
		String code;
		do {
			code = randomCode();
		} while (pendingByCode.containsKey(code));
		PendingCode pending = new PendingCode(code, mcUuid, mcName == null ? "" : mcName, now + CODE_TTL_MS);
		pendingByCode.put(code, pending);
		codeByUuid.put(mcUuid, code);
		return code;
	}

	/**
	 * Completes linking using a code sent from Discord ({@code !link <CODE>} or {@code /link <CODE>}).
	 */
	public synchronized LinkResult completeLink(String rawCode, String discordId, String discordName) {
		if (rawCode == null || rawCode.isBlank()) {
			return LinkResult.fail("Please provide your 6-character link code from /link in Minecraft.");
		}
		if (discordId == null || discordId.isBlank()) {
			return LinkResult.fail("Could not determine your Discord user ID.");
		}
		long now = clock.getAsLong();
		purgeExpired(now);
		String normalized = rawCode.strip().toUpperCase(Locale.ROOT);
		PendingCode pending = pendingByCode.get(normalized);
		if (pending == null) {
			return LinkResult.fail("Invalid or expired link code. Run /link in Minecraft to get a new code.");
		}
		Optional<LinkStore.LinkRecord> existingDiscord = store.byDiscord(discordId);
		if (existingDiscord.isPresent() && !existingDiscord.get().mcUuid().equals(pending.mcUuid())) {
			return LinkResult.fail("Your Discord account is already linked to " + existingDiscord.get().mcName()
					+ ". Use /unlink in Minecraft first.");
		}
		pendingByCode.remove(normalized);
		codeByUuid.remove(pending.mcUuid());
		LinkStore.LinkRecord record = new LinkStore.LinkRecord(pending.mcUuid(), pending.mcName(), discordId,
				discordName == null ? "" : discordName, now, "");
		store.put(record);
		return LinkResult.ok(record);
	}

	/** Unlinks a Minecraft player, returning the removed record if they were linked. */
	public synchronized Optional<LinkStore.LinkRecord> unlink(UUID mcUuid) {
		String pending = codeByUuid.remove(mcUuid);
		if (pending != null) {
			pendingByCode.remove(pending);
		}
		return store.removeByMc(mcUuid);
	}

	public boolean isLinked(UUID mcUuid) {
		return store.byMc(mcUuid).isPresent();
	}

	public Optional<LinkStore.LinkRecord> getLink(UUID mcUuid) {
		return store.byMc(mcUuid);
	}

	public Optional<LinkStore.LinkRecord> getLinkByDiscord(String discordId) {
		return store.byDiscord(discordId);
	}

	/** Extracts the code from a Discord chat message like {@code "!link ABC123"}. */
	public static Optional<String> extractChatLinkCode(String content) {
		if (content == null || content.isBlank()) {
			return Optional.empty();
		}
		Matcher m = CHAT_LINK_CMD.matcher(content.strip());
		return m.matches() ? Optional.of(m.group(1).toUpperCase(Locale.ROOT)) : Optional.empty();
	}

	private void purgeExpired(long now) {
		for (Iterator<Map.Entry<String, PendingCode>> it = pendingByCode.entrySet().iterator(); it.hasNext();) {
			Map.Entry<String, PendingCode> entry = it.next();
			if (entry.getValue().expiresAtMillis() <= now) {
				codeByUuid.remove(entry.getValue().mcUuid());
				it.remove();
			}
		}
	}

	private String randomCode() {
		StringBuilder sb = new StringBuilder(CODE_LENGTH);
		for (int i = 0; i < CODE_LENGTH; i++) {
			sb.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
		}
		return sb.toString();
	}
}
