package com.stockempresas;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

@ActiveProfiles("demo")
class DemoPurchasesTest extends AbstractMigrationTest {

	private static final List<String> TABLES = List.of("purchase", "purchase_line", "purchase_event");

	@Autowired
	DataSource dataSource;

	@Test
	void loadsAPurchaseOfTheKioskThatWaitsForAnAnswer() {
		assertThat(jdbc.queryForList("""
				SELECT concat_ws('|', b.name, s.name, p.status, p.version, l.name, l.barcode, l.unit_price,
				l.requested_quantity, l.accepted_quantity IS NULL, o.code, e.type, u.name)
				FROM purchase p JOIN company b ON b.id = p.buyer_id JOIN company s ON s.id = p.supplier_id
				JOIN purchase_line l ON l.purchase_id = p.id JOIN product o ON o.id = l.product_id
				JOIN purchase_event e ON e.purchase_id = p.id JOIN app_user u ON u.id = e.user_id
				WHERE p.request_key = '00000000-0000-4000-8000-000000000001'
				""", String.class))
				.containsExactly("Kiosco La Esquina|Distribuidora del Centro|SENT|0|Agua mineral 500 ml|2000000000015|850.00"
						+ "|10|t|A-100|SENT|Pedro Prueba");
		// Nothing is reserved until the distributor accepts.
		assertThat(jdbc.queryForObject("SELECT reserved FROM product WHERE code = 'A-100'", Integer.class)).isZero();
	}

	// Flyway skips an unchanged repeatable script, so the second run has to be done by hand.
	@Test
	void runningTheScriptAgainLeavesTheSameRows() {
		var before = TABLES.stream().map(this::rowsOf).toList();
		assertThat(before).allSatisfy(rows -> assertThat(rows).hasSizeGreaterThan(18));

		runTheScript();

		assertThat(TABLES.stream().map(this::rowsOf).toList()).isEqualTo(before);
	}

	// In a database that was already used. A failure would not let the application start.
	@ParameterizedTest
	@ValueSource(strings = { "UPDATE product SET published = false, price = NULL WHERE code = 'A-100'",
			"UPDATE product SET code = 'OTHER' WHERE code = 'A-100'" })
	@Transactional
	void loadsNothingIfTheWaterIsNotForSale(String change) {
		jdbc.execute("TRUNCATE purchase CASCADE");
		jdbc.update(change);

		runTheScript();

		assertThat(TABLES).allSatisfy(table -> assertThat(rowsOf(table)).isEmpty());
	}

	private List<?> rowsOf(String table) {
		return jdbc.queryForList("SELECT * FROM " + table + " ORDER BY id");
	}

	private void runTheScript() {
		new ResourceDatabasePopulator(new ClassPathResource("db/demo/R__demo_purchases.sql")).execute(dataSource);
	}

}
