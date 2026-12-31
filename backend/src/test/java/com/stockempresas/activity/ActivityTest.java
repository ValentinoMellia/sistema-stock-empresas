package com.stockempresas.activity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import javax.sql.DataSource;

import jakarta.persistence.EntityManagerFactory;

import org.assertj.core.api.InstanceOfAssertFactories;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;

import com.stockempresas.AbstractApiTest;
import com.stockempresas.Browser;
import com.stockempresas.Browser.Answer;

/** Carla is the administrator of the distributor and Pedro of the kiosk, which buys from it. */
class ActivityTest extends AbstractApiTest {

	private static final String BARCODE = "2000000000015";

	@Autowired
	private EntityManagerFactory entityManagerFactory;

	@Autowired
	private DataSource dataSource;

	private Long kiosk;

	private Long pedroId;

	private Long water;

	private Browser pedro;

	@BeforeEach
	void signInBothCompanies() {
		jdbc.update("UPDATE app_user SET name = 'Carla Prueba' WHERE id = ?", userId);
		browser.signIn(EMAIL, PASSWORD);
		kiosk = insertCompany("Kiosco La Esquina", "30999999992");
		pedroId = insertUser(kiosk, "pedro@prueba.example", "ADMIN");
		jdbc.update("UPDATE app_user SET name = 'Pedro Prueba' WHERE id = ?", pedroId);
		pedro = signedIn("pedro@prueba.example");
		water = insertProduct(companyId, "WATER", "Agua mineral");
	}

	@Test
	void listsTheFourHistoriesFromTheNewestToTheOldest() {
		Long shipment = insertShipment(companyId, kiosk);
		Long shipped = insertShipmentEvent(shipment, "REJECTED", pedroId, "Llegó roto", at(4));
		Long purchase = insertPurchase(kiosk, companyId);
		Long asked = insertPurchaseEvent(purchase, "SENT", pedroId, null, at(3));
		Long moved = insertMovement(water, companyId, "CORRECTION", -2, "Se rompieron", userId, at(2));
		Long priced = insertCatalogChange(water, companyId, "PRICE", "100.00", "120.50", userId, at(1));

		var rows = content(browser.get("/api/v1/activity"));

		assertThat(rows).containsExactly(
				row(priced, "PRICE", "PRICE", "Carla Prueba", null, water, "Agua mineral", null, 100.0, 120.5, null, at(1)),
				row(moved, "MOVEMENT", "CORRECTION", "Carla Prueba", null, water, "Agua mineral", -2, null, null,
						"Se rompieron", at(2)),
				row(asked, "PURCHASE", "SENT", null, "Kiosco La Esquina", purchase, null, null, null, null, null, at(3)),
				row(shipped, "SHIPMENT", "REJECTED", null, "Kiosco La Esquina", shipment, null, null, null, null,
						"Llegó roto", at(4)));
		// The other side of the shipment and of the purchase sees them too, but not the products.
		assertThat(content(pedro.get("/api/v1/activity"))).extracting(row -> row.get("type"), row -> row.get("user"),
				row -> row.get("otherCompany"))
			.containsExactly(tuple("PURCHASE", "Pedro Prueba", null),
					tuple("SHIPMENT", "Pedro Prueba", null));
	}

	// The screen shows "Salió" once: the purchase also keeps the dispatch, as the shipment does.
	@Test
	void leavesOutPublishingWithdrawingAndTheDispatchOfThePurchase() {
		Long purchase = insertPurchase(kiosk, companyId);
		insertPurchaseEvent(purchase, "DISPATCHED", userId, null, at(1));
		insertCatalogChange(water, companyId, "PUBLISHED", null, "100.00", userId, at(1));
		insertCatalogChange(water, companyId, "WITHDRAWN", "100.00", null, userId, at(1));

		assertThat(content(browser.get("/api/v1/activity"))).isEmpty();
	}

	@Test
	void showsNothingOfAThirdCompany() {
		Long third = insertCompany("Mayorista Ajeno", "30999999993");
		Long stranger = insertUser(third, "otro@prueba.example", "ADMIN");
		Long product = insertProduct(third, "AJENO", "Producto ajeno");
		insertShipmentEvent(insertShipment(third, kiosk), "DISPATCHED", stranger, null, at(1));
		insertPurchaseEvent(insertPurchase(kiosk, third), "SENT", pedroId, null, at(1));
		insertMovement(product, third, "INITIAL_STOCK", 5, null, stranger, at(1));
		insertCatalogChange(product, third, "PRICE", "1.00", "2.00", stranger, at(1));

		assertThat(content(browser.get("/api/v1/activity"))).isEmpty();
	}

