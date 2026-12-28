package com.stockempresas.shared;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import com.stockempresas.shared.RateLimitProperties.Limit;

/**
 * Fixed windows in memory: the window of a key starts with its first request and allows a number of them. A
 * refused request is not counted, so it does not stretch the wait. Synchronized: of two requests at once, the
 * second one already sees the first.
 */
class RateLimitCounter {

	private static final Duration CLEANING_PAUSE = Duration.ofMinutes(1);

	private final Map<String, Window> windows = new HashMap<>();

	private final Clock clock;

	private Instant nextCleaning = Instant.MIN;

	RateLimitCounter(Clock clock) {
		this.clock = clock;
	}

	/** Counts the request, or says how long to wait. Empty when it can go on. */
	synchronized Optional<Refusal> take(String key, Limit limit) {
		Instant now = clock.instant();
		forgetExpiredWindows(now);
		Window window = windows.get(key);
		if (window == null || window.hasEnded(now)) {
			window = new Window(now.plus(limit.window()));
			windows.put(key, window);
		}
		if (window.requests < limit.requests()) {
			window.requests++;
			return Optional.empty();
		}
		boolean first = !window.refused;
		window.refused = true;
		return Optional.of(new Refusal(Duration.between(now, window.end), first));
	}

	/**
	 * Of every key: nobody comes back for most of them, and the map would only grow. Once a minute at most,
	 * because everybody else waits while it goes through the whole map.
	 */
	private void forgetExpiredWindows(Instant now) {
		if (now.isBefore(nextCleaning)) {
			return;
		}
		nextCleaning = now.plus(CLEANING_PAUSE);
		windows.values().removeIf(window -> window.hasEnded(now));
	}

	/** "first" is true only once per window, so the log does not get a line for every refused request. */
	record Refusal(Duration retryIn, boolean first) {
	}

	private static final class Window {

		private final Instant end;

		private int requests;

		private boolean refused;

		private Window(Instant end) {
			this.end = end;
		}

		private boolean hasEnded(Instant now) {
			return !now.isBefore(end);
		}

	}

}
