package com.stockempresas.account;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.testcontainers.postgresql.PostgreSQLContainer;

// Real port and real PostgreSQL. Every subclass shares one context, and each test deletes its rows.
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import(AbstractAccountTest.Configuration.class)
@ExtendWith(OutputCaptureExtension.class)
abstract class AbstractAccountTest {

	static final String EMAIL = "lucia@prueba.example";

	static final String PASSWORD = "correct-password-1";

	static final String HASH = "{bcrypt}" + new BCryptPasswordEncoder(4).encode(PASSWORD);

	@MockitoSpyBean
	PasswordEncoder passwords;

	@LocalServerPort
	int port;

	@Autowired
	JdbcTemplate jdbc;

	Browser browser;

	Long companyId;

	Long userId;

	@BeforeEach
	void createAccount() {
		browser = new Browser(port);
		companyId = jdbc.queryForObject("""
				INSERT INTO company (name, cuit, type, sells_to_companies)
				VALUES ('Distribuidora de prueba', '30999999990', 'DISTRIBUTOR', true) RETURNING id
				""", Long.class);
		userId = insertUser(companyId, EMAIL, "ADMIN");
	}

	@AfterEach
	void deleteAccounts() {
		jdbc.update("DELETE FROM app_user");
		jdbc.update("DELETE FROM company");
	}

	Long insertUser(Long companyId, String email, String role) {
		return jdbc.queryForObject("""
				INSERT INTO app_user (company_id, name, email, phone, password_hash, role, email_confirmed_at)
				VALUES (?, 'Lucía Prueba', ?, '3510000000', ?, ?, now()) RETURNING id
				""", Long.class, companyId, email, HASH, role);
	}

	void suspendCompany() {
		jdbc.update("UPDATE company SET suspended_at = now(), suspension_reason = 'Falta de pago' WHERE id = ?", companyId);
	}

	@TestConfiguration(proxyBeanMethods = false)
	static class Configuration {

		@Bean
		@ServiceConnection
		PostgreSQLContainer accountDatabase() {
			return new PostgreSQLContainer("postgres:18-alpine");
		}

	}

}
