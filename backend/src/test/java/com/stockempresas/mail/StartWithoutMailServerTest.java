package com.stockempresas.mail;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

// Port 1 of this machine: nothing listens there.
@SpringBootTest(properties = { "spring.mail.host=127.0.0.1", "spring.mail.port=1" })
@Testcontainers
class StartWithoutMailServerTest {

	@Container
	@ServiceConnection
	static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18-alpine");

	@Autowired
	Mailer mailer;

	@Test
	void theApplicationStartsWithoutAMailServer() {
		assertThat(mailer).isNotNull();
	}

}
