package com.stockempresas.account;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;

import org.springframework.stereotype.Component;

/**
 * Makes an email without an account wait as one that has it. Otherwise the first 429 would tell who has an account.
 * The email comes as SignInRequest leaves it, the same one that is searched.
 *
 * <p>It is only in memory, and it protects no password: forgetting an email lets nobody in. That is why, when it is
 * full, it can forget the one that failed longest ago. Refusing the new ones instead would make all of them stand
 * out. The methods are synchronized: of two failures at once, the second one already sees the first.
 *
 * <p>What can still tell them apart, always after several failures of the same email:
 * <ul>
 * <li>Starting the server again forgets these emails, and not the failures of the accounts.
 * <li>So does a month without failures, or that many other emails.
 * <li>An account starts again when its owner signs in or changes a forgotten password.
 * <li>If the email registers while it waits, its account starts without failures.
 * <li>The failure of an account is saved in the database, which takes a little longer.
 * </ul>
 */
@Component
class UnknownEmailLockout {

	static final int MOST_EMAILS = 20_000;

	/** An account never forgets by itself, so this is long. */
	private static final Duration MEMORY = Duration.ofDays(30);

	/** The one that failed longest ago goes first. */
	private final LinkedHashMap<String, Remembered> emails = new LinkedHashMap<>();

	private final Clock clock;

	private final LockoutProperties lockout;

	UnknownEmailLockout(Clock clock, LockoutProperties lockout) {
		this.clock = clock;
		this.lockout = lockout;
	}

	/** How long it still has to wait, or zero. */
	synchronized Duration waitOf(String email) {
		return failuresOf(email).waitAt(clock.instant());
	}

	/** Counts it and answers zero. If a wait began meanwhile, answers what is left of it and counts nothing. */
	synchronized Duration recordFailure(String email) {
		Instant now = clock.instant();
		forgetOldOnes(now);
		FailedAttempts previous = failuresOf(email);
		Duration wait = previous.waitAt(now);
		if (wait.isZero()) {
			// Taken out first, so that it goes to the end.
			emails.remove(email);
			if (emails.size() == MOST_EMAILS) {
				emails.pollFirstEntry();
			}
			emails.put(email, new Remembered(previous.oneMore(now, lockout), now));
		}
		return wait;
	}

	private FailedAttempts failuresOf(String email) {
		Remembered remembered = emails.get(email);
		return remembered == null ? FailedAttempts.NONE : remembered.failures();
	}

	private void forgetOldOnes(Instant now) {
		while (!emails.isEmpty() && !now.isBefore(emails.firstEntry().getValue().lastFailure().plus(MEMORY))) {
			emails.pollFirstEntry();
		}
	}

	private record Remembered(FailedAttempts failures, Instant lastFailure) {
	}

}
