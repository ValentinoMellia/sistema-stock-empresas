package com.stockempresas.mail;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

class SilentServerTest {

	@Test
	@Timeout(value = 20, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
	void aServerThatAcceptsAndNeverAnswersIsCutAtTheTimeLimit() throws IOException {
		// The system accepts the connection by itself; nobody ever reads it or writes to it.
		try (var server = new ServerSocket(0, 50, InetAddress.getLoopbackAddress())) {
			// One attempt: what is measured here is the limit of a single one.
			Mailers.against(server.getLocalPort()).withPropertyValues("app.mail.max-attempts=1").run(context -> {
				var mailer = context.getBean(Mailer.class);
				long start = System.nanoTime();

				assertThatThrownBy(() -> mailer.send("kiosco@prueba.example", "Asunto", "Texto"))
					.isInstanceOf(RuntimeException.class);

				assertThat(Duration.ofNanos(System.nanoTime() - start)).isBetween(Duration.ofMillis(1900),
						Duration.ofSeconds(5));
			});
		}
	}

}
