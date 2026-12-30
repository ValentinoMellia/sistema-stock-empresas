package com.stockempresas;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

class AccountsMigrationTest extends AbstractMigrationTest {

	@Test
	void migrationCreatesAccountTablesOnAnEmptyDatabase() {
		assertThat(jdbc.queryForList(
				"SELECT table_name FROM information_schema.tables WHERE table_schema = 'public'", String.class))
				.contains("company", "app_user", "user_invitation");
		assertThat(jdbc.queryForList("SELECT version FROM flyway_schema_history WHERE success", String.class))
				.contains("1");
	}

	@Test
	void anAccountStartsWithoutAPasswordChange() {
		Long userId = insertUser(insertCompany("20111111112"), "ana@empresa.example");

		assertThat(jdbc.queryForMap("SELECT password_changed_at FROM app_user WHERE id = ?", userId))
				.containsEntry("password_changed_at", null);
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

		assertThatThrownBy(() -> insertUser(companyId, "Ana@empresa.example"))
				.isInstanceOf(DataIntegrityViolationException.class)
				.hasMessageContaining("app_user_email_check");
	}

	@Test
	void rejectsCompanyUserWithoutCompany() {
		assertThatThrownBy(() -> insertUser(null, "ana@empresa.example"))
				.isInstanceOf(DataIntegrityViolationException.class)
				.hasMessageContaining("platform_admin_without_company");
	}

}
