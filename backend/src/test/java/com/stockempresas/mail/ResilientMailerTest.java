package com.stockempresas.mail;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.function.Consumer;

import com.stockempresas.shared.BusinessException;
import com.stockempresas.shared.ErrorCode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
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

	// The server took the mail, but its answer came after the 2 seconds of mail.smtp.timeout. Nobody can tell that
	// from a lost mail, and a repeated one is better than none.
	@ParameterizedTest
	@CsvSource({ "500, 1", "2500, 2" })
	void sendsTheMailAgainWhenTheAcceptanceArrivesTooLate(int milliseconds, int copies) {
		server.delayNextAcceptance(Duration.ofMillis(milliseconds));

		withMailer(mailer -> send(mailer, RECIPIENT));

		assertThat(server.connections()).isEqualTo(copies);
		assertThat(server.delivered()).isEqualTo(copies);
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

	// Each of these would reach somebody else, several people or nobody.
	@ParameterizedTest
	@NullSource
	@ValueSource(strings = { "\u0161dmin@x.example", "user@\u0165ienda.example", "a\u010d\u010ab@x.example",
			"g:a@x.example,b@y.example;", "a@x.example,b@y.example", "a@x.example;b@y.example",
			"Banco <a@x.example>", "<a@x.example>", "a@x.example(comment)", "a@x.example (comment)",
			"\"a\"@x.example", "a\\b@x.example", "a b@x.example", " a@x.example", "a\tb@x.example",
			"a\u0000b@x.example", "a\u007f@x.example", "a@x.example\r\n", "" })
	void refusesWhatIsNotOnePlainAddressAndDoesNotCountIt(String recipient) {
		assertRefusedWithoutCounting(recipient);
	}

	@Test
	void takesAnAddressOfUpTo254Characters() {
		String longest = "a".repeat(244) + "@x.example";

		withMailer(mailer -> send(mailer, longest));

		assertThat(server.received()).contains("RCPT TO:<" + longest + ">");
		assertRefusedWithoutCounting("a" + longest);
	}

	// More times than the window of the circuit: the good mail after them proves it stayed closed.
	private void assertRefusedWithoutCounting(String recipient) {
		int before = server.connections();

		withMailer(mailer -> {
			for (int i = 0; i < 12; i++) {
				assertUnavailable(mailer, recipient);
			}
			assertThat(server.connections()).isEqualTo(before);

			send(mailer, RECIPIENT);
		});

		assertThat(server.connections()).isEqualTo(before + 1);
	}

	// Angus only understands "true": each of these has to mean the same.
	@ParameterizedTest
	@ValueSource(strings = { "true", "yes", "1", "on" })
	void doesNotSendThePasswordWithoutEncryptionWhenStartTlsIsOn(String on) {
		// It offers to sign in, but not to encrypt the connection.
		server.answer("EHLO", "250-fake\r\n250 AUTH PLAIN");

		withMailer(mailer -> assertUnavailable(mailer, RECIPIENT), "MAIL_STARTTLS=" + on);

		assertThat(server.received()).isNotEmpty().noneMatch(line -> line.startsWith("AUTH"));
		assertThat(server.delivered()).isZero();
	}

	@Test
	void keepsTheStandardSpringSwitchWhenMailStartTlsIsNotSet() {
		server.answer("EHLO", "250-fake\r\n250 AUTH PLAIN");

		withMailer(mailer -> assertUnavailable(mailer, RECIPIENT),
				"spring.mail.properties.mail.smtp.starttls.enable=true",
				"spring.mail.properties.mail.smtp.starttls.required=true");

		assertThat(server.received()).isNotEmpty().noneMatch(line -> line.startsWith("AUTH"));
		assertThat(server.delivered()).isZero();
	}

	@ParameterizedTest
	@ValueSource(strings = { "", " ", "maybe" })
	void doesNotStartWithAStartTlsValueThatIsNeitherYesNorNo(String value) {
		Mailers.against(server.port())
			.withPropertyValues("MAIL_STARTTLS=" + value)
			.run(context -> assertThat(context.getStartupFailure()).hasStackTraceContaining("app.mail.start-tls"));
	}

	@Test
	void doesNotAskForEncryptionOnYourOwnMachine() {
		server.answer("EHLO", "250-fake\r\n250 AUTH PLAIN");
		server.answer("AUTH", "235 2.7.0 ok");

		withMailer(mailer -> send(mailer, RECIPIENT));

		assertThat(server.delivered()).isEqualTo(1);
	}

	@Test
	void logsTheSmtpCodeAndNothingElseOfTheAnswer(CapturedOutput output) {
		server.answer("RCPT", "550 5.1.1 no such user " + RECIPIENT);
		withMailer(mailer -> assertUnavailable(mailer, RECIPIENT));
		server.answerAsUsual();
		server.answer("END", "554 5.6.0 refused " + TEXT);
		withMailer(mailer -> assertUnavailable(mailer, RECIPIENT));

		assertThat(output).contains("failure=SMTPAddressFailedException code=550",
				"failure=SMTPSendFailedException code=554");
		assertThat(output).doesNotContain(RECIPIENT, TEXT, "5.1.1", "no such user", "refused");
	}

	@Test
	void doesNotStartWithASenderThatIsNotAnAddress() {
		for (String from : new String[] { "broken", "", "a@x.example,b@y.example" }) {
			Mailers.against(server.port())
				.withPropertyValues("MAIL_FROM=" + from)
				.run(context -> assertThat(context.getStartupFailure())
					.hasRootCauseMessage("MAIL_FROM is not a valid mail address"));
		}
	}

	@Test
	void neverLogsThePasswordThatTheServerRefuses(CapturedOutput output) {
		// The answer repeats the credentials, as sent: in Base64.
		String credentials = Base64.getEncoder()
			.encodeToString(("stock\0stock\0" + PASSWORD).getBytes(StandardCharsets.US_ASCII));
		server.answer("EHLO", "250-fake\r\n250 AUTH PLAIN");
		server.answer("AUTH", "535 5.7.8 refused " + credentials);

		withMailer(mailer -> logAsTheApiDoes(mailer, RECIPIENT));

		assertThat(server.received()).anyMatch(line -> line.startsWith("AUTH") && line.contains(credentials));
		assertThat(output).contains("Mail not sent. failure=AuthenticationFailedException");
		assertThat(output).doesNotContain(PASSWORD, credentials);
	}

	// The same rule as for a recipient: Angus would cut the first one into "admin".
	@ParameterizedTest
	@ValueSource(strings = { "\u0161dmin@x.example", "g:a@x.example,b@y.example;" })
	void doesNotStartWithASenderThatIsNotOnePlainAddress(String from) {
		Mailers.against(server.port())
			.withPropertyValues("MAIL_FROM=" + from)
			.run(context -> assertThat(context.getStartupFailure())
				.hasRootCauseMessage("MAIL_FROM is not a valid mail address")
				.satisfies(failure -> assertThat(stackTraceOf(failure)).doesNotContain(from)));
	}

	private static String stackTraceOf(Throwable failure) {
		var trace = new StringWriter();
		failure.printStackTrace(new PrintWriter(trace));
		return trace.toString();
	}

	@Test
	void logsTheKindOfFailureAndNeverTheMailOrThePassword(CapturedOutput output) {
		server.rejectRecipients();
		withMailer(mailer -> logAsTheApiDoes(mailer, RECIPIENT));
		server.drop(3);
		withMailer(mailer -> logAsTheApiDoes(mailer, RECIPIENT));
		withMailer(mailer -> logAsTheApiDoes(mailer, "without-a-domain"));

		assertThat(output).contains("Mail not sent. failure=SMTPAddressFailedException",
				"Mail not sent. failure=MessagingException", "Mail not sent. failure=AddressException");
		assertThat(output).doesNotContain(RECIPIENT, "without-a-domain", SUBJECT, TEXT, "481920", PASSWORD);
	}

	private void withMailer(Consumer<Mailer> test, String... properties) {
		Mailers.against(server.port())
			.withPropertyValues("spring.mail.username=stock", "spring.mail.password=" + PASSWORD)
			.withPropertyValues(properties)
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
