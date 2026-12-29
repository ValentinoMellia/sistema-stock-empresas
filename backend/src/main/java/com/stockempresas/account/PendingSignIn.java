package com.stockempresas.account;

import java.time.Instant;

/**
 * Who wrote the right password and still has to write the code, and until when. The session keeps only this
 * between the two steps: Spring Security does not look at it, so it opens nothing.
 */
record PendingSignIn(Long userId, Instant expiresAt) {

	boolean waitsAt(Instant now) {
		return now.isBefore(expiresAt);
	}

}