	@Test
	void showsTheDifferenceThatTheOtherCompanyAcceptedWithoutTheNameOfThePerson() {
		Long shipment = dispatch(10);
		count(shipment, 8);
		assertThat(browser.send("POST", "/api/v1/shipments/" + shipment + "/accept-difference", "{\"version\":1}")
			.status()).isEqualTo(200);

		var answer = pedro.get("/api/v1/activity");

		assertThat(answer.response().body()).doesNotContain("Carla");
		assertThat(content(answer)).filteredOn(row -> "DIFFERENCE_ACCEPTED".equals(row.get("action")))
			.singleElement()
			.satisfies(row -> assertThat(row).containsEntry("user", null)
				.containsEntry("otherCompany", "Distribuidora de prueba"));
		// The units that entered in the kiosk are also something the distributor did.
		assertThat(content(answer)).filteredOn(row -> "SHIPMENT_RECEIVED".equals(row.get("action")))
			.singleElement()
			.satisfies(row -> assertThat(row).containsEntry("user", null)
				.containsEntry("otherCompany", "Distribuidora de prueba")
				.containsEntry("quantity", 8));
	}

	@Test
	void showsTheStockThatReturnsWhenTheOtherCompanyRejectsTheShipment() {
		Long shipment = dispatch(10);
		assertThat(pedro.send("POST", "/api/v1/shipments/" + shipment + "/reject",
				"{\"version\":0,\"reason\":\"No lo pedimos\"}").status()).isEqualTo(200);

		var answer = browser.get("/api/v1/activity?size=100");

		assertThat(answer.response().body()).doesNotContain("Pedro");
		assertThat(content(answer)).filteredOn(row -> "SHIPMENT_RETURNED".equals(row.get("action")))
			.singleElement()
			.satisfies(row -> assertThat(row).containsEntry("type", "MOVEMENT")
				.containsEntry("user", null)
				.containsEntry("otherCompany", "Kiosco La Esquina")
				.containsEntry("quantity", 10));
	}

	@Test
	void doesNotRepeatOrLoseRowsBetweenPagesWithTheSameTime() {
		Long shipment = insertShipment(companyId, kiosk);
		var expected = new ArrayList<String>();
		for (int number = 0; number < 3; number++) {
			expected.add("MOVEMENT " + insertMovement(water, companyId, "INBOUND", 1, null, userId, at(1)));
			expected.add("SHIPMENT " + insertShipmentEvent(shipment, "DISPATCHED", userId, null, at(1)));
		}

		var seen = new ArrayList<String>();
		for (int page = 0; page < 3; page++) {
			var answer = browser.get("/api/v1/activity?size=2&page=" + page);
			content(answer).forEach(row -> seen.add(row.get("type") + " " + row.get("id")));
			assertThat(answer.body().get("page"))
				.isEqualTo(Map.of("size", 2, "number", page, "totalElements", 6, "totalPages", 3));
		}

		// By type and then by id, from the newest.
		assertThat(seen).containsExactly(expected.get(4), expected.get(2), expected.get(0), expected.get(5),
				expected.get(3), expected.get(1));
	}

	@Test
	void asksTheDatabaseTheSameForOneAndForFiftyRows() {
		insertMovement(water, companyId, "INBOUND", 1, null, userId, at(1));
		long one = queries(1);

		Long shipment = insertShipment(companyId, kiosk);
		for (int number = 2; number <= 50; number++) {
			insertShipmentEvent(shipment, "DISPATCHED", number % 2 == 0 ? userId : pedroId, null, at(1));
		}

		assertThat(queries(50)).isEqualTo(one);
	}

	@Test
	void hasOneOrderOnly() {
		var answer = browser.get("/api/v1/activity?sort=createdAt,asc");

		assertRejected(answer, "sort");
	}

