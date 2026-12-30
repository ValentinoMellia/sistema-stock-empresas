package com.stockempresas.account;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;

import org.springframework.stereotype.Component;

import com.stockempresas.shared.TooManyRequestsException;

/**
 * How often someone can ask for a mail to one address: once per minute and five times per hour. The key is the
 * address, the company and the address when each company has its own limit, or the person for the code of the
 * sign in. A forgotten password uses the address with a prefix, so its key is not the one of the registration.
 *
 * <p>Each code has its own attempts, so without this it could be guessed by asking for many. It never looks at the
 * accounts, so a refusal by address tells nothing about them. The one of the sign in does tell that the password was
 * right, but only whoever wrote it gets there. The methods are synchronized: of two requests at once, the second one
 * already sees the first.
 */
@Component
class MailRequestLimit {

	private static final Duration PAUSE = Duration.ofMinutes(1);

	private static final Duration PERIOD = Duration.ofHours(1);

	private static final int PER_PERIOD = 5;

	private static final Duration CLEANING_PAUSE = Duration.ofMinutes(1);

	/** The requests of the last hour, the oldest one first. */
	private final Map<String, Deque<Instant>> requests = new HashMap<>();

	private final Clock clock;

	private Instant nextCleaning = Instant.MIN;

	MailRequestLimit(Clock clock) {
		this.clock = clock;
	}

	/** Counts the request, or refuses it without counting it. The result is for giving it back. */
	synchronized Instant take(String key) {
		Instant now = clock.instant();
		forgetOldRequests(now);
		Deque<Instant> previous = requests.computeIfAbsent(key, unknown -> new ArrayDeque<>());
		removeExpired(previous, now);
		if (!previous.isEmpty()) {
			Instant next = previous.getLast().plus(PAUSE);
			if (previous.size() == PER_PERIOD) {
				Instant firstPlace = previous.getFirst().plus(PERIOD);
				next = firstPlace.isAfter(next) ? firstPlace : next;
			}
			if (now.isBefore(next)) {
				throw new TooManyRequestsException(Duration.between(now, next));
			}
		}
		previous.addLast(now);
		return now;
	}

	/** For a request that sent no mail. */
	synchronized void giveBack(String key, Instant taken) {
		Deque<Instant> previous = requests.get(key);
		if (previous != null) {
			previous.remove(taken);
		}
	}

	/** As if nobody had asked for one. */
	synchronized void forget(String key) {
		requests.remove(key);
	}

	/** The key of the codes of the sign in. */
	static String signInOf(Long userId) {
		return "sign-in:" + userId;
	}

	/**
	 * Of every key: nobody comes back for most of them, and the map would only grow. Once a minute at
	 * most, because everybody else waits while it goes through the whole map.
	 */
	private void forgetOldRequests(Instant now) {
		if (now.isBefore(nextCleaning)) {
			return;
		}
		nextCleaning = now.plus(CLEANING_PAUSE);
		requests.values().removeIf(previous -> {
			removeExpired(previous, now);
			return previous.isEmpty();
		});
	}

	private static void removeExpired(Deque<Instant> previous, Instant now) {
		previous.removeIf(request -> !now.isBefore(request.plus(PERIOD)));
	}

}
