package com.stockempresas.mail;

import com.stockempresas.shared.BusinessException;
import com.stockempresas.shared.ErrorCode;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.core.IntervalFunction;
import io.github.resilience4j.retry.Retry;
import io.github.resilience4j.retry.RetryConfig;
import jakarta.mail.MessagingException;
import org.eclipse.angus.mail.smtp.SMTPAddressFailedException;
import org.eclipse.angus.mail.smtp.SMTPSendFailedException;
import org.eclipse.angus.mail.smtp.SMTPSenderFailedException;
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
 *
 * <p>When the server takes a mail but answers too late, it is sent again: better a repeated mail than a lost one.
 */
class ResilientMailer implements Mailer {

	private static final Logger log = LoggerFactory.getLogger(ResilientMailer.class);

	private static final int NONE = -1;

	private static final int SERVICE_CLOSING = 421;

	private final Mailer delegate;
	private final Retry retry;

	private final CircuitBreaker breaker;

	ResilientMailer(Mailer delegate, MailerProperties properties) {
		this.delegate = delegate;
		this.retry = Retry.of("mail", RetryConfig.custom()
			.maxAttempts(properties.maxAttempts())
			.intervalFunction(
					IntervalFunction.ofExponentialRandomBackoff(properties.firstWait(), 2, properties.jitter()))
			.retryOnException(ex -> ex instanceof MailException && !isPermanent(ex))
			.build());
		this.breaker = CircuitBreaker.of("mail", CircuitBreakerConfig.custom()
			.slidingWindowSize(properties.windowSize())
			// By default it waits for 100 calls before judging.
			.minimumNumberOfCalls(properties.windowSize())
			.failureRateThreshold(properties.failureRate())
			.waitDurationInOpenState(properties.openWait())
			.permittedNumberOfCallsInHalfOpenState(properties.halfOpenCalls())
			// If they counted, made up addresses would cut the mail for everybody.
			.ignoreException(ResilientMailer::isAboutTheRecipient)
			.build());
	}

	@Override
	public void send(String recipient, String subject, String text) {
		try {
			retry.executeRunnable(() -> breaker.executeRunnable(() -> delegate.send(recipient, subject, text)));
		}
		catch (RuntimeException ex) {
			int code = firstAnswer(ex).code();
			log.warn("Mail not sent. failure={}{}", kindOf(ex), code == NONE ? "" : " code=" + code);
			throw new BusinessException(ErrorCode.MAIL_UNAVAILABLE);
		}
	}

	/**
	 * The address is the problem, not the service. 421 is the exception: it answers a recipient, but
	 * says that the server is closing. A connection cut off at the recipient looks like a refusal
	 * without a code, and that is a failure of the service.
	 */
	private static boolean isAboutTheRecipient(Throwable ex) {
		SmtpAnswer answer = firstAnswer(ex);
		return ex instanceof MailParseException
				|| (answer.toTheRecipient() && answer.code() != NONE && answer.code() != SERVICE_CLOSING);
	}

	/** Sending it again would fail the same way. A 4xx refusal can pass later. */
	private static boolean isPermanent(Throwable ex) {
		SmtpAnswer answer = firstAnswer(ex);
		return ex instanceof MailParseException || (answer.toTheRecipient() && answer.code() >= 500);
	}

	// The first answer of the server in the chain of the failure.
	private static SmtpAnswer firstAnswer(Throwable ex) {
		for (Throwable cause = firstFailure(ex); cause instanceof MessagingException chained;
				cause = chained.getNextException()) {
			switch (chained) {
				case SMTPAddressFailedException refused -> {
					return new SmtpAnswer(refused.getReturnCode(), true);
				}
				case SMTPSenderFailedException refused -> {
					return new SmtpAnswer(refused.getReturnCode(), false);
				}
				case SMTPSendFailedException refused -> {
					return new SmtpAnswer(refused.getReturnCode(), false);
				}
				default -> {
				}
			}
		}
		return new SmtpAnswer(NONE, false);
	}

	// Spring puts what happened to each message inside its own exception.
	private static Throwable firstFailure(Throwable ex) {
		return ex instanceof MailSendException failed && failed.getMessageExceptions().length > 0
				? failed.getMessageExceptions()[0] : ex;
	}

	// Only the class name: the messages can carry the address.
	private static String kindOf(RuntimeException ex) {
		return NestedExceptionUtils.getMostSpecificCause(firstFailure(ex)).getClass().getSimpleName();
	}

	/** What the server answered, NONE if it gave no code, and whether it was about the recipient. */
	private record SmtpAnswer(int code, boolean toTheRecipient) {
	}

}