	@Test
	void isForSupervisorsAndAdministratorsOfACompany() {
		insertUser(companyId, "oper@prueba.example", "OPERATOR");
		insertUser(companyId, "super@prueba.example", "SUPERVISOR");
		insertUser(null, "platform@prueba.example", "PLATFORM_ADMIN");

		assertThat(new Browser(port).get("/api/v1/activity").error()).isEqualTo("401 SESSION_REQUIRED");
		assertThat(signedIn("oper@prueba.example").get("/api/v1/activity").error()).isEqualTo("403 NOT_ALLOWED");
		assertThat(signedIn("platform@prueba.example").get("/api/v1/activity").error()).isEqualTo("403 NOT_ALLOWED");
		assertThat(signedIn("super@prueba.example").get("/api/v1/activity").status()).isEqualTo(200);
		assertThat(browser.get("/api/v1/activity").status()).isEqualTo(200);
	}

	@ParameterizedTest
	@CsvSource(delimiter = ';', value = { "?type=SHIPMENT; SHIPMENT SHIPMENT", "?type=PURCHASE; PURCHASE",
			"?type=MOVEMENT; MOVEMENT", "?type=PRICE; PRICE", "?userId={carla}; SHIPMENT MOVEMENT PRICE",
			"?userId={carla}&type=SHIPMENT; SHIPMENT", "?userId={carla}&type=PURCHASE; ''",
			// Somebody of the other company, and somebody who does not exist: the same empty list.
			"?userId={pedro}; ''", "?userId={pedro}&type=SHIPMENT; ''", "?userId=999999; ''",
			"?userId=&type=&from=&to=; SHIPMENT SHIPMENT PURCHASE MOVEMENT PRICE" })
	void filtersByPersonAndType(String query, String types) {
		Long shipment = insertShipment(companyId, kiosk);
		insertShipmentEvent(shipment, "DISPATCHED", userId, null, at(1));
		insertShipmentEvent(shipment, "RECEIVED", pedroId, null, at(2));
		insertPurchaseEvent(insertPurchase(kiosk, companyId), "SENT", pedroId, null, at(3));
		insertMovement(water, companyId, "INBOUND", 1, null, userId, at(4));
		insertCatalogChange(water, companyId, "PRICE", "1.00", "2.00", userId, at(5));

		var answer = browser.get("/api/v1/activity" + query.replace("{carla}", "" + userId).replace("{pedro}", "" + pedroId));

		assertThat(content(answer)).extracting(row -> row.get("type"))
			.containsExactly((Object[]) (types.isEmpty() ? new String[0] : types.split(" ")));
		assertThat(answer.body().get("page")).asInstanceOf(InstanceOfAssertFactories.MAP)
			.containsEntry("totalElements", content(answer).size());
	}

	// Both ends count, in each of the four histories.
	@ParameterizedTest
	@ValueSource(strings = { "SHIPMENT", "PURCHASE", "MOVEMENT", "PRICE" })
	void showsOnlyWhatHappenedBetweenTheTwoDates(String type) {
		var ids = new HashMap<Integer, Long>();
		Long shipment = insertShipment(companyId, kiosk);
		Long purchase = insertPurchase(kiosk, companyId);
		for (int days = 1; days <= 4; days++) {
			Instant when = daysAgo(days);
			ids.put(days, switch (type) {
				case "SHIPMENT" -> insertShipmentEvent(shipment, "DISPATCHED", userId, null, when);
				case "PURCHASE" -> insertPurchaseEvent(purchase, "SENT", userId, null, when);
				case "MOVEMENT" -> insertMovement(water, companyId, "INBOUND", 1, null, userId, when);
				default -> insertCatalogChange(water, companyId, "PRICE", "1.00", "2.00", userId, when);
			});
		}

		assertThat(ids("?from=" + daysAgo(3) + "&to=" + daysAgo(2))).containsExactly(ids.get(2), ids.get(3));
		// The three filters at once.
		assertThat(ids("?from=" + daysAgo(3) + "&to=" + daysAgo(2) + "&type=" + type + "&userId=" + userId))
			.containsExactly(ids.get(2), ids.get(3));
	}

