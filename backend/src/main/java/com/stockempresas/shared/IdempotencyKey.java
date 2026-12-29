package com.stockempresas.shared;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;

/**
 * The key that the screen sends to not do an operation twice, with a hash of what was asked. The
 * same key with another hash is not a repetition: it is a mistake.
 */
public record IdempotencyKey(UUID value, String hash) {

	public static final String HEADER = "Idempotency-Key";

	/** The content is everything that makes two operations different, always in the same order. */
	public static IdempotencyKey of(String header, Object... content) {
		return new IdempotencyKey(parse(header), hash(content));
	}

	/** For a key that was already used: the first operation is the answer only if it asked for the same. */
	public void requireSameContent(String firstHash) {
		if (!hash.equals(firstHash)) {
			throw new BusinessException(ErrorCode.KEY_REUSED);
		}
	}

	// UUID.fromString also takes texts such as "1-1-1-1-1".
	private static UUID parse(String header) {
		try {
			UUID value = UUID.fromString(header);
			if (value.toString().equalsIgnoreCase(header)) {
				return value;
			}
		}
		catch (IllegalArgumentException ex) {
			// It is answered below, together with the other wrong texts.
		}
		throw new InvalidFieldException(HEADER, "El valor no es válido.");
	}

	/** Each part carries its length, so "ab" and "c" is not the same as "a" and "bc". */
	private static String hash(Object... content) {
		StringBuilder text = new StringBuilder();
		for (Object part : content) {
			text.append(part == null ? "-" : part.toString().length() + ":" + part);
		}
		try {
			byte[] hash = MessageDigest.getInstance("SHA-256").digest(text.toString().getBytes(StandardCharsets.UTF_8));
			return HexFormat.of().formatHex(hash);
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException("Every Java has SHA-256", ex);
		}
	}

}
