package com.stockempresas.mail;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** The server, the credentials and the time limits are in spring.mail. */
@ConfigurationProperties("app.mail")
record MailerProperties(String from, @DefaultValue("false") boolean startTls,
		@DefaultValue("3") int maxAttempts, @DefaultValue("200ms") Duration firstWait,
		@DefaultValue("0.5") double jitter, @DefaultValue("10") int windowSize,
		@DefaultValue("50") float failureRate, @DefaultValue("30s") Duration openWait,
		@DefaultValue("3") int halfOpenCalls) {
}
