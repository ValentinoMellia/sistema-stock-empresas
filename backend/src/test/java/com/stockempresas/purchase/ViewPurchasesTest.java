package com.stockempresas.purchase;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import jakarta.persistence.EntityManagerFactory;

import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;

import com.stockempresas.Browser;
import com.stockempresas.Browser.Answer;

/** Besides the kiosk and the distributor there is a store, which buys and sells. */
class ViewPurchasesTest extends AbstractPurchaseTest {

	@Autowired
	private EntityManagerFactory entityManagerFactory;

	private Long store;

	@BeforeEach
	void insertAStore() {
		store = insertCompany("Almacén 100% Don_Pepe", "30999999993");
	}

	@Test
	void showsBothCompaniesTheSamePurchaseAndTheStockOnlyToTheSupplier() {
		var sent = pedro.sendWithHeader("Idempotency-Key", UUID.randomUUID().toString(), "POST", PURCHASES, """
				{"supplierId":%d,"lines":[{"productId":%d,"quantity":10,"seenPrice":1500},
				{"productId":%d,"quantity":5,"seenPrice":700}]}""".formatted(companyId, soda, chips));
		assertThat(sent.status()).isEqualTo(201);
		Long id = ((Number) sent.body().get("id")).longValue();
		String before = stored();

		var bought = detail(pedro, id);
		var sold = detail(browser, id);

		assertThat(bought).isEqualTo(sent.body()).containsEntry("side", "BOUGHT").containsEntry("total", 18500.0);
		assertThat(list(bought, "lines")).allSatisfy(
				line -> assertThat(line).containsEntry("stock", null).containsEntry("available", null));
		var expected = map();
		expected.putAll(bought);
		expected.put("side", "SOLD");
		expected.put("actions", List.of("accept", "adjust", "cancel", "reject"));
		var lines = list(bought, "lines");
		lines.getFirst().putAll(Map.of("stock", 100, "available", 80));
		lines.getLast().putAll(Map.of("stock", 50, "available", 50));
		assertThat(sold).isEqualTo(expected);
		assertThat(stored()).isEqualTo(before);
	}

	// Selling to others does not give the right to see the stock of the one it buys from.
	@ParameterizedTest
	@ValueSource(strings = { "SENT", "ADJUSTED", "ACCEPTED", "ON_HOLD", "DISPATCHED", "REJECTED", "CANCELLED" })
	void neverShowsTheStockToTheBuyer(String status) {
		jdbc.update("UPDATE company SET sells_to_companies = true WHERE id = ?", kiosk);
		jdbc.update("UPDATE app_user SET role = 'ADMIN' WHERE id = ?", pedroId);
		Long id = insertPurchase(kiosk, companyId, status, clock.instant());
		insertLine(id, soda, 10, 4);

		assertThat(list(detail(pedro, id), "lines")).singleElement()
			.satisfies(line -> assertThat(line).containsEntry("stock", null).containsEntry("available", null));
		assertThat(list(detail(browser, id), "lines")).singleElement()
			.satisfies(line -> assertThat(line).containsEntry("stock", 100).containsEntry("available", 80));
	}

	@Test
	void answersAThirdCompanyAsIfThePurchaseDidNotExist() {
		Long id = insertPurchase(kiosk, companyId, "SENT", clock.instant());
		insertUser(store, "marta@prueba.example", "ADMIN");
		var marta = signedIn("marta@prueba.example");

		assertNotFound(marta.get(PURCHASES + "/" + id));
		assertNotFound(marta.get(PURCHASES + "/999999"));
		for (String query : List.of("", "?side=BOUGHT", "?side=SOLD", q("" + id), q("Kiosco"), q("Distribuidora"))) {
			assertThat(content(marta, query)).isEmpty();
		}
		assertThat(rows("SELECT id::text FROM purchase")).containsExactly("" + id);
	}

	@Test
	void keepsWhatWasSeenWhenTheProductChanges() {
		Long id = insertPurchase(kiosk, companyId, "SENT", clock.instant());
		insertLine(id, soda, 10, null);
		var before = detail(pedro, id);

		jdbc.update("UPDATE product SET name = 'Otra', barcode = '96385074', price = 1, published = false WHERE id = ?", soda);

		assertThat(detail(pedro, id)).isEqualTo(before).containsEntry("total", 15000.0);
		assertThat(list(before, "lines").getFirst()).containsEntry("name", "Gaseosa")
			.containsEntry("barcode", "2000000000015").containsEntry("unitPrice", 1500.0);
		assertThat(content(pedro, "")).extracting(row -> row.get("total")).containsExactly(15000.0);
	}

