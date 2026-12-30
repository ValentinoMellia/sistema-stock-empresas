package com.stockempresas;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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

	// Somebody already has the code D-02, with little stock, and a product with a barcode of the demo.
	@Test
	void leavesOutWhatWouldTouchTheProductsThatWereThere() {
		insertProduct("30710000014", "D-02", "2900000000011", 10);
		insertProduct("30710000030", "MINE", "2100000000027", 5);
		var mine = rows("SELECT * FROM product WHERE company_id IN (SELECT id FROM company) ORDER BY id");

		DemoWorld.runAll(dataSource);

		assertThat(rows("SELECT * FROM product WHERE id IN (SELECT id FROM product WHERE created_at >= now()) "
				+ "ORDER BY id")).isEqualTo(mine);
		for (String use : List.of("purchase_line WHERE product_id", "shipment_line WHERE origin_product_id",
				"shipment_line WHERE destination_product_id", "stock_movement WHERE product_id")) {
			assertThat(count(use + " IN (SELECT id FROM product WHERE code = 'MINE' "
					+ "OR barcode = '2900000000011')")).as(use).isZero();
		}
		// The rest is there.
		assertThat(count("company")).isEqualTo(12);
		assertThat(count("purchase")).isGreaterThan(10);
		assertThat(count("shipment")).isGreaterThan(8);
	}

	// A modified purchase asks for two units more: they count too.
	@Test
	void leavesOutThePurchaseThatDoesNotFitAfterItIsModified() {
		DemoWorld.run(dataSource, 1, 2);
		jdbc.update("""
				UPDATE product SET stock = 10 WHERE code = 'D-02'
				AND company_id = (SELECT id FROM company WHERE cuit = '30710000014')
				""");

		DemoWorld.run(dataSource, 3, 3);

		assertThat(count("purchase WHERE request_key = '00000000-0000-4000-9000-000000000016'")).isZero();
		assertThat(count("purchase")).isGreaterThan(10);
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

	// A person registered the CUIT of one of the first three companies before the demo was ever loaded.
	@ParameterizedTest
	@ValueSource(strings = { "30710000014", "30710000022", "30710000030" })
	void putsNoAccountInAFirstCompanyThatAPersonRegistered(String cuit) {
		jdbc.execute("TRUNCATE company CASCADE");
		var taken = insertCompany(cuit);
		insertUser(taken, "dueno@propia.example");
		var company = rows("SELECT * FROM company WHERE id = " + taken);
		var accounts = rows("SELECT * FROM app_user ORDER BY id");

		loadTheFirstDemoData();
		DemoWorld.runAll(dataSource);

		assertThat(rows("SELECT * FROM company WHERE id = " + taken)).isEqualTo(company);
		assertThat(rows("SELECT * FROM app_user WHERE company_id = " + taken)).isEqualTo(accounts);
		// Nor a network, a membership, a shipment or a purchase with the other demo companies.
		assertThat(count("network WHERE company_id = " + taken)).isZero();
		assertThat(count("network_member WHERE company_id = " + taken)).isZero();
		assertThat(count("shipment WHERE origin_id = " + taken + " OR destination_id = " + taken)).isZero();
		assertThat(count("purchase WHERE buyer_id = " + taken + " OR supplier_id = " + taken)).isZero();
		// The other two of the first three have their accounts.
		assertThat(count("company c WHERE c.cuit IN ('30710000014', '30710000022', '30710000030') AND c.id <> "
				+ taken + " AND EXISTS (SELECT 1 FROM app_user u WHERE u.company_id = c.id)")).isEqualTo(2);
	}

	private void insertProduct(String cuit, String code, String barcode, int stock) {
		jdbc.update("""
				INSERT INTO product (company_id, code, name, barcode, stock, price, published)
				SELECT id, ?, 'Propio', ?, ?, 100, sells_to_companies FROM company WHERE cuit = ?
				""", code, barcode, stock, cuit);
	}

	private List<?> rows(String sql) {
		return jdbc.queryForList(sql);
	}

	private long count(String from) {
		return jdbc.queryForObject("SELECT count(*) FROM " + from, Long.class);
	}

}
