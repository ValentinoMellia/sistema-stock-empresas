package com.stockempresas.mail;

import java.util.Arrays;

import com.stockempresas.shared.BusinessException;
import com.stockempresas.shared.ErrorCode;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.core.IntervalFunction;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;
import jakarta.mail.SendFailedException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.mail.MailException;
import org.springframework.mail.MailParseException;
import org.springframework.mail.MailSendException;

/**
 * Retries the failures of the mail server, stops calling it for a while when too many calls fail,
 * and answers every failure with the same error. The original exception stays here: its message
 * can carry the address, and the API logs what it gets.
 *
 * <p>The retry goes around the circuit breaker, so every attempt counts as a call. With the
 * circuit open there is nothing to retry: its exception is not a mail one.
 */
class ResilientMailer implements Mailer {

	private static final Logger log = LoggerFactory.getLogger(ResilientMailer.class);

	private final Mailer delegate;
	private final Retry retry;

	private final CircuitBreaker breaker;

	ResilientMailer(Mailer delegate, MailerProperties properties) {
		this.delegate = delegate;
		this.retry = Retry.of("mail", RetryConfig.custom()
			.maxAttempts(properties.maxAttempts())
			.intervalFunction(
					IntervalFunction.ofExponentialRandomBackoff(properties.firstWait(), 2, properties.jitter()))
			.retryOnException(ex -> ex instanceof MailException && !isRejected(ex))
			.build());
		this.breaker = CircuitBreaker.of("mail", CircuitBreakerConfig.custom()
			.slidingWindowSize(properties.windowSize())
			// By default it waits for 100 calls before judging.
			.minimumNumberOfCalls(properties.windowSize())
			.failureRateThreshold(properties.failureRate())
			.waitDurationInOpenState(properties.openWait())
			.permittedNumberOfCallsInHalfOpenState(properties.halfOpenCalls())
			// If they counted, made up addresses would cut the mail for everybody.
			.ignoreException(ResilientMailer::isRejected)
			.build());
	}

	@Override
	public void send(String recipient, String subject, String text) {
		try {
			retry.executeRunnable(() -> breaker.executeRunnable(() -> delegate.send(recipient, subject, text)));
		}
		catch (RuntimeException ex) {
			log.warn("Mail not sent. failure={}", kindOf(ex));
			throw new BusinessException(ErrorCode.MAIL_UNAVAILABLE);
		}
	}

	/** The address is wrong, not the service: sending it again would fail the same way. */
	private static boolean isRejected(Throwable ex) {
		if (ex instanceof MailSendException failed) {
			return Arrays.stream(failed.getMessageExceptions())
				.anyMatch(cause -> cause instanceof SendFailedException refused && refused.getInvalidAddresses() != null
						&& refused.getInvalidAddresses().length > 0);
		}
		return ex instanceof MailParseException;
	}

	// Only the class name: the messages can carry the address.
	private static String kindOf(RuntimeException ex) {
		Throwable failure = ex;
		if (ex instanceof MailSendException failed && failed.getMessageExceptions().length > 0) {
			failure = failed.getMessageExceptions()[0];
		}
		return NestedExceptionUtils.getMostSpecificCause(failure).getClass().getSimpleName();
	}

}