	@Test
	void showsTheLastSevenDaysWhenNoDateIsChosen() {
		Long recent = movement(Duration.ZERO);
		Long limit = movement(Duration.ofDays(7));
		Long older = movement(Duration.ofDays(7).plusSeconds(1));
		Long oldest = movement(Duration.ofDays(20));

		assertThat(ids("")).containsExactly(recent, limit);
		// With only one date, the other one is today, or seven days before.
		assertThat(ids("?from=" + daysAgo(30))).containsExactly(recent, limit, older, oldest);
		assertThat(ids("?to=" + daysAgo(14))).containsExactly(oldest);
	}

	// The hour is for the change of clocks: 90 days can then last one hour more.
	@Test
	void takesUpToNinetyDaysAndOneHour() {
		Instant ninety = clock.instant().minus(Duration.ofDays(90));

		assertThat(browser.get("/api/v1/activity?from=" + ninety).status()).isEqualTo(200);
		assertThat(browser.get("/api/v1/activity?from=" + ninety.minus(Duration.ofHours(1))).status()).isEqualTo(200);
		assertRejected(browser.get("/api/v1/activity?from=" + ninety.minus(Duration.ofHours(1)).minusSeconds(1)),
				"from");
		assertRejected(browser.get("/api/v1/activity?from=" + daysAgo(91) + "&to=" + clock.instant()), "from");
	}

	@ParameterizedTest
	@CsvSource({ "from=2026-02-02T00:00:00Z&to=2026-02-01T00:00:00Z, from", "from=2999-01-01T00:00:00Z, from",
			"from=yesterday, from", "from=2026-02-01, from", "to=tomorrow, to",
			// Dates that the database cannot keep.
			"from=-999999999-01-01T00:00:00Z, from", "to=-999999999-01-01T00:00:00Z, to",
			"to=%2B999999999-01-01T00:00:00Z, to", "type=SALE, type", "userId=carla, userId" })
	void rejectsWhatItCannotFilterBy(String query, String field) {
		assertRejected(browser.get("/api/v1/activity?" + query), field);
	}

	// The table is held by another connection: without a limit in the server, the request would never end.
	@Test
	void answersBusyWhenTheDatabaseTakesTooLong() throws SQLException {
		try (var other = dataSource.getConnection()) {
			other.setAutoCommit(false);
			other.createStatement().execute("LOCK TABLE stock_movement IN ACCESS EXCLUSIVE MODE");

			var answer = CompletableFuture.supplyAsync(() -> browser.get("/api/v1/activity"))
				.orTimeout(12, TimeUnit.SECONDS)
				.join();

			assertThat(answer.error()).isEqualTo("503 BUSY");
		}
	}

	private long queries(int rows) {
		Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
		statistics.setStatisticsEnabled(true);
		statistics.clear();
		assertThat(content(browser.get("/api/v1/activity?size=100"))).hasSize(rows);
		return statistics.getPrepareStatementCount();
	}

	private Browser signedIn(String email) {
		var another = new Browser(port);
		assertThat(another.signIn(email, PASSWORD).status()).isEqualTo(200);
		return another;
	}

	@SuppressWarnings("unchecked")
	private List<Map<String, Object>> content(Answer answer) {
		assertThat(answer.status()).isEqualTo(200);
		return (List<Map<String, Object>>) answer.body().get("content");
	}

	@SuppressWarnings("unchecked")
	private void assertRejected(Answer answer, String field) {
		assertThat(answer.error()).isEqualTo("400 VALIDATION_ERROR");
		assertThat((List<Map<String, Object>>) answer.body().get("errors")).extracting(error -> error.get("field"))
			.containsExactly(field);
	}

	/** A row as the screen receives it, with every field, also the empty ones. */
	private Map<String, Object> row(Long id, String type, String action, String user, String otherCompany,
			Long targetId, String product, Integer quantity, Double oldPrice, Double newPrice, String reason,
			Instant createdAt) {
		var row = new HashMap<String, Object>();
		row.put("id", id.intValue());
		row.put("type", type);
		row.put("action", action);
		row.put("user", user);
		row.put("otherCompany", otherCompany);
		row.put("targetId", targetId.intValue());
		row.put("product", product);
		row.put("quantity", quantity);
		row.put("oldPrice", oldPrice);
		row.put("newPrice", newPrice);
		row.put("reason", reason);
		row.put("createdAt", createdAt.toString());
		return row;
	}

	private List<Long> ids(String query) {
		return content(browser.get("/api/v1/activity" + query)).stream()
			.map(row -> ((Number) row.get("id")).longValue())
			.toList();
	}

