package com.stockempresas;

import static org.assertj.core.api.Assertions.assertThat;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.ActiveProfiles;

/** The demo world: the data of the R__demo_world_*.sql files, loaded over the first demo rows. */
@ActiveProfiles("demo")
class DemoWorldTest extends AbstractMigrationTest {

	@Autowired
	DataSource dataSource;

	@Test
	void hasTwelveCompaniesFourOfThemSelling() {
		assertThat(count("company")).isEqualTo(12);
		assertThat(count("company WHERE sells_to_companies")).isEqualTo(4);
		assertThat(jdbc.queryForList("SELECT name FROM company WHERE suspended_at IS NOT NULL", String.class))
				.containsExactly("Almacén La Tranquera");
	}

	@Test
	void hasFortyPeopleWithTheThreeRolesAndTwoDeactivated() {
		assertThat(count("app_user")).isEqualTo(40);
		assertThat(jdbc.queryForList("SELECT DISTINCT role FROM app_user ORDER BY role", String.class))
				.containsExactly("ADMIN", "OPERATOR", "SUPERVISOR");
		assertThat(jdbc.queryForList("SELECT email FROM app_user WHERE NOT active ORDER BY email", String.class))
				.containsExactly("operador2@canada.example", "operador@faro.example");
		// Every company keeps someone who can administer it.
		assertThat(count("company c WHERE NOT EXISTS (SELECT 1 FROM app_user u WHERE u.company_id = c.id "
				+ "AND u.role = 'ADMIN' AND u.active)")).isZero();
	}

	@Test
	void hasOnePendingInvitationThatNobodyKnowsHowToOpen() {
		assertThat(jdbc.queryForList("""
				SELECT concat_ws('|', email, role) FROM user_invitation WHERE used_at IS NULL AND expires_at > now()
				""", String.class)).containsExactly("nuevo@sur.example|OPERATOR");
		// A hash of a random value, never of anything written in the repository.
		assertThat(jdbc.queryForObject("SELECT token_hash ~ '^[0-9a-f]{64}$' FROM user_invitation", Boolean.class))
				.isTrue();
	}

	@Test
	void everyCompanyThatSellsHasFifteenProductsAndTheOthersEight() {
		assertThat(jdbc.queryForList("""
				SELECT c.name FROM company c LEFT JOIN product p ON p.company_id = c.id AND p.code NOT LIKE 'AUTO-%'
				GROUP BY c.id HAVING count(p.id) <> CASE WHEN c.sells_to_companies THEN 15 ELSE 8 END
				""", String.class)).isEmpty();
		assertThat(count("product WHERE barcode = '2000000000015'")).isGreaterThanOrEqualTo(4);
		assertThat(count("product WHERE stock = 0")).isPositive();
		assertThat(count("product WHERE price IS NULL")).isPositive();
		assertThat(count("product WHERE NOT published AND price IS NOT NULL")).isPositive();
		assertThat(jdbc.queryForList("SELECT DISTINCT type FROM catalog_change", String.class))
				.containsExactlyInAnyOrder("PRICE", "PUBLISHED", "WITHDRAWN");
		assertThat(count("catalog_change WHERE new_price > old_price")).isPositive();
		assertThat(count("catalog_change WHERE new_price < old_price")).isPositive();
	}

	@Test
	void whatIsReservedIsWhatTheOpenPurchasesKeep() {
		assertThat(jdbc.queryForList("""
				SELECT p.code FROM product p LEFT JOIN (
					SELECT l.product_id, sum(l.accepted_quantity) AS units FROM purchase_line l
					JOIN purchase o ON o.id = l.purchase_id WHERE o.status IN ('ACCEPTED', 'ADJUSTED')
					GROUP BY l.product_id) r ON r.product_id = p.id
				WHERE p.reserved <> coalesce(r.units, 0)
				""", String.class)).isEmpty();
		assertThat(count("product WHERE reserved > 0")).isPositive();
	}

	@Test
	void runningTheWorldScriptsAgainLeavesTheSameRows() {
		var before = DemoWorld.snapshot(jdbc);

		DemoWorld.runAll(dataSource);

		assertThat(DemoWorld.snapshot(jdbc)).isEqualTo(before);
	}

	private long count(String from) {
		return jdbc.queryForObject("SELECT count(*) FROM " + from, Long.class);
	}

}
