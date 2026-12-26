package com.stockempresas.mail;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.time.Duration;
import java.util.function.Consumer;

import com.stockempresas.shared.BusinessException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

@ExtendWith(OutputCaptureExtension.class)
class MailCircuitBreakerTest {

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
	void countsEveryAttemptAndStopsCallingOnceItOpens(CapturedOutput output) {
		server.drop(1000);

		// Three attempts each: the tenth call is the first attempt of the fourth mail.
		withMailer(mailer -> {
			for (int i = 0; i < 6; i++) {
				assertUnavailable(mailer);
			}
		});

		assertThat(server.connections()).isEqualTo(10);
		assertThat(output).contains("Mail not sent. failure=CallNotPermittedException");
	}

	@Test
	void opensWhenHalfOfTheLastTenCallsFail() {
		withMailer(mailer -> {
			for (int i = 0; i < 5; i++) {
				send(mailer);
			}
			server.drop(5);
			for (int i = 0; i < 5; i++) {
				assertUnavailable(mailer);
			}

			assertUnavailable(mailer);
		}, "app.mail.max-attempts=1");

		assertThat(server.connections()).isEqualTo(10);
	}

	@Test
	void closesAgainWhenTheServiceComesBack() {
		server.drop(10);

		withMailer(mailer -> {
			for (int i = 0; i < 10; i++) {
				assertUnavailable(mailer);
			}
			assertUnavailable(mailer);
			assertThat(server.connections()).isEqualTo(10);

			pause(Duration.ofMillis(700));

			// Half open lets only three through: five in a row means it closed.
			for (int i = 0; i < 5; i++) {
				send(mailer);
			}
		}, "app.mail.max-attempts=1", "app.mail.open-wait=500ms");

		assertThat(server.delivered()).isEqualTo(5);
	}

	@Test
	void rejectedRecipientsDoNotOpenIt() {
		withMailer(mailer -> {
			server.rejectRecipients();
			for (int i = 0; i < 20; i++) {
				assertUnavailable(mailer);
				assertThatThrownBy(() -> mailer.send("without-a-domain", "Subject", "Text"))
					.isInstanceOf(BusinessException.class);
			}
			server.acceptRecipients();

			send(mailer);
		});

		// One connection for each rejected mail: none was retried.
		assertThat(server.connections()).isEqualTo(21);
		assertThat(server.delivered()).isEqualTo(1);
	}

	@ParameterizedTest
	@ValueSource(strings = { "450 4.1.2 domain not found", "451 4.7.1 greylisted", "452 4.2.2 mailbox full",
			"552 5.2.2 mailbox full" })
	void aRefusedRecipientDoesNotOpenItWhateverTheCode(String refusal) {
		withMailer(mailer -> {
			server.answer("RCPT", refusal);
			for (int i = 0; i < 12; i++) {
				assertUnavailable(mailer);
			}
			server.answerAsUsual();

			send(mailer);
		});

		assertThat(server.delivered()).isEqualTo(1);
	}

	@Test
	void aServerClosingTheServiceCountsAsAFailureOfTheServer() {
		server.answer("RCPT", "421 4.3.2 closing the channel");

		withMailer(mailer -> {
			for (int i = 0; i < 12; i++) {
				assertUnavailable(mailer);
			}
		}, "app.mail.max-attempts=1");

		assertThat(server.connections()).isEqualTo(10);
	}

	// Angus reports it as a refusal of the recipient, with -1 instead of a code.
	@Test
	void aConnectionCutOffAtTheRecipientCountsAsAFailureOfTheServer(CapturedOutput output) {
		server.answer("RCPT", FakeSmtpServer.HANG_UP);

		withMailer(mailer -> {
			for (int i = 0; i < 12; i++) {
				assertUnavailable(mailer);
			}
		}, "app.mail.max-attempts=1");

		assertThat(server.connections()).isEqualTo(10);
		assertThat(output).contains("Mail not sent. failure=SMTPAddressFailedException")
			.doesNotContain("code=");
	}

	@Test
	void aFailureAfterTheRecipientWasAcceptedCountsAsAFailureOfTheServer() {
		server.answer("END", "451 4.3.0 the queue is broken");

		withMailer(mailer -> {
			for (int i = 0; i < 12; i++) {
				assertUnavailable(mailer);
			}
		}, "app.mail.max-attempts=1");

		assertThat(server.connections()).isEqualTo(10);
	}

	private void withMailer(Consumer<Mailer> test, String... properties) {
		Mailers.against(server.port())
			.withPropertyValues("app.mail.first-wait=1ms")
			.withPropertyValues(properties)
			.run(context -> test.accept(context.getBean(Mailer.class)));
	}

	private static void send(Mailer mailer) {
		mailer.send("kiosco@prueba.example", "Subject", "Text");
	}

	private static void assertUnavailable(Mailer mailer) {
		assertThatThrownBy(() -> send(mailer)).isInstanceOf(BusinessException.class);
	}

	private static void pause(Duration duration) {
		try {
			Thread.sleep(duration);
		}
		catch (InterruptedException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
