package com.stockempresas;

import static org.assertj.core.api.Assertions.assertThat;


import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;


/** The demo world seen through the API, on its own context: what it does here stays in this database. */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT,
		properties = { "app.rate-limit.sign-in.requests=1000000", "app.rate-limit.per-person.requests=1000000" })
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("demo")
class DemoWorldApiTest {

	private static final String PASSWORD = "demo-password-2026";

	@LocalServerPort
	int port;

	@Autowired
	JdbcTemplate jdbc;

	@Test
	void everyActiveAccountSignsInAndTheOthersDoNot() {
		var accounts = jdbc.queryForList("""
				SELECT u.email, u.active, c.suspended_at IS NOT NULL AS suspended
				FROM app_user u JOIN company c ON c.id = u.company_id WHERE NOT u.two_factor
				""");
		assertThat(accounts).hasSize(39);

		for (var account : accounts) {
			var email = (String) account.get("email");
			var answer = new Browser(port).signIn(email, PASSWORD);
			if (!(boolean) account.get("active")) {
				assertThat(answer.error()).as(email).isEqualTo("401 BAD_CREDENTIALS");
			}
			else if ((boolean) account.get("suspended")) {
				assertThat(answer.error()).as(email).isEqualTo("403 COMPANY_SUSPENDED");
			}
			else {
				assertThat(answer.status()).as(email).isEqualTo(200);
			}
		}
	}

}
