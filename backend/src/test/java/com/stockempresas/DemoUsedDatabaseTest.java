package com.stockempresas;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

/**
 * The demo world loaded for the first time on a database that was already used. A failure there would not let
 * the application start. It has only the migrations: the first demo scripts are run by hand, and rolled back.
 */
class DemoUsedDatabaseTest extends AbstractMigrationTest {

	@Autowired
	DataSource dataSource;

	@BeforeEach
	void loadTheFirstDemoData() {
		for (String script : List.of("data", "network", "products", "purchases", "shipments")) {
			new ResourceDatabasePopulator(new ClassPathResource("db/demo/R__demo_" + script + ".sql")).execute(dataSource);
		}
	}

	// Somebody invited an email of the demo into their own company, and somebody registered one of its CUIT.
	@Test
	void neverMixesTheAccountsAndCompaniesOfPeople() {
		var own = insertCompany("20111111112");
		insertUser(own, "operador@kiosco.example");
		var taken = insertCompany("30710000049");
		insertUser(taken, "dueno@propia.example");
		var theirs = "IN (" + own + ", " + taken + ")";
		var companies = rows("SELECT * FROM company WHERE id " + theirs + " ORDER BY id");
		var accounts = rows("SELECT * FROM app_user WHERE company_id " + theirs + " ORDER BY id");

		DemoWorld.runAll(dataSource);
		DemoWorld.runAll(dataSource);

		assertThat(rows("SELECT * FROM company WHERE id " + theirs + " ORDER BY id")).isEqualTo(companies);
		assertThat(rows("SELECT * FROM app_user WHERE company_id " + theirs + " ORDER BY id")).isEqualTo(accounts);
		for (String table : List.of("product", "user_invitation", "stock_movement", "catalog_change", "network",
				"network_member")) {
			assertThat(count(table + " WHERE company_id " + theirs)).as(table).isZero();
		}
		assertThat(count("purchase WHERE buyer_id " + theirs + " OR supplier_id " + theirs)).isZero();
		assertThat(count("shipment WHERE origin_id " + theirs + " OR destination_id " + theirs)).isZero();
		assertThat(count("purchase")).isGreaterThan(5);
	}

	private List<?> rows(String sql) {
		return jdbc.queryForList(sql);
	}

	private long count(String from) {
		return jdbc.queryForObject("SELECT count(*) FROM " + from, Long.class);
	}

}