	@ParameterizedTest
	@CsvSource(nullValues = "-", textBlock = """
			-, -, 18500.0
			6, 0, 9000.0
			10, 5, 18500.0
			0, 0, 0.0
			""")
	void addsWhatWasAcceptedOrElseWhatWasRequested(Integer sodas, Integer packs, double total) {
		Long id = insertPurchase(kiosk, companyId, sodas == null ? "SENT" : "ADJUSTED", clock.instant());
		insertLine(id, soda, 10, sodas);
		insertLine(id, chips, 5, packs);

		var detail = detail(pedro, id);

		assertThat(((Number) detail.get("total")).doubleValue()).isEqualTo(total);
		assertThat(list(detail, "lines")).extracting(line -> line.get("acceptedQuantity")).containsExactly(sodas, packs);
		assertThat(content(pedro, "")).extracting(row -> ((Number) row.get("total")).doubleValue()).containsExactly(total);
	}

	@Test
	void showsEveryEventWithItsReasonAndWhoDidIt() {
		Long id = insertPurchase(kiosk, companyId, "REJECTED", clock.instant());
		jdbc.update("""
				INSERT INTO purchase_event (purchase_id, type, user_id, reason) VALUES (?, 'SENT', ?, NULL),
				(?, 'REJECTED', ?, 'No llegó')""", id, pedroId, id, userId);

		assertThat(list(detail(pedro, id), "events"))
			.extracting(event -> join(event.get("type"), event.get("user"), event.get("reason")))
			.containsExactly("SENT|Pedro Prueba|null", "REJECTED|Lucía Prueba|No llegó");
	}

	@Test
	void showsTheNameOfASuspendedCompany() {
		Long id = insertPurchase(kiosk, companyId, "SENT", clock.instant());
		suspend(kiosk);

		assertThat(detail(browser, id)).containsEntry("buyer", "Kiosco La Esquina");
		assertThat(content(browser, q("esquina"))).extracting(row -> row.get("otherCompany"))
			.containsExactly("Kiosco La Esquina");
	}

	@Test
	void listsWhatWasBoughtAndSoldNewestFirst() {
		Long sold = insertPurchase(kiosk, companyId, "SENT", clock.instant().minusSeconds(60));
		insertLine(sold, soda, 10, null);
		Long bought = insertPurchase(companyId, store, "ACCEPTED", clock.instant());

		assertThat(content(browser, "")).containsExactly(
				map("id", bought.intValue(), "otherCompany", "Almacén 100% Don_Pepe", "status", "ACCEPTED", "shipmentStatus",
						null, "total", 0, "createdAt", clock.instant().toString()),
				map("id", sold.intValue(), "otherCompany", "Kiosco La Esquina", "status", "SENT", "shipmentStatus", null, "total",
						15000.0, "createdAt", clock.instant().minusSeconds(60).toString()));
		assertThat(content(pedro, "")).extracting(row -> row.get("otherCompany")).containsExactly("Distribuidora de prueba");
		assertThat(ids("?sort=createdAt,asc")).containsExactly(sold, bought);
		assertThat(ids("?sort=createdAt,desc")).containsExactly(bought, sold);
	}

