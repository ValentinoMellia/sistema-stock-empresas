package com.stockempresas;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

// Its own databases: each one has to stop at V7, save rows and only then run V8.
@Testcontainers
class ShipmentStatusMigrationTest {

	@Container
	static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");

	@Test
	void keepsTheShipmentsAndRefusesToCancelThem() {
		var jdbc = databaseInV7("kept", "IN_TRANSIT", "DISPATCHED");

		migrate("kept", "8");

		assertThat(stored(jdbc)).isEqualTo("IN_TRANSIT DISPATCHED");
		assertThat(hasProductMatch(jdbc)).isFalse();
		assertThatThrownBy(() -> jdbc.update("UPDATE shipment SET status = 'CANCELLED'"))
			.hasMessageContaining("shipment_status_check");
		assertThatThrownBy(() -> jdbc.update("UPDATE shipment_event SET type = 'CANCELLED'"))
			.hasMessageContaining("shipment_event_type_check");
		for (String status : new String[] { "WITH_DIFFERENCES", "RECEIVED", "REJECTED", "IN_TRANSIT" }) {
			assertThat(jdbc.update("UPDATE shipment SET status = ?", status)).isOne();
		}
		for (String type : new String[] { "COUNTED_WITH_DIFFERENCES", "RECEIVED", "DIFFERENCE_ACCEPTED",
				"DIFFERENCE_REJECTED", "REJECTED", "DISPATCHED" }) {
			assertThat(jdbc.update("UPDATE shipment_event SET type = ?, reason = 'Motivo'", type)).isOne();
		}
	}

	// Somebody has to look at those rows: the migration neither deletes nor changes them.
	@ParameterizedTest
	@CsvSource({ "with_status, CANCELLED, DISPATCHED, shipment_status_check",
			"with_event, IN_TRANSIT, CANCELLED, shipment_event_type_check" })
	void failsWithoutTouchingAnythingIfSomethingWasCancelled(String database, String status, String event,
			String constraint) {
		var jdbc = databaseInV7(database, status, event);

		assertThatThrownBy(() -> migrate(database, "8")).isInstanceOf(FlywayException.class)
			.hasMessageContaining(constraint);

		assertThat(stored(jdbc)).isEqualTo(status + " " + event);
		assertThat(hasProductMatch(jdbc)).isTrue();
		assertThat(jdbc.queryForObject("SELECT max(version) FROM flyway_schema_history WHERE success", String.class))
			.isEqualTo("7");
	}

	private static JdbcTemplate databaseInV7(String name, String status, String event) {
		connect(postgres.getDatabaseName()).execute("CREATE DATABASE " + name);
		migrate(name, "7");
		var jdbc = connect(name);
		jdbc.execute("""
				INSERT INTO company (id, name, cuit, type, sells_to_companies)
				VALUES (1, 'Norte', '20111111112', 'DISTRIBUTOR', true), (2, 'Kiosco', '20222222223', 'RETAILER', false);
				INSERT INTO app_user (id, company_id, name, email, phone, password_hash, role)
				VALUES (1, 1, 'Ana', 'ana@prueba.example', '3510000000', 'hash', 'ADMIN');
				INSERT INTO shipment (id, origin_id, destination_id, status, request_key, request_hash)
				VALUES (1, 1, 2, '%s', gen_random_uuid(), repeat('a', 64));
				INSERT INTO shipment_event (shipment_id, type, user_id) VALUES (1, '%s', 1);
				""".formatted(status, event));
		return jdbc;
	}

	private static void migrate(String database, String target) {
		Flyway.configure()
			.dataSource(url(database), postgres.getUsername(), postgres.getPassword())
			.target(target)
			.load()
			.migrate();
	}

	private static JdbcTemplate connect(String database) {
		return new JdbcTemplate(
				new DriverManagerDataSource(url(database), postgres.getUsername(), postgres.getPassword()));
	}

	private static String url(String database) {
		return postgres.getJdbcUrl().replace("/" + postgres.getDatabaseName(), "/" + database);
	}

	private static String stored(JdbcTemplate jdbc) {
		return jdbc.queryForObject("SELECT s.status || ' ' || e.type FROM shipment s "
				+ "JOIN shipment_event e ON e.shipment_id = s.id", String.class);
	}

	private static Boolean hasProductMatch(JdbcTemplate jdbc) {
		return jdbc.queryForObject("SELECT to_regclass('product_match') IS NOT NULL", Boolean.class);
	}

}
