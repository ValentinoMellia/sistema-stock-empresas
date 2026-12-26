package com.stockempresas;

import static org.assertj.core.api.Assertions.assertThat;

import javax.sql.DataSource;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.test.context.ActiveProfiles;

class DemoDataTest extends AbstractMigrationTest {

	@Test
	void hasNoUsersWithoutTheDemoProfile() {
		assertThat(jdbc.queryForObject("SELECT count(*) FROM app_user", Long.class)).isZero();
	}

	// The demo profile starts its own context and database, so its rows never reach other tests.
	@Nested
	@ActiveProfiles("demo")
	class WithDemoProfile {

		@Autowired
		JdbcTemplate demoJdbc;

		@Autowired
		DataSource dataSource;

		@Test
		void loadsThreeCompaniesAndOneUserPerRole() {
			assertThat(demoJdbc.queryForList("""
					SELECT concat_ws('|', name, type, sells_to_companies, delivers) FROM company
					""", String.class))
					.containsExactlyInAnyOrder(
							"Distribuidora del Centro|DISTRIBUTOR|t|t",
							"Kiosco La Esquina|RETAILER|f|f",
							"Almacén Don Pepe|RETAILER|f|f");
			assertThat(demoJdbc.queryForList("""
					SELECT concat_ws('|', c.name, u.role) FROM app_user u JOIN company c ON c.id = u.company_id
					""", String.class))
					.containsExactlyInAnyOrder(
							"Distribuidora del Centro|ADMIN",
							"Distribuidora del Centro|SUPERVISOR",
							"Distribuidora del Centro|OPERATOR",
							"Kiosco La Esquina|ADMIN",
							"Almacén Don Pepe|ADMIN");
		}

		@Test
		void everyUserHasTheDocumentedPassword() {
			var encoder = PasswordEncoderFactories.createDelegatingPasswordEncoder();

			assertThat(demoJdbc.queryForList("SELECT password_hash FROM app_user", String.class))
					.hasSize(5)
					.allMatch(hash -> encoder.matches("demo-password-2026", hash));
		}

		// Flyway skips an unchanged repeatable script, so the second run has to be done by hand.
		@Test
		void runningTheDemoScriptAgainLeavesTheSameRows() {
			var companies = demoJdbc.queryForList("SELECT * FROM company ORDER BY id");
			var users = demoJdbc.queryForList("SELECT * FROM app_user ORDER BY id");
			assertThat(users).hasSize(5);

			new ResourceDatabasePopulator(new ClassPathResource("db/demo/R__demo_data.sql")).execute(dataSource);

			assertThat(demoJdbc.queryForList("SELECT * FROM company ORDER BY id")).isEqualTo(companies);
			assertThat(demoJdbc.queryForList("SELECT * FROM app_user ORDER BY id")).isEqualTo(users);
		}

	}

}
