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
	void hasEveryKindOfMovementAndTheStockIsTheirSum() {
		assertThat(jdbc.queryForList("SELECT DISTINCT type FROM stock_movement", String.class))
				.containsExactlyInAnyOrder("INITIAL_STOCK", "INBOUND", "OUTBOUND", "CORRECTION",
						"SHIPMENT_DISPATCHED", "SHIPMENT_RECEIVED", "SHIPMENT_RETURNED");
		assertThat(jdbc.queryForList("""
				SELECT c.name || ' ' || p.code FROM product p JOIN company c ON c.id = p.company_id
				LEFT JOIN stock_movement m ON m.product_id = p.id
				GROUP BY c.name, p.id HAVING p.stock <> coalesce(sum(m.quantity), 0)
				""", String.class)).isEmpty();
		// Each movement says what was left after it, read by date and also by id, as the history of a product does.
		for (String order : new String[] { "created_at, id", "id" }) {
			assertThat(jdbc.queryForList("SELECT product_id FROM (SELECT product_id, resulting_stock, "
					+ "sum(quantity) OVER (PARTITION BY product_id ORDER BY " + order + ") AS running "
					+ "FROM stock_movement) m WHERE resulting_stock <> running", Long.class)).as(order).isEmpty();
		}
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
	void hasAtLeastTwoPurchasesInEveryStatusAndOneIsOfTheSuspendedCompany() {
		assertThat(jdbc.queryForList("SELECT status FROM purchase GROUP BY status HAVING count(*) >= 2", String.class))
				.containsExactlyInAnyOrder("SENT", "ADJUSTED", "ACCEPTED", "ON_HOLD", "DISPATCHED", "REJECTED",
						"CANCELLED");
		assertThat(jdbc.queryForList("""
				SELECT p.status FROM purchase p JOIN company c ON c.id = p.buyer_id WHERE c.suspended_at IS NOT NULL
				""", String.class)).containsExactly("ACCEPTED");
		assertThat(count("purchase o WHERE o.version <> (SELECT count(*) - 1 FROM purchase_event e "
				+ "WHERE e.purchase_id = o.id)")).isZero();
	}

	// CANCELLED is not here: no action of the application leads to it.
	@Test
	void hasAtLeastTwoShipmentsInEveryCase() {
		assertThat(jdbc.queryForList("""
				SELECT what FROM (
					SELECT CASE
						WHEN s.status = 'IN_TRANSIT' AND EXISTS (SELECT 1 FROM shipment_event e
							WHERE e.shipment_id = s.id AND e.type = 'DIFFERENCE_REJECTED') THEN 'difference refused'
						WHEN s.status = 'RECEIVED' AND EXISTS (SELECT 1 FROM shipment_event e
							WHERE e.shipment_id = s.id AND e.type = 'DIFFERENCE_ACCEPTED') THEN 'difference accepted'
						ELSE s.status END AS what FROM shipment s) x
				GROUP BY what HAVING count(*) >= 2
				""", String.class))
				.containsExactlyInAnyOrder("IN_TRANSIT", "RECEIVED", "WITH_DIFFERENCES", "REJECTED",
						"difference accepted", "difference refused");
		assertThat(count("shipment WHERE purchase_id IS NOT NULL")).isGreaterThanOrEqualTo(2);
		assertThat(count("shipment WHERE purchase_id IS NULL")).isGreaterThanOrEqualTo(2);
		assertThat(count("shipment s WHERE s.version <> (SELECT count(*) - 1 FROM shipment_event e "
				+ "WHERE e.shipment_id = s.id)")).isZero();
		// A purchase is dispatched exactly when it has its shipment.
		assertThat(count("purchase o WHERE (o.status = 'DISPATCHED') <> EXISTS "
				+ "(SELECT 1 FROM shipment s WHERE s.purchase_id = o.id)")).isZero();
	}

	// Each row: who acted, and the companies that could be acting.
	@Test
	void everyPersonActsInTheirCompanyAndWithARoleThatAllowsIt() {
		assertThat(jdbc.queryForList("""
				SELECT e.type FROM purchase_event e JOIN purchase o ON o.id = e.purchase_id
				JOIN app_user u ON u.id = e.user_id
				WHERE u.company_id <> CASE
					WHEN e.type IN ('SENT', 'MODIFIED', 'ADJUSTMENT_CONFIRMED') THEN o.buyer_id
					WHEN e.type = 'CANCELLED' AND u.company_id = o.buyer_id THEN o.buyer_id
					ELSE o.supplier_id END
				""", String.class)).isEmpty();
		assertThat(jdbc.queryForList("""
				SELECT e.type FROM shipment_event e JOIN shipment s ON s.id = e.shipment_id
				JOIN app_user u ON u.id = e.user_id
				WHERE u.company_id <> CASE WHEN e.type IN ('DISPATCHED', 'DIFFERENCE_ACCEPTED', 'DIFFERENCE_REJECTED')
					THEN s.origin_id ELSE s.destination_id END
				""", String.class)).isEmpty();
		assertThat(jdbc.queryForList("""
				SELECT m.type FROM stock_movement m JOIN app_user u ON u.id = m.user_id
				LEFT JOIN shipment s ON s.id = m.shipment_id
				WHERE u.company_id NOT IN (m.company_id, coalesce(s.origin_id, m.company_id),
					coalesce(s.destination_id, m.company_id))
				OR m.type = 'CORRECTION' AND u.role = 'OPERATOR'
				""", String.class)).isEmpty();
		assertThat(count("catalog_change c JOIN app_user u ON u.id = c.user_id WHERE u.company_id <> c.company_id"))
				.isZero();
		assertThat(count("app_user WHERE role = 'PLATFORM_ADMIN'")).isZero();
	}

	@Test
	void theDatesGoInOrderAndNoneIsInTheFuture() {
		for (String table : new String[] { "company", "app_user", "product", "stock_movement", "catalog_change",
				"purchase", "purchase_event", "shipment", "shipment_event", "network" }) {
			assertThat(count(table + " WHERE created_at > now()")).as(table).isZero();
		}
		assertThat(count("purchase o JOIN purchase_event e ON e.purchase_id = o.id WHERE e.created_at < o.created_at"))
				.isZero();
		assertThat(count("shipment s JOIN shipment_event e ON e.shipment_id = s.id WHERE e.created_at < s.created_at"))
				.isZero();
		for (String kind : new String[] { "purchase", "shipment" }) {
			assertThat(jdbc.queryForList("SELECT " + kind + "_id FROM (SELECT " + kind + "_id, created_at, "
					+ "lag(created_at) OVER (PARTITION BY " + kind + "_id ORDER BY id) AS previous FROM " + kind
					+ "_event) e WHERE created_at < previous", Long.class)).as(kind).isEmpty();
		}
		assertThat(count("shipment s JOIN purchase o ON o.id = s.purchase_id JOIN purchase_event e "
				+ "ON e.purchase_id = o.id AND e.type <> 'DISPATCHED' WHERE e.created_at >= s.created_at")).isZero();
		// Something for "the last 7 days", and nothing older than two months.
		assertThat(count("stock_movement WHERE created_at > now() - interval '7 days'")).isPositive();
		assertThat(count("stock_movement WHERE created_at < now() - interval '60 days'")).isZero();
	}

	@Test
	void hasTwoNetworksWithEveryKindOfMemberAndNewsSeenAndUnseen() {
		assertThat(count("network")).isEqualTo(2);
		assertThat(jdbc.queryForList("SELECT DISTINCT status FROM network_member", String.class))
				.containsExactlyInAnyOrder("INVITED", "ACTIVE", "REJECTED", "LEFT");
		var news = "SELECT count(*) FROM network_member m JOIN network n ON n.id = m.network_id "
				+ "JOIN catalog_change c ON c.company_id = n.company_id AND c.visible "
				+ "WHERE m.status = 'ACTIVE' AND c.id ";
		assertThat(jdbc.queryForObject(news + "<= m.last_seen_id", Long.class)).isPositive();
		assertThat(jdbc.queryForObject(news + "> m.last_seen_id", Long.class)).isPositive();
	}

	// As NetworkService does: whoever accepts has seen every notice that was there before. The first member of
	// the distributor is one of the first demo rows, which do not change.
	@Test
	void eachNewMemberHasSeenTheNoticesFromBeforeItJoined() {
		assertThat(jdbc.queryForList("""
				SELECT member.name || ' ' || n.name || ' ' || m.status FROM network_member m
				JOIN network n ON n.id = m.network_id JOIN company member ON member.id = m.company_id
				JOIN company owner ON owner.id = n.company_id
				WHERE NOT (member.cuit = '30710000022' AND owner.cuit = '30710000014')
				AND m.last_seen_id <> CASE WHEN m.status IN ('ACTIVE', 'LEFT') THEN coalesce((
					SELECT max(c.id) FROM catalog_change c WHERE c.company_id = n.company_id
					AND c.created_at <= coalesce(m.since, m.invited_at)), 0) ELSE 0 END
				""", String.class)).isEmpty();
		var pedro = jdbc.queryForMap("""
				SELECT count(*) FILTER (WHERE c.id <= m.last_seen_id) AS seen,
				count(*) FILTER (WHERE c.id > m.last_seen_id) AS unseen
				FROM network_member m JOIN network n ON n.id = m.network_id
				JOIN app_user u ON u.company_id = m.company_id AND u.email = 'admin@kiosco.example'
				JOIN catalog_change c ON c.company_id = n.company_id AND c.visible
				WHERE m.status = 'ACTIVE'
				""");
		assertThat((long) pedro.get("seen")).isPositive();
		assertThat((long) pedro.get("unseen")).isPositive();
	}

	// So the activity of a company has more than one name in it.
	@Test
	void bothOperatorsOfACompanyHaveActed() {
		assertThat(jdbc.queryForList("""
				SELECT u.email FROM app_user u WHERE u.active AND u.email ~ '^operador2?@'
				AND EXISTS (SELECT 1 FROM app_user other WHERE other.company_id = u.company_id AND other.id <> u.id
					AND other.active AND other.email ~ '^operador2?@')
				AND NOT EXISTS (SELECT 1 FROM stock_movement WHERE user_id = u.id
					UNION ALL SELECT 1 FROM purchase_event WHERE user_id = u.id
					UNION ALL SELECT 1 FROM shipment_event WHERE user_id = u.id)
				""", String.class)).isEmpty();
		assertThat(jdbc.queryForObject("""
				SELECT count(*) FROM app_user u WHERE NOT u.active AND EXISTS (
					SELECT 1 FROM stock_movement WHERE user_id = u.id
					UNION ALL SELECT 1 FROM catalog_change WHERE user_id = u.id
					UNION ALL SELECT 1 FROM purchase_event WHERE user_id = u.id
					UNION ALL SELECT 1 FROM shipment_event WHERE user_id = u.id)
				""", Long.class)).isZero();
	}

	// A database that somebody has been using: the scripts neither fail nor bring anything back.
	@Test
	void runningTheScriptsOnAUsedDatabaseChangesNothing() {
		jdbc.update("DELETE FROM network_member");
		jdbc.update("UPDATE product SET stock = reserved, price = NULL, published = false");
		var before = DemoWorld.snapshot(jdbc);

		DemoWorld.runAll(dataSource);

		assertThat(DemoWorld.snapshot(jdbc)).isEqualTo(before);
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
