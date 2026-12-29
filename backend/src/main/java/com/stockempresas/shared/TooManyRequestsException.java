package com.stockempresas.shared;

import java.time.Duration;

/** The person has to wait. The answer carries the wait in the Retry-After header. */
public class TooManyRequestsException extends BusinessException {

	private final Duration wait;

	public TooManyRequestsException(Duration wait) {
		super(ErrorCode.TOO_MANY_REQUESTS);
		this.wait = wait;
	}

	/** Rounded up: a zero would invite to retry too early. */
	long retryAfterSeconds() {
		return wait.plusSeconds(1).minusNanos(1).toSeconds();
	}

}
