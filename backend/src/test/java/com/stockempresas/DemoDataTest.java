package com.stockempresas;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import javax.sql.DataSource;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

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
		void keepsTheFirstThreeCompaniesAndTheirSixPeople() {
			assertThat(demoJdbc.queryForList("""
					SELECT concat_ws('|', name, type, sells_to_companies, delivers) FROM company
					WHERE cuit IN ('30710000014', '30710000022', '30710000030')
					""", String.class))
					.containsExactlyInAnyOrder(
							"Distribuidora del Centro|DISTRIBUTOR|t|t",
							"Kiosco La Esquina|RETAILER|f|f",
							"Almacén Don Pepe|RETAILER|f|f");
			assertThat(demoJdbc.queryForList("""
					SELECT concat_ws('|', c.name, u.role) FROM app_user u JOIN company c ON c.id = u.company_id
					WHERE u.email IN ('admin@distribuidora.example', 'supervisor@distribuidora.example', 'operador@distribuidora.example',
						'codigo@distribuidora.example', 'admin@kiosco.example', 'admin@almacen.example')
					""", String.class))
					.containsExactlyInAnyOrder(
							"Distribuidora del Centro|ADMIN",
							"Distribuidora del Centro|SUPERVISOR",
							"Distribuidora del Centro|OPERATOR",
							"Distribuidora del Centro|OPERATOR",
							"Kiosco La Esquina|ADMIN",
							"Almacén Don Pepe|ADMIN");
		}

		@Test
		void onlyOnePersonSignsInWithACode() {
			assertThat(demoJdbc.queryForList("SELECT concat_ws('|', name, email, role) FROM app_user WHERE two_factor",
					String.class)).containsExactly("Dora Demo|codigo@distribuidora.example|OPERATOR");
		}

		@Test
		void everyUserHasTheDocumentedPassword() {
			var encoder = PasswordEncoderFactories.createDelegatingPasswordEncoder();

			assertThat(demoJdbc.queryForList("SELECT password_hash FROM app_user", String.class))
					.hasSize(40)
					.allMatch(hash -> encoder.matches("demo-password-2026", hash));
		}

		// Flyway skips an unchanged repeatable script, so the second run has to be done by hand.
		@Test
		void runningTheDemoScriptAgainLeavesTheSameRows() {
			var companies = demoJdbc.queryForList("SELECT * FROM company ORDER BY id");
			var users = demoJdbc.queryForList("SELECT * FROM app_user ORDER BY id");
			assertThat(users).hasSize(40);

			new ResourceDatabasePopulator(new ClassPathResource("db/demo/R__demo_data.sql")).execute(dataSource);

			assertThat(demoJdbc.queryForList("SELECT * FROM company ORDER BY id")).isEqualTo(companies);
			assertThat(demoJdbc.queryForList("SELECT * FROM app_user ORDER BY id")).isEqualTo(users);
		}

		@Test
		void loadsTheProductsOfTheDistributorAndTheKioskWithTheirMovement() {
			assertThat(demoJdbc.queryForList("""
					SELECT concat_ws('|', c.name, p.code, p.name, p.barcode, p.stock, m.type, m.quantity, m.resulting_stock, u.name)
					FROM product p JOIN company c ON c.id = p.company_id
					LEFT JOIN stock_movement m ON m.product_id = p.id
					LEFT JOIN app_user u ON u.id = m.user_id AND u.company_id = p.company_id
					WHERE c.cuit IN ('30710000014', '30710000022') AND p.code IN ('A-100', 'J-200', 'P-300', '001', '002')
					""", String.class))
					.containsExactlyInAnyOrder(
							"Distribuidora del Centro|A-100|Agua mineral 500 ml|2000000000015|470|INITIAL_STOCK|480|480|Carla Muestra",
							"Distribuidora del Centro|A-100|Agua mineral 500 ml|2000000000015|470|SHIPMENT_DISPATCHED|-10|470|Carla Muestra",
							"Distribuidora del Centro|J-200|Jugo de naranja 1 L|2000000000022|120|INITIAL_STOCK|120|120|Carla Muestra",
							"Distribuidora del Centro|P-300|Papas fritas 150 g|2000000000039|0",
							"Kiosco La Esquina|001|Agua chica|2000000000015|24|INITIAL_STOCK|24|24|Pedro Prueba",
							"Kiosco La Esquina|002|Caramelos sueltos|2000000000046|200|INITIAL_STOCK|200|200|Pedro Prueba");
		}

		@Test
		void pricesTheProductsOfTheDistributorAndPublishesTwo() {
			assertThat(demoJdbc.queryForList("""
					SELECT concat_ws('|', code, price, published) FROM product
					WHERE code IN ('A-100', 'J-200', 'P-300', '001', '002') ORDER BY code
					""", String.class))
					.containsExactly("001|f", "002|f", "A-100|850.00|t", "J-200|1900.00|t", "P-300|2300.00|f");
			assertThat(demoJdbc.queryForList("""
					SELECT concat_ws('|', p.code, n.type, n.name, n.old_price, n.new_price, n.visible, u.name)
					FROM catalog_change n JOIN product p ON p.id = n.product_id AND p.company_id = n.company_id
					JOIN app_user u ON u.id = n.user_id
					WHERE p.code IN ('A-100', 'J-200', 'P-300') ORDER BY p.code, n.id
					""", String.class))
					.containsExactly(
							"A-100|PRICE|Agua mineral 500 ml|850.00|f|Carla Muestra",
							"A-100|PUBLISHED|Agua mineral 500 ml|850.00|t|Carla Muestra",
							"J-200|PRICE|Jugo de naranja 1 L|1900.00|f|Carla Muestra",
							"J-200|PUBLISHED|Jugo de naranja 1 L|1900.00|t|Carla Muestra",
							"P-300|PRICE|Papas fritas 150 g|2300.00|f|Carla Muestra");
		}

		@Test
		void runningTheProductsScriptAgainLeavesTheSameRows() {
			var products = demoJdbc.queryForList("SELECT * FROM product ORDER BY id");
			var movements = demoJdbc.queryForList("SELECT * FROM stock_movement ORDER BY id");
			var notices = demoJdbc.queryForList("SELECT * FROM catalog_change ORDER BY id");
			assertThat(movements).hasSizeGreaterThan(5);
			assertThat(notices).hasSizeGreaterThan(5);

			new ResourceDatabasePopulator(new ClassPathResource("db/demo/R__demo_products.sql")).execute(dataSource);

			assertThat(demoJdbc.queryForList("SELECT * FROM product ORDER BY id")).isEqualTo(products);
			assertThat(demoJdbc.queryForList("SELECT * FROM stock_movement ORDER BY id")).isEqualTo(movements);
			assertThat(demoJdbc.queryForList("SELECT * FROM catalog_change ORDER BY id")).isEqualTo(notices);
		}

		@Test
		void loadsAShipmentOnItsWayToTheKiosk() {
			assertThat(demoJdbc.queryForList("""
					SELECT concat_ws('|', o.name, d.name, s.status, s.version, l.name, l.barcode, l.unit_price, l.sent_quantity,
					p.code, e.type, u.name, m.type, m.quantity)
					FROM shipment s JOIN company o ON o.id = s.origin_id JOIN company d ON d.id = s.destination_id
					JOIN shipment_line l ON l.shipment_id = s.id JOIN product p ON p.id = l.origin_product_id
					JOIN shipment_event e ON e.shipment_id = s.id JOIN app_user u ON u.id = e.user_id
					JOIN stock_movement m ON m.shipment_id = s.id AND m.product_id = p.id
					WHERE s.request_key = '00000000-0000-4000-8000-000000000001'
					""", String.class))
					.containsExactly("Distribuidora del Centro|Kiosco La Esquina|IN_TRANSIT|0|Agua mineral 500 ml|2000000000015"
							+ "|850.00|10|A-100|DISPATCHED|Carla Muestra|SHIPMENT_DISPATCHED|-10");
		}

		@Test
		void runningTheShipmentsScriptAgainLeavesTheSameRows() {
			var tables = List.of("shipment", "shipment_line", "shipment_event", "stock_movement", "product");
			var before = tables.stream().map(table -> demoJdbc.queryForList("SELECT * FROM " + table + " ORDER BY id")).toList();
			assertThat(before.getFirst()).hasSizeGreaterThan(12);

			runShipments();

			assertThat(tables.stream().map(table -> demoJdbc.queryForList("SELECT * FROM " + table + " ORDER BY id")).toList())
				.isEqualTo(before);
		}

		// A database that was already used may not have enough, and a failure would not let the application start.
		@ParameterizedTest
		@CsvSource({ "8, 0, 0, 8", "12, 3, 0, 12", "13, 3, 1, 3" })
		@Transactional
		void loadsTheShipmentOnlyIfThereIsEnough(int stock, int reserved, int shipments, int left) {
			demoJdbc.execute("TRUNCATE shipment CASCADE");
			demoJdbc.update("UPDATE product SET stock = ?, reserved = ? WHERE code = 'A-100'", stock, reserved);

			runShipments();

			for (String table : List.of("shipment", "shipment_line", "shipment_event", "stock_movement")) {
				assertThat(demoJdbc.queryForObject("SELECT count(*) FROM " + table, Integer.class)).as(table).isEqualTo(shipments);
			}
			assertThat(demoJdbc.queryForObject("SELECT stock FROM product WHERE code = 'A-100'", Integer.class)).isEqualTo(left);
		}

		private void runShipments() {
			new ResourceDatabasePopulator(new ClassPathResource("db/demo/R__demo_shipments.sql")).execute(dataSource);
		}

	}

}