	@Test
	void filtersBySideStatusAndTextAloneAndTogether() {
		Long byKiosk = insertPurchase(kiosk, companyId, "SENT", clock.instant().minusSeconds(3));
		Long byStore = insertPurchase(store, companyId, "ACCEPTED", clock.instant().minusSeconds(2));
		Long toStore = insertPurchase(companyId, store, "SENT", clock.instant().minusSeconds(1));

		assertThat(ids("?side=")).containsExactly(toStore, byStore, byKiosk);
		assertThat(ids("?side=SOLD")).containsExactly(byStore, byKiosk);
		assertThat(ids("?side=BOUGHT")).containsExactly(toStore);
		assertThat(ids("?status=SENT")).containsExactly(toStore, byKiosk);
		assertThat(ids(q("la esqui"))).containsExactly(byKiosk);
		assertThat(ids(q("%"))).containsExactly(toStore, byStore);
		assertThat(ids(q("_"))).containsExactly(toStore, byStore);
		assertThat(ids(q("  DON_PEPE  ") + "&side=SOLD&status=ACCEPTED")).containsExactly(byStore);
		assertThat(ids(q("Don_Pepe") + "&side=BOUGHT&status=ACCEPTED")).isEmpty();
		assertThat(ids(q("" + byKiosk))).containsExactly(byKiosk);
		assertThat(ids(q("" + byKiosk) + "&side=BOUGHT")).isEmpty();
		assertThat(ids(q("99999999999999999999999999"))).isEmpty();
		// The own company is in all of them, so searching it would find them all.
		assertThat(ids(q("Distribuidora"))).isEmpty();
	}