	private Long movement(Duration ago) {
		return insertMovement(water, companyId, "INBOUND", 1, null, userId, clock.instant().minus(ago));
	}

	private Instant daysAgo(int days) {
		return clock.instant().minus(Duration.ofDays(days));
	}

	private Instant at(int minutesAgo) {
		return clock.instant().minus(Duration.ofMinutes(minutesAgo));
	}

	/** Through the API: the units leave the stock of the distributor. */
	private Long dispatch(int quantity) {
		var answer = browser.sendWithHeader("Idempotency-Key", UUID.randomUUID().toString(), "POST", "/api/v1/shipments",
				"{\"destinationId\":" + kiosk + ",\"lines\":[{\"productId\":" + water + ",\"quantity\":" + quantity
						+ "}]}");
		assertThat(answer.status()).isEqualTo(201);
		return ((Number) answer.body().get("id")).longValue();
	}

	private void count(Long shipment, int arrived) {
		Long line = jdbc.queryForObject("SELECT id FROM shipment_line WHERE shipment_id = ?", Long.class, shipment);
		assertThat(pedro.send("POST", "/api/v1/shipments/" + shipment + "/count",
				"{\"version\":0,\"lines\":[{\"lineId\":" + line + ",\"quantity\":" + arrived
						+ ",\"reason\":\"MISSING\"}]}")
			.status()).isEqualTo(200);
	}

	private Long insertProduct(Long company, String code, String name) {
		return jdbc.queryForObject("""
				INSERT INTO product (company_id, code, name, barcode, stock, price)
				VALUES (?, ?, ?, ?, 100, 100) RETURNING id
				""", Long.class, company, code, name, BARCODE);
	}

	private Long insertShipment(Long origin, Long destination) {
		return jdbc.queryForObject("""
				INSERT INTO shipment (origin_id, destination_id, status, request_key, request_hash)
				VALUES (?, ?, 'IN_TRANSIT', gen_random_uuid(), repeat('0', 64)) RETURNING id
				""", Long.class, origin, destination);
	}

	private Long insertShipmentEvent(Long shipment, String type, Long user, String reason, Instant createdAt) {
		return jdbc.queryForObject("""
				INSERT INTO shipment_event (shipment_id, type, user_id, reason, created_at)
				VALUES (?, ?, ?, ?, ?) RETURNING id
				""", Long.class, shipment, type, user, reason, Timestamp.from(createdAt));
	}

	private Long insertPurchase(Long buyer, Long supplier) {
		return jdbc.queryForObject("""
				INSERT INTO purchase (buyer_id, supplier_id, status, request_key, request_hash)
				VALUES (?, ?, 'SENT', gen_random_uuid(), repeat('0', 64)) RETURNING id
				""", Long.class, buyer, supplier);
	}

	private Long insertPurchaseEvent(Long purchase, String type, Long user, String reason, Instant createdAt) {
		return jdbc.queryForObject("""
				INSERT INTO purchase_event (purchase_id, type, user_id, reason, created_at)
				VALUES (?, ?, ?, ?, ?) RETURNING id
				""", Long.class, purchase, type, user, reason, Timestamp.from(createdAt));
	}

	private Long insertMovement(Long product, Long company, String type, int quantity, String reason, Long user,
			Instant createdAt) {
		return jdbc.queryForObject("""
				INSERT INTO stock_movement (product_id, company_id, type, quantity, resulting_stock, reason,
				request_key, request_hash, user_id, created_at)
				VALUES (?, ?, ?, ?, 100, ?, gen_random_uuid(), repeat('0', 64), ?, ?) RETURNING id
				""", Long.class, product, company, type, quantity, reason, user, Timestamp.from(createdAt));
	}

	private Long insertCatalogChange(Long product, Long company, String type, String oldPrice, String newPrice,
			Long user, Instant createdAt) {
		return jdbc.queryForObject("""
				INSERT INTO catalog_change (company_id, product_id, type, name, old_price, new_price, visible,
				user_id, created_at)
				VALUES (?, ?, ?, 'Agua mineral', ?::numeric, ?::numeric, false, ?, ?) RETURNING id
				""", Long.class, company, product, type, oldPrice, newPrice, user, Timestamp.from(createdAt));
	}

}
