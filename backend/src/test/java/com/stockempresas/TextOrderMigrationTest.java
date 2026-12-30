package com.stockempresas;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

// Its own database: it has to stop at V5, save rows and only then run V6. The next ones may add columns.
@Testcontainers
class TextOrderMigrationTest {

	@Container
	static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:18-alpine");

	static JdbcTemplate jdbc;

	static List<List<Map<String, Object>>> rowsInV5;

	@BeforeAll
	static void migrateADatabaseWithData() {
		migrate("5");
		jdbc = new JdbcTemplate(new DriverManagerDataSource(postgres.getJdbcUrl(), postgres.getUsername(),
				postgres.getPassword()));
		jdbc.execute("""
				INSERT INTO company (id, name, cuit, type, sells_to_companies)
				VALUES (1, 'Ñandú', '20111111112', 'DISTRIBUTOR', true);
				INSERT INTO app_user (id, company_id, name, email, phone, password_hash, role)
				VALUES (1, 1, 'Álvaro', 'alvaro@prueba.example', '3510000000', 'hash', 'ADMIN');
				INSERT INTO product (id, company_id, code, name, stock) VALUES (1, 1, 'gas', 'mario', 10);
				INSERT INTO product (id, company_id, code, name, stock) VALUES (2, 1, 'GAS', 'Zoe', 0);
				INSERT INTO network (id, company_id, name) VALUES (1, 1, 'Avisos');
				""");
		rowsInV5 = rows();
		migrate("6");
	}

	@Test
	void keepsEveryRowAsItWas() {
		assertThat(rows()).isEqualTo(rowsInV5);
	}

	@Test
	void givesTheSortedColumnsTheSpanishOrderAndKeepsTheirDefinition() {
		assertThat(jdbc.queryForList("""
				SELECT concat_ws('|', table_name, column_name, data_type, character_maximum_length, is_nullable,
					collation_name)
				FROM information_schema.columns
				WHERE table_schema = 'public' AND collation_name IS NOT NULL AND table_name <> 'flyway_schema_history'
				""", String.class))
			.containsExactlyInAnyOrder(
					"company|name|character varying|120|NO|es-x-icu",
					"app_user|name|character varying|120|NO|es-x-icu",
					"product|name|character varying|160|NO|es-x-icu",
					"product|code|character varying|40|NO|es-x-icu",
					"network|name|character varying|120|NO|es-x-icu");
	}

	private static void migrate(String target) {
		Flyway.configure()
			.dataSource(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword())
			.target(target)
			.load()
			.migrate();
	}

	private static List<List<Map<String, Object>>> rows() {
		var rows = new ArrayList<List<Map<String, Object>>>();
		for (String table : List.of("company", "app_user", "product", "network")) {
			rows.add(jdbc.queryForList("SELECT * FROM " + table + " ORDER BY id"));
		}
		return rows;
	}

}
