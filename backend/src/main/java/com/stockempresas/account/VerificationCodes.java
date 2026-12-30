package com.stockempresas.account;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

import org.springframework.stereotype.Component;

/**
 * One code of six digits per person and purpose, for one use. They live in memory: after a restart people ask for
 * another one. The methods are synchronized, so two requests cannot use the same code.
 */
@Component
class VerificationCodes {

	static final Duration LIFETIME = Duration.ofMinutes(5);

	private static final int ATTEMPTS = 5;

	private final SecureRandom random = new SecureRandom();

	private final Map<Key, IssuedCode> codes = new HashMap<>();

	private final Clock clock;

	VerificationCodes(Clock clock) {
		this.clock = clock;
	}

	/** Replaces the previous code of the person for the same purpose. */
	synchronized String create(Purpose purpose, Long userId) {
		Instant now = clock.instant();
		// Nobody comes back for most of the expired ones: without this the map would only grow.
		codes.values().removeIf(code -> code.expiredAt(now));
		String code = String.format(Locale.ROOT, "%06d", random.nextInt(1_000_000));
		codes.put(new Key(purpose, userId), new IssuedCode(hash(code), now.plus(LIFETIME), 0));
		return code;
	}

	/** True only once, for the right code in time. A wrong one spends an attempt. */
	synchronized boolean use(Purpose purpose, Long userId, String code) {
		IssuedCode issued = codes.get(new Key(purpose, userId));
		if (issued == null || issued.expiredAt(clock.instant())) {
			return false;
		}
		if (!MessageDigest.isEqual(issued.hash(), hash(code))) {
			spendAttempt(purpose, userId);
			return false;
		}
		codes.remove(new Key(purpose, userId));
		return true;
	}

	/** After the last attempt the code is gone, also for its owner. */
	synchronized void spendAttempt(Purpose purpose, Long userId) {
		codes.computeIfPresent(new Key(purpose, userId),
				(key, code) -> code.failures() + 1 == ATTEMPTS ? null : code.withOneMoreFailure());
	}

	private static byte[] hash(String code) {
		try {
			return MessageDigest.getInstance("SHA-256").digest(code.getBytes(StandardCharsets.UTF_8));
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException(ex);
		}
	}

	/** A code works only for what it was asked for: confirming the email does not serve to sign in. */
	enum Purpose {

		CONFIRM_EMAIL, SIGN_IN, RESET_PASSWORD

	}

	private record Key(Purpose purpose, Long userId) {
	}

	private record IssuedCode(byte[] hash, Instant expiresAt, int failures) {

		boolean expiredAt(Instant now) {
			return !now.isBefore(expiresAt);
		}

		IssuedCode withOneMoreFailure() {
			return new IssuedCode(hash, expiresAt, failures + 1);
		}

	}

}
