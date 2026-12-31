package com.stockempresas;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.MountableFile;

// Plain JDBC, no Spring context: it checks what the database itself allows to each user.
@Testcontainers
class DatabaseUsersTest {

	@Container
	static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine")
			.withEnv("DB_OWNER_PASSWORD", "owner-test-password")
			.withEnv("DB_APP_PASSWORD", "app-test-password")
			.withCopyFileToContainer(MountableFile.forHostPath("../docker/postgres/create-users.sql"),
					"/docker-entrypoint-initdb.d/create-users.sql");

	static JdbcTemplate app;

	@BeforeAll
	static void migrateAsOwner() {
		Flyway.configure()
				.dataSource(postgres.getJdbcUrl(), "stock_owner", "owner-test-password")
				.load()
				.migrate();
		app = new JdbcTemplate(
				new DriverManagerDataSource(postgres.getJdbcUrl(), "stock_app", "app-test-password"));
	}

	@Test
	void neitherUserIsSuperuser() {
		assertThat(app.queryForList(
				"SELECT rolname FROM pg_roles WHERE rolname IN ('stock_owner', 'stock_app') AND rolsuper",
				String.class))
				.isEmpty();
	}

	@Test
	void appUserReadsAndWritesRows() {
		Long id = app.queryForObject("""
				INSERT INTO company (name, cuit, type, sells_to_companies)
				VALUES ('Empresa de prueba', '20111111112', 'RETAILER', false) RETURNING id
				""", Long.class);

		assertThat(app.queryForObject("SELECT name FROM company WHERE id = ?", String.class, id))
				.isEqualTo("Empresa de prueba");
		assertThat(app.update("UPDATE company SET delivers = true WHERE id = ?", id)).isOne();
		assertThat(app.update("DELETE FROM company WHERE id = ?", id)).isOne();
	}

	@Test
	void appUserCannotChangeTheStructure() {
		assertDenied("TRUNCATE stock_movement", "permission denied for table stock_movement");
		assertDenied("DROP TABLE stock_movement", "must be owner of table stock_movement");
		assertDenied("ALTER TABLE company ADD COLUMN extra text", "must be owner of table company");
		assertDenied("ALTER TABLE stock_movement DISABLE TRIGGER stock_movement_immutable",
				"must be owner of table stock_movement");
		assertDenied("CREATE TABLE extra (id int)", "permission denied for schema public");
		assertDenied("CREATE TEMPORARY TABLE extra (id int)", "permission denied to create temporary tables");
	}

	// Compose loads the demo data like this: stock_owner cannot even create a temporary table.
	@Test
	void theOwnerLoadsTheDemoData() {
		Flyway.configure()
				.dataSource(postgres.getJdbcUrl(), "stock_owner", "owner-test-password")
				.locations("classpath:db/migration", "classpath:db/demo")
				.load()
				.migrate();

		assertThat(app.queryForObject("SELECT count(*) FROM network", Long.class)).isEqualTo(2);
	}

	private void assertDenied(String sql, String reason) {
		assertThatThrownBy(() -> app.execute(sql)).hasStackTraceContaining(reason);
	}

}
