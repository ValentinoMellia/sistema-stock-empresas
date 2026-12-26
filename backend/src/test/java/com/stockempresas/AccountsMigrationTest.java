package com.stockempresas;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

// Each test runs in a transaction that is rolled back, so inserted rows never reach other tests.
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@Transactional
class AccountsMigrationTest {

	@Autowired
	JdbcTemplate jdbc;

	@Test
	void migrationCreatesAccountTablesOnAnEmptyDatabase() {
		assertThat(jdbc.queryForList(
				"SELECT table_name FROM information_schema.tables WHERE table_schema = 'public'", String.class))
				.contains("company", "app_user", "user_invitation");
		assertThat(jdbc.queryForList("SELECT version FROM flyway_schema_history WHERE success", String.class))
				.contains("1");
	}

	@Test
	void rejectsRepeatedCuit() {
		insertCompany("20111111112");

		assertThatThrownBy(() -> insertCompany("20111111112"))
				.isInstanceOf(DataIntegrityViolationException.class)
				.hasMessageContaining("company_cuit_key");
	}

	@Test
	void rejectsEmailWithUppercase() {
		Long companyId = insertCompany("20111111112");

		assertThatThrownBy(() -> insertAdmin(companyId, "Ana@empresa.example"))
				.isInstanceOf(DataIntegrityViolationException.class)
				.hasMessageContaining("app_user_email_check");
	}

	@Test
	void rejectsCompanyUserWithoutCompany() {
		assertThatThrownBy(() -> insertAdmin(null, "ana@empresa.example"))
				.isInstanceOf(DataIntegrityViolationException.class)
				.hasMessageContaining("platform_admin_without_company");
	}

	@Test
	void hasNoUsersWithoutTheDemoProfile() {
		assertThat(jdbc.queryForObject("SELECT count(*) FROM app_user", Long.class)).isZero();
	}

	private Long insertCompany(String cuit) {
		return jdbc.queryForObject("""
				INSERT INTO company (name, cuit, type, sells_to_companies)
				VALUES ('Empresa de prueba', ?, 'RETAILER', false) RETURNING id
				""", Long.class, cuit);
	}

	private void insertAdmin(Long companyId, String email) {
		jdbc.update("""
				INSERT INTO app_user (company_id, name, email, phone, password_hash, role)
				VALUES (?, 'Ana Prueba', ?, '3510000000', 'hash', 'ADMIN')
				""", companyId, email);
	}

}
