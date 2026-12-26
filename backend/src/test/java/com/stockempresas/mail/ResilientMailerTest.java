package com.stockempresas.mail;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.time.Duration;
import java.util.function.Consumer;

import com.stockempresas.shared.BusinessException;
import com.stockempresas.shared.ErrorCode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.slf4j.LoggerFactory;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

@ExtendWith(OutputCaptureExtension.class)
class ResilientMailerTest {

	private static final String RECIPIENT = "kiosco@prueba.example";

	private static final String SUBJECT = "Confirmation of your account";

	private static final String TEXT = "Your code is 481920";

	private static final String PASSWORD = "smtp-secret-password";

	private FakeSmtpServer server;

	@BeforeEach
	void startServer() throws IOException {
		server = new FakeSmtpServer();
	}

	@AfterEach
	void stopServer() throws IOException {
		server.close();
	}

	@Test
	void sendsAtTheThirdAttemptAfterTwoFailures() {
		server.drop(2);

		withMailer(mailer -> {
			long start = System.nanoTime();

			send(mailer, RECIPIENT);

			// Waits of 200 and 400 ms, each one up to half shorter or longer.
			assertThat(Duration.ofNanos(System.nanoTime() - start)).isGreaterThanOrEqualTo(Duration.ofMillis(300));
		});
		assertThat(server.connections()).isEqualTo(3);
		assertThat(server.delivered()).isEqualTo(1);
	}

	@Test
	void givesUpAfterThreeFailures() {
		server.drop(3);

		withMailer(mailer -> assertUnavailable(mailer, RECIPIENT));

		assertThat(server.connections()).isEqualTo(3);
		assertThat(server.delivered()).isZero();
	}

	@Test
	void doesNotRetryARejectedRecipient() {
		server.rejectRecipients();

		withMailer(mailer -> assertUnavailable(mailer, RECIPIENT));

		assertThat(server.connections()).isEqualTo(1);
	}

	@Test
	void retriesARecipientRefusedForNow() {
		server.answer("RCPT", "450 4.2.0 try later");

		withMailer(mailer -> assertUnavailable(mailer, RECIPIENT));

		assertThat(server.connections()).isEqualTo(3);
	}

	@Test
	void doesNotRetryAFullMailboxAnsweredAsPermanent() {
		server.answer("RCPT", "552 5.2.2 mailbox full");

		withMailer(mailer -> assertUnavailable(mailer, RECIPIENT));

		assertThat(server.connections()).isEqualTo(1);
	}

	@Test
	void doesNotRetryAnAddressThatIsNotValid() {
		withMailer(mailer -> assertUnavailable(mailer, "without-a-domain"));

		assertThat(server.connections()).isZero();
	}

	@Test
	void logsTheKindOfFailureAndNeverTheMailOrThePassword(CapturedOutput output) {
		server.rejectRecipients();
		withMailer(mailer -> logAsTheApiDoes(mailer, RECIPIENT));
		server.drop(3);
		withMailer(mailer -> logAsTheApiDoes(mailer, RECIPIENT));
		withMailer(mailer -> logAsTheApiDoes(mailer, "without-a-domain"));

		assertThat(output).contains("Mail not sent. failure=SMTPAddressFailedException",
				"Mail not sent. failure=AddressException");
		assertThat(output).doesNotContain(RECIPIENT, "without-a-domain", SUBJECT, TEXT, "481920", PASSWORD);
	}

	private void withMailer(Consumer<Mailer> test) {
		Mailers.against(server.port())
			.withPropertyValues("spring.mail.username=stock", "spring.mail.password=" + PASSWORD)
			.run(context -> test.accept(context.getBean(Mailer.class)));
	}

	private static void send(Mailer mailer, String recipient) {
		mailer.send(recipient, SUBJECT, TEXT);
	}

	private static void assertUnavailable(Mailer mailer, String recipient) {
		// Without a cause: the mail exceptions carry the address in their messages.
		assertThatThrownBy(() -> send(mailer, recipient))
			.isInstanceOfSatisfying(BusinessException.class,
					ex -> assertThat(ex.code()).isEqualTo(ErrorCode.MAIL_UNAVAILABLE))
			.hasNoCause();
	}

	// ApiExceptionHandler writes the whole exception when the status is 5xx.
	private static void logAsTheApiDoes(Mailer mailer, String recipient) {
		try {
			send(mailer, recipient);
		}
		catch (RuntimeException ex) {
			LoggerFactory.getLogger(ResilientMailerTest.class).error("Request failed", ex);
		}
	}

}
