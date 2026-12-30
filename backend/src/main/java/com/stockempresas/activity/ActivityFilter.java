package com.stockempresas.activity;

import java.time.Duration;
import java.time.Instant;

import com.stockempresas.shared.InvalidFieldException;

/** What the list is filtered by. A null or empty value does not filter; without dates, the last seven days. */
record ActivityFilter(Long userId, ActivityType type, Instant from, Instant to) {

	private static final Duration SHOWN = Duration.ofDays(7);

	/** With one hour more, for when the clocks change in between. */
	private static final Duration LONGEST = Duration.ofDays(90).plusHours(1);

	/** Far beyond any use, and inside what the database can keep. */
	private static final Instant LATEST = Instant.parse("9999-12-31T23:59:59Z");

	/** The same filter with both dates, and checked. */
	ActivityFilter at(Instant now) {
		Instant until = to == null ? now : checked(to, "to");
		Instant since = from == null ? until.minus(SHOWN) : checked(from, "from");
		if (since.isAfter(until)) {
			throw new InvalidFieldException("from", "No puede ser posterior a la fecha final.");
		}
		if (Duration.between(since, until).compareTo(LONGEST) > 0) {
			throw new InvalidFieldException("from", "Elegí como mucho 90 días.");
		}
		return new ActivityFilter(userId, type, since, until);
	}

	private static Instant checked(Instant date, String field) {
		if (date.isBefore(Instant.EPOCH) || date.isAfter(LATEST)) {
			throw new InvalidFieldException(field, "El valor no es válido.");
		}
		return date;
	}

}