	@ParameterizedTest
	@ValueSource(strings = { "SENT", "ADJUSTED", "ACCEPTED", "ON_HOLD", "DISPATCHED", "REJECTED", "CANCELLED" })
	void filtersByEveryStatus(String status) {
		Long wanted = insertPurchase(kiosk, companyId, status, clock.instant());
		insertPurchase(kiosk, companyId, "SENT".equals(status) ? "ACCEPTED" : "SENT", clock.instant());

		assertThat(ids("?status=" + status)).containsExactly(wanted);
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			side   | side=BOTH
			status | status=LOST
			q      | q=%00
			page   | page=-1
			size   | size=101
			sort   | sort=total,asc
			sort   | sort=buyerId,asc
			sort   | sort=createdAt,up
			""")
	void namesTheWrongParameter(String field, String query) {
		assertRejected(browser.get(PURCHASES + "?" + query), field);
	}

	@Test
	void takesASearchOfUpTo160Characters() {
		assertThat(ids(q("a".repeat(160)))).isEmpty();
		assertRejected(browser.get(PURCHASES + q("a".repeat(161))), "q");
	}

	@Test
	void keepsTheOrderBetweenPagesWhenTheDatesTie() {
		var all = new ArrayList<Long>();
		for (int number = 0; number < 5; number++) {
			all.add(insertPurchase(kiosk, companyId, "SENT", clock.instant()));
		}

		var seen = new ArrayList<Long>();
		for (int page = 0; page < 3; page++) {
			seen.addAll(ids("?size=2&page=" + page));
		}

		assertThat(seen).containsExactlyElementsOf(all);
		assertThat(browser.get(PURCHASES + "?size=2").body().get("page"))
			.isEqualTo(Map.of("size", 2, "number", 0, "totalElements", 5, "totalPages", 3));
	}

	@Test
	void asksTheDatabaseTheSameForOneAndForFiftyPurchases() {
		insertPurchaseOfACompany(1);
		String path = PURCHASES + "?size=100&q=Mayorista";
		long one = queries(browser, path, "content", 1);

		for (int number = 2; number <= 50; number++) {
			insertPurchaseOfACompany(number);
		}

		assertThat(queries(browser, path, "content", 50)).isEqualTo(one);
		assertThat(list(browser.get(path).body(), "content")).extracting(row -> row.get("shipmentStatus"))
			.containsOnly("IN_TRANSIT");
	}

	// The supplier is the one that asks for more: it also sees the stock.
	@Test
	void asksTheDatabaseTheSameForOneAndForFiftyLines() {
		Long id = insertPurchase(kiosk, companyId, "DISPATCHED", clock.instant());
		insertLine(id, soda, 1, null);
		insertEvent(id, pedroId);
		Long shipment = insertShipment(id, kiosk);
		insertShipmentEvent(shipment, pedroId);
		long one = queries(browser, PURCHASES + "/" + id, "lines", 1);

		for (int number = 2; number <= 50; number++) {
			insertLine(id, insertProduct(companyId, "P-" + number, "Producto", null, 1, "1.00", true), 1, null);
			insertEvent(id, insertUser(kiosk, "persona" + number + "@prueba.example", "OPERATOR"));
			insertShipmentEvent(shipment, insertUser(kiosk, "otra" + number + "@prueba.example", "OPERATOR"));
		}

		assertThat(queries(browser, PURCHASES + "/" + id, "lines", 50)).isEqualTo(one);
		assertThat(list(detail(browser, id), "events")).hasSize(100);
	}

	@Test
	void asksForASessionOfACompany() {
		Long id = insertPurchase(kiosk, companyId, "SENT", clock.instant());
		insertUser(null, "platform@prueba.example", "PLATFORM_ADMIN");
		var platform = signedIn("platform@prueba.example");

		for (String path : List.of(PURCHASES, PURCHASES + "/" + id)) {
			assertThat(new Browser(port).get(path).error()).isEqualTo("401 SESSION_REQUIRED");
			assertThat(platform.get(path).error()).isEqualTo("403 NOT_ALLOWED");
			assertThat(pedro.get(path).status()).isEqualTo(200);
		}
	}

	private Map<String, Object> detail(Browser person, Long id) {
		var answer = person.get(PURCHASES + "/" + id);
		assertThat(answer.status()).isEqualTo(200);
		return answer.body();
	}

	private List<Map<String, Object>> content(Browser person, String query) {
		Answer answer = person.get(PURCHASES + query);
		assertThat(answer.status()).isEqualTo(200);
		return list(answer.body(), "content");
	}

	private List<Long> ids(String query) {
		return content(browser, query).stream().map(row -> ((Number) row.get("id")).longValue()).toList();
	}

	private String q(String text) {
		return "?q=" + URLEncoder.encode(text, StandardCharsets.UTF_8);
	}

	/** The statements that Hibernate prepares to answer, including the ones of the session. */
	private long queries(Browser person, String path, String field, int rows) {
		Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
		statistics.setStatisticsEnabled(true);
		statistics.clear();
		assertThat(list(person.get(path).body(), field)).hasSize(rows);
		return statistics.getPrepareStatementCount();
	}

	/** Everything that looking must not change. */
	private String stored() {
		return jdbc.queryForObject("""
				SELECT concat((SELECT string_agg(p::text, ',') FROM purchase p), (SELECT string_agg(l::text, ',')
				FROM purchase_line l), (SELECT string_agg(e::text, ',') FROM purchase_event e),
				(SELECT string_agg(p::text, ',' ORDER BY id) FROM product p))""", String.class);
	}

	private void insertPurchaseOfACompany(int number) {
		Long company = insertCompany("Mayorista " + number, "3000000" + (1000 + number));
		Long purchase = insertPurchase(company, companyId, "DISPATCHED", clock.instant());
		insertLine(purchase, soda, 1, null);
		insertShipment(purchase, company);
	}

	private Long insertShipment(Long purchase, Long buyer) {
		return jdbc.queryForObject("""
				INSERT INTO shipment (origin_id, destination_id, status, purchase_id, request_key, request_hash)
				VALUES (?, ?, 'IN_TRANSIT', ?, ?, repeat('0', 64)) RETURNING id
				""", Long.class, companyId, buyer, purchase, UUID.randomUUID());
	}

	private void insertShipmentEvent(Long shipment, Long user) {
		jdbc.update("INSERT INTO shipment_event (shipment_id, type, user_id) VALUES (?, 'DISPATCHED', ?)", shipment, user);
	}

	private Long insertPurchase(Long buyer, Long supplier, String status, Instant createdAt) {
		return jdbc.queryForObject("""
				INSERT INTO purchase (buyer_id, supplier_id, status, request_key, request_hash, created_at)
				VALUES (?, ?, ?, ?, repeat('0', 64), ?) RETURNING id
				""", Long.class, buyer, supplier, status, UUID.randomUUID(), Timestamp.from(createdAt));
	}

	private void insertLine(Long purchase, Long product, int requested, Integer accepted) {
		jdbc.update("""
				INSERT INTO purchase_line (purchase_id, supplier_id, product_id, name, barcode, unit_price,
				requested_quantity, accepted_quantity)
				SELECT ?, company_id, id, name, barcode, price, ?, ? FROM product WHERE id = ?
				""", purchase, requested, accepted, product);
	}

	private void insertEvent(Long purchase, Long user) {
		jdbc.update("INSERT INTO purchase_event (purchase_id, type, user_id) VALUES (?, 'MODIFIED', ?)", purchase, user);
	}

}
