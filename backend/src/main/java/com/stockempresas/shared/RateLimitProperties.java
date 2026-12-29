package com.stockempresas.shared;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * How many requests fit in a window. The one per person counts everything of whoever signed in; the others count
 * by address the operations open to anyone. The numbers are in application.properties.
 */
@ConfigurationProperties("app.rate-limit")
record RateLimitProperties(Limit perPerson, Limit signIn, Limit registration, Limit codes) {

	record Limit(int requests, Duration window) {
	}

}
