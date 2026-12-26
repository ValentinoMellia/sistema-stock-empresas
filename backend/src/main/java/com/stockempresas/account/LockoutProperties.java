package com.stockempresas.account;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("app.lockout")
record LockoutProperties(@DefaultValue("5") int failuresAllowed, @DefaultValue("1m") Duration firstWait,
		@DefaultValue("15m") Duration longestWait) {

	/** Nothing before the limit; from there the wait doubles with each failure, up to the longest one. */
	Duration waitAfter(int failures) {
		if (failures < failuresAllowed) {
			return Duration.ZERO;
		}
		Duration wait = firstWait;
		for (int i = failuresAllowed; i < failures && wait.compareTo(longestWait) < 0; i++) {
			wait = wait.multipliedBy(2);
		}
		return wait.compareTo(longestWait) < 0 ? wait : longestWait;
	}

}
