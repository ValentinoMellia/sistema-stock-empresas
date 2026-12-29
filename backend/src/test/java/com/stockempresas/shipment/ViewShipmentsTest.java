package com.stockempresas.shipment;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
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

import com.stockempresas.AbstractApiTest;
import com.stockempresas.Browser;
import com.stockempresas.Browser.Answer;

/** Lucía works in the distributor, which sends, and Pedro in the kiosk, which receives and does not sell. */
class ViewShipmentsTest extends AbstractApiTest {

	@Autowired
	private EntityManagerFactory entityManagerFactory;

	private Long kiosk;

	private Long store;

	private Long soda;

	@BeforeEach
	void signInWithAKioskAndAStore() {
		browser.signIn(EMAIL, PASSWORD);
		kiosk = insertCompany("Kiosco La Esquina", "30999999992");
		jdbc.update("UPDATE company SET type = 'RETAILER', sells_to_companies = false WHERE id = ?", kiosk);
		insertUser(kiosk, "pedro@prueba.example", "ADMIN");
		store = insertCompany("Almacén 100% Don_Pepe", "30999999993");
		soda = insertProduct(companyId, "SODA", "Gaseosa", "2000000000015", "1500.00");
	}

	@Test
	void listsWhatWasSentAndReceivedNewestFirst() {
		Long sent = insertShipment(companyId, kiosk, "IN_TRANSIT", clock.instant().minusSeconds(60));
		insertLine(sent, companyId, kiosk, soda, "1500.00", 10);
		Long received = insertShipment(store, companyId, "RECEIVED", clock.instant());

		assertThat(content(list(""))).containsExactly(
				row(received, "Almacén 100% Don_Pepe", "RECEIVED", null, clock.instant()),
				row(sent, "Kiosco La Esquina", "IN_TRANSIT", 15000.0, clock.instant().minusSeconds(60)));
		assertThat(ids("?sort=createdAt,asc")).containsExactly(sent, received);
		assertThat(jdbc.queryForList("SELECT id FROM shipment ORDER BY id", Long.class)).containsExactly(sent, received);
	}

	@Test
	void filtersBySideStatusAndTextAloneAndTogether() {
		Long toKiosk = insertShipment(companyId, kiosk, "IN_TRANSIT", clock.instant().minusSeconds(3));
		Long toStore = insertShipment(companyId, store, "RECEIVED", clock.instant().minusSeconds(2));
		Long fromStore = insertShipment(store, companyId, "IN_TRANSIT", clock.instant().minusSeconds(1));

		assertThat(ids("?side=")).containsExactly(fromStore, toStore, toKiosk);
		assertThat(ids("?side=SENT")).containsExactly(toStore, toKiosk);
		assertThat(ids("?side=RECEIVED")).containsExactly(fromStore);
		assertThat(ids("?status=IN_TRANSIT")).containsExactly(fromStore, toKiosk);
		assertThat(ids(q("la esqui"))).containsExactly(toKiosk);
		assertThat(ids(q("DON_PEPE"))).containsExactly(fromStore, toStore);
		assertThat(ids(q("%"))).containsExactly(fromStore, toStore);
		assertThat(ids(q("_"))).containsExactly(fromStore, toStore);
		assertThat(ids(q("  Don_Pepe  ") + "&side=SENT&status=RECEIVED")).containsExactly(toStore);
		assertThat(ids(q("Don_Pepe") + "&side=RECEIVED&status=RECEIVED")).isEmpty();
		assertThat(ids(q("" + toKiosk))).containsExactly(toKiosk);
		assertThat(ids(q("" + toKiosk) + "&side=RECEIVED")).isEmpty();
		assertThat(ids(q("99999999999999999999999999"))).isEmpty();
		// The own company is in all of them, so searching it would find them all.
		assertThat(ids(q("Distribuidora"))).isEmpty();
	}

	@ParameterizedTest
	@ValueSource(strings = { "IN_TRANSIT", "WITH_DIFFERENCES", "RECEIVED", "REJECTED", "CANCELLED" })
	void filtersByEveryStatus(String status) {
		Long wanted = insertShipment(companyId, kiosk, status, clock.instant());
		insertShipment(companyId, kiosk, "IN_TRANSIT".equals(status) ? "RECEIVED" : "IN_TRANSIT", clock.instant());

		assertThat(content(list("?status=" + status))).extracting(row -> (String) row.get("status")).containsExactly(status);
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
			sort   | sort=createdAt,up
			""")
	void namesTheWrongParameter(String field, String query) {
		var answer = list("?" + query);

		assertThat(answer.error()).isEqualTo("400 VALIDATION_ERROR");
		assertThat((List<?>) answer.body().get("errors")).extracting(error -> (String) ((Map<?, ?>) error).get("field"))
			.containsExactly(field);
	}

	@Test
	void takesASearchOfUpTo160Characters() {
		assertThat(content(list(q("a".repeat(160))))).isEmpty();

		var answer = list(q("a".repeat(161)));

		assertThat(answer.error()).isEqualTo("400 VALIDATION_ERROR");
		assertThat((List<?>) answer.body().get("errors")).extracting(error -> (String) ((Map<?, ?>) error).get("field"))
			.containsExactly("q");
	}

	@Test
	void showsNothingToAThirdCompany() {
		Long sent = insertShipment(companyId, kiosk, "IN_TRANSIT", clock.instant());
		insertUser(store, "marta@prueba.example", "ADMIN");
		var marta = signedIn("marta@prueba.example");

		for (String query : List.of("", "?side=SENT", "?side=RECEIVED", q("" + sent), q("Kiosco"), q("Distribuidora"))) {
			assertThat(content(marta.get("/api/v1/shipments" + query))).isEmpty();
		}
	}

	@Test
	void keepsTheOrderBetweenPagesWhenTheDatesTie() {
		var all = new ArrayList<Long>();
		for (int number = 0; number < 5; number++) {
			all.add(insertShipment(companyId, kiosk, "IN_TRANSIT", clock.instant()));
		}

		var seen = new ArrayList<Long>();
		for (int page = 0; page < 3; page++) {
			seen.addAll(ids("?size=2&page=" + page));
		}

		assertThat(seen).containsExactlyElementsOf(all);
		assertThat(list("?size=2").body().get("page"))
			.isEqualTo(Map.of("size", 2, "number", 0, "totalElements", 5, "totalPages", 3));
	}

	@Test
	void showsTheNameOfASuspendedCompanyAndFindsIt() {
		Long sent = insertShipment(companyId, kiosk, "IN_TRANSIT", clock.instant());
		suspend(kiosk);

		assertThat(content(list(""))).extracting(row -> row.get("otherCompany")).containsExactly("Kiosco La Esquina");
		assertThat(ids(q("esquina"))).containsExactly(sent);
	}

	@Test
	void addsTheTotalOfTheLinesThatHaveAPrice() {
		Long chips = insertProduct(companyId, "CHIPS", "Papas", null, null);
		Long all = insertShipment(companyId, kiosk, "IN_TRANSIT", clock.instant().minusSeconds(2));
		insertLine(all, companyId, kiosk, soda, "1500.00", 10);
		insertLine(all, companyId, kiosk, chips, "700.00", 5);
		Long mixed = insertShipment(companyId, kiosk, "IN_TRANSIT", clock.instant().minusSeconds(1));
		insertLine(mixed, companyId, kiosk, soda, "1500.00", 2);
		insertLine(mixed, companyId, kiosk, chips, null, 5);
		Long none = insertShipment(companyId, kiosk, "IN_TRANSIT", clock.instant());
		insertLine(none, companyId, kiosk, chips, null, 5);

		assertThat(content(list(""))).extracting(row -> row.get("total")).containsExactly(null, 3000.0, 18500.0);
	}

	@Test
	void asksTheDatabaseTheSameForOneAndForFiftyShipments() {
		insertShipmentWithALine(1);
		long one = queries("/api/v1/shipments?size=100&q=Mayorista", 1);

		for (int number = 2; number <= 50; number++) {
			insertShipmentWithALine(number);
		}

		assertThat(queries("/api/v1/shipments?size=100&q=Mayorista", 50)).isEqualTo(one);
	}

	@Test
	void letsAnOperatorOfACompanyThatDoesNotSellLook() {
		Long sent = insertShipment(companyId, kiosk, "IN_TRANSIT", clock.instant());
		jdbc.update("UPDATE app_user SET role = 'OPERATOR'");

		assertThat(ids("")).containsExactly(sent);
		assertThat(content(signedIn("pedro@prueba.example").get("/api/v1/shipments"))).hasSize(1);
	}

	@Test
	void asksForASessionOfACompany() {
		insertShipment(companyId, kiosk, "IN_TRANSIT", clock.instant());
		insertUser(null, "platform@prueba.example", "PLATFORM_ADMIN");

		assertThat(new Browser(port).get("/api/v1/shipments").error()).isEqualTo("401 SESSION_REQUIRED");
		assertThat(signedIn("platform@prueba.example").get("/api/v1/shipments").error()).isEqualTo("403 NOT_ALLOWED");
	}

	@Test
	void showsBothCompaniesTheSameShipment() {
		Long theirs = insertProduct(kiosk, "COCA", "Coca grande", "2000000000015", "2000.00");
		insertProduct(store, "OTHER", "Cola del almacén", "2000000000015", null);
		var sent = dispatch("{\"destinationId\":%d,\"lines\":[{\"productId\":%d,\"quantity\":10}]}".formatted(kiosk, soda));
		Long id = ((Number) sent.body().get("id")).longValue();
		Long line = jdbc.queryForObject("SELECT id FROM shipment_line", Long.class);
		Long event = jdbc.queryForObject("SELECT id FROM shipment_event", Long.class);
		String before = stored();

		var mine = detail(browser, id);
		var received = detail(signedIn("pedro@prueba.example"), id);

		var expected = map("id", id.intValue(), "side", "SENT", "origin", "Distribuidora de prueba", "destination",
				"Kiosco La Esquina", "status", "IN_TRANSIT", "purchaseId", null, "total", 15000.0, "createdAt",
				clock.instant().toString(), "version", 0, "actions", List.of(), "lines",
				List.of(line(line, "Gaseosa", null, "2000000000015", 1500.0, 10)), "events",
				List.of(map("id", event.intValue(), "type", "DISPATCHED", "user", "Lucía Prueba", "reason", null,
						"createdAt", clock.instant().toString())));
		assertThat(mine).isEqualTo(expected);
		expected.put("side", "RECEIVED");
		expected.put("actions", List.of("count", "reject"));
		expected.put("lines", List.of(line(line, "Gaseosa", "Coca grande", "2000000000015", 1500.0, 10)));
		assertThat(received).isEqualTo(expected);
		assertThat(stored()).isEqualTo(before);
		assertThat(theirs).isNotEqualTo(soda);
	}

	@Test
	void givesNoOwnNameWithoutAProductOfTheReceiverOrWithoutABarcode() {
		insertProduct(companyId, "MINE", "Sin código", null, null);
		insertProduct(kiosk, "NONE", "Otro sin código", null, null);
		insertProduct(store, "OTHER", "Cola del almacén", "2000000000015", null);
		Long id = insertShipment(companyId, kiosk, "IN_TRANSIT", clock.instant());
		insertLine(id, companyId, kiosk, soda, "1500.00", 10);
		insertLine(id, companyId, kiosk, jdbc.queryForObject("SELECT id FROM product WHERE code = 'MINE'", Long.class),
				null, 1);

		assertThat(lines(detail(signedIn("pedro@prueba.example"), id))).extracting(line -> line.get("ownName"))
			.containsExactly(null, null);
	}

	@Test
	void showsTheStoredCountAndTheReason() {
		Long id = insertShipment(companyId, kiosk, "REJECTED", clock.instant());
		insertLine(id, companyId, kiosk, soda, "1500.00", 10);
		jdbc.update("UPDATE shipment_line SET received_quantity = 8, difference_reason = 'DAMAGED'");
		jdbc.update("""
				INSERT INTO shipment_event (shipment_id, type, user_id, reason) VALUES (?, 'DISPATCHED', ?, NULL),
				(?, 'REJECTED', ?, 'Llegó roto')""", id, userId, id, userId);

		var detail = detail(browser, id);

		assertThat(lines(detail).getFirst()).containsEntry("receivedQuantity", 8).containsEntry("differenceReason", "DAMAGED");
		assertThat((List<?>) detail.get("events")).extracting(event -> (String) ((Map<?, ?>) event).get("type"))
			.containsExactly("DISPATCHED", "REJECTED");
		assertThat((List<?>) detail.get("events")).extracting(event -> (String) ((Map<?, ?>) event).get("reason"))
			.containsExactly(null, "Llegó roto");
	}

	@Test
	void keepsTheDeliveryNoteWhenTheProductChanges() {
		Long id = insertShipment(companyId, kiosk, "IN_TRANSIT", clock.instant());
		insertLine(id, companyId, kiosk, soda, "1500.00", 10);
		var before = detail(browser, id);

		jdbc.update("UPDATE product SET name = 'Otra', barcode = '96385074', price = 1 WHERE id = ?", soda);

		assertThat(detail(browser, id)).isEqualTo(before);
		assertThat(lines(before).getFirst()).containsEntry("name", "Gaseosa").containsEntry("barcode", "2000000000015")
			.containsEntry("unitPrice", 1500.0);
	}

	@Test
	void answersAThirdCompanyAsIfTheShipmentDidNotExist() {
		Long id = insertShipment(companyId, kiosk, "IN_TRANSIT", clock.instant());
		insertUser(store, "marta@prueba.example", "ADMIN");
		var marta = signedIn("marta@prueba.example");

		for (Long number : List.of(id, 999_999L)) {
			var answer = marta.get("/api/v1/shipments/" + number);
			assertThat(answer.error()).isEqualTo("404 NOT_FOUND");
			assertThat(answer.body()).containsEntry("detail", "No lo encontramos.").containsEntry("data", null);
		}
		assertThat(jdbc.queryForObject("SELECT count(*) FROM shipment", Long.class)).isEqualTo(1);
	}

	@Test
	void showsTheNameOfASuspendedCompanyInTheDetail() {
		Long id = insertShipment(companyId, kiosk, "IN_TRANSIT", clock.instant());
		suspend(kiosk);

		assertThat(detail(browser, id)).containsEntry("destination", "Kiosco La Esquina");
	}

	@ParameterizedTest
	@CsvSource(nullValues = "-", value = { "IN_TRANSIT, count reject, -",
			"WITH_DIFFERENCES, -, accept-difference reject-difference", "RECEIVED, -, -", "REJECTED, -, -",
			"CANCELLED, -, -" })
	void offersToEachSideWhatItCanDo(String status, String receiver, String sender) {
		Long id = insertShipment(companyId, kiosk, status, clock.instant());
		var pedro = signedIn("pedro@prueba.example");

		assertThat(detail(pedro, id)).containsEntry("actions", receiver == null ? List.of() : List.of(receiver.split(" ")));
		assertThat(detail(browser, id)).containsEntry("actions", sender == null ? List.of() : List.of(sender.split(" ")));

		suspend(companyId);
		assertThat(detail(pedro, id)).containsEntry("actions", List.of());
		jdbc.update("UPDATE company SET suspended_at = NULL, suspension_reason = NULL");
		suspend(kiosk);
		assertThat(detail(browser, id)).containsEntry("actions", List.of());
	}

	@ParameterizedTest
	@CsvSource(nullValues = "-", textBlock = """
			1500.00, 700.00, 18500.0
			1500.00, -, 15000.0
			-, -, -
			""")
	void addsTheTotalInTheDetail(String sodaPrice, String chipsPrice, Double total) {
		Long chips = insertProduct(companyId, "CHIPS", "Papas", null, null);
		Long id = insertShipment(companyId, kiosk, "IN_TRANSIT", clock.instant());
		insertLine(id, companyId, kiosk, soda, sodaPrice, 10);
		insertLine(id, companyId, kiosk, chips, chipsPrice, 5);

		assertThat(detail(browser, id)).containsEntry("total", total);
	}

	@Test
	void asksTheDatabaseTheSameForOneAndForFiftyLines() {
		insertProduct(kiosk, "COCA", "Coca grande", "2000000000015", null);
		Long id = insertShipment(companyId, kiosk, "IN_TRANSIT", clock.instant());
		insertLine(id, companyId, kiosk, soda, "1500.00", 10);
		jdbc.update("INSERT INTO shipment_event (shipment_id, type, user_id) VALUES (?, 'DISPATCHED', ?)", id, userId);
		var pedro = signedIn("pedro@prueba.example");
		long one = queries(pedro, id, 1);

		for (int number = 2; number <= 50; number++) {
			Long product = insertProduct(companyId, "P-" + number, "Producto", "77900000" + (1000 + number), null);
			insertLine(id, companyId, kiosk, product, "1.00", 1);
			jdbc.update("INSERT INTO shipment_event (shipment_id, type, user_id) VALUES (?, 'DISPATCHED', ?)", id, userId);
		}

		assertThat(queries(pedro, id, 50)).isEqualTo(one);
	}

	@Test
	void asksForASessionOfACompanyToSeeOne() {
		Long id = insertShipment(companyId, kiosk, "IN_TRANSIT", clock.instant());
		insertUser(null, "platform@prueba.example", "PLATFORM_ADMIN");
		jdbc.update("UPDATE app_user SET role = 'OPERATOR' WHERE role = 'ADMIN'");

		assertThat(new Browser(port).get("/api/v1/shipments/" + id).error()).isEqualTo("401 SESSION_REQUIRED");
		assertThat(signedIn("platform@prueba.example").get("/api/v1/shipments/" + id).error()).isEqualTo("403 NOT_ALLOWED");
		assertThat(detail(signedIn("pedro@prueba.example"), id)).containsEntry("side", "RECEIVED");
	}

	private Answer dispatch(String json) {
		var answer = browser.sendWithHeader("Idempotency-Key", UUID.randomUUID().toString(), "POST", "/api/v1/shipments",
				json);
		assertThat(answer.status()).isEqualTo(201);
		return answer;
	}

	private Map<String, Object> detail(Browser person, Long id) {
		var answer = person.get("/api/v1/shipments/" + id);
		assertThat(answer.status()).isEqualTo(200);
		return answer.body();
	}

	@SuppressWarnings("unchecked")
	private List<Map<String, Object>> lines(Map<String, Object> detail) {
		return (List<Map<String, Object>>) detail.get("lines");
	}

	private Map<String, Object> line(Long id, String name, String ownName, String barcode, Double price, int sent) {
		return map("id", id.intValue(), "name", name, "ownName", ownName, "barcode", barcode, "unitPrice", price,
				"sentQuantity", sent, "receivedQuantity", null, "differenceReason", null);
	}

	/** Such as Map.of, which does not take nulls. */
	private Map<String, Object> map(Object... pairs) {
		var map = new HashMap<String, Object>();
		for (int index = 0; index < pairs.length; index += 2) {
			map.put((String) pairs[index], pairs[index + 1]);
		}
		return map;
	}

	/** Everything that looking must not change. */
	private String stored() {
		return jdbc.queryForObject("""
				SELECT concat((SELECT string_agg(s::text, ',') FROM shipment s), (SELECT string_agg(l::text, ',')
				FROM shipment_line l), (SELECT string_agg(e::text, ',') FROM shipment_event e),
				(SELECT string_agg(p::text, ',' ORDER BY id) FROM product p))""", String.class);
	}

	private long queries(Browser person, Long id, int lines) {
		Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
		statistics.setStatisticsEnabled(true);
		statistics.clear();
		assertThat(lines(detail(person, id))).hasSize(lines);
		return statistics.getPrepareStatementCount();
	}

	private Answer list(String query) {
		return browser.get("/api/v1/shipments" + query);
	}

	private String q(String text) {
		return "?q=" + URLEncoder.encode(text, StandardCharsets.UTF_8);
	}

	@SuppressWarnings("unchecked")
	private List<Map<String, Object>> content(Answer answer) {
		assertThat(answer.status()).isEqualTo(200);
		return (List<Map<String, Object>>) answer.body().get("content");
	}

	private List<Long> ids(String query) {
		return content(list(query)).stream().map(row -> ((Number) row.get("id")).longValue()).toList();
	}

	private Map<String, Object> row(Long id, String otherCompany, String status, Double total, Instant createdAt) {
		return map("id", id.intValue(), "otherCompany", otherCompany, "status", status, "purchaseId", null, "total", total,
				"createdAt", createdAt.toString());
	}

	/** The statements that Hibernate prepares to answer, including the ones of the session. */
	private long queries(String path, int rows) {
		Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
		statistics.setStatisticsEnabled(true);
		statistics.clear();
		assertThat(content(browser.get(path))).hasSize(rows);
		return statistics.getPrepareStatementCount();
	}

	private void insertShipmentWithALine(int number) {
		Long company = insertCompany("Mayorista " + number, "3000000" + (1000 + number));
		insertLine(insertShipment(companyId, company, "IN_TRANSIT", clock.instant()), companyId, company, soda, "1500.00", 1);
	}

	private Long insertShipment(Long origin, Long destination, String status, Instant createdAt) {
		return jdbc.queryForObject("""
				INSERT INTO shipment (origin_id, destination_id, status, request_key, request_hash, created_at)
				VALUES (?, ?, ?, ?, repeat('0', 64), ?) RETURNING id
				""", Long.class, origin, destination, status, UUID.randomUUID(), Timestamp.from(createdAt));
	}

	private void insertLine(Long shipment, Long origin, Long destination, Long product, String price, int quantity) {
		jdbc.update("""
				INSERT INTO shipment_line (shipment_id, origin_id, destination_id, origin_product_id, name, barcode,
				unit_price, sent_quantity)
				SELECT ?, ?, ?, id, name, barcode, ?::numeric, ? FROM product WHERE id = ?
				""", shipment, origin, destination, price, quantity, product);
	}

	private Long insertProduct(Long company, String code, String name, String barcode, String price) {
		return jdbc.queryForObject("""
				INSERT INTO product (company_id, code, name, barcode, stock, price) VALUES (?, ?, ?, ?, 100, ?::numeric)
				RETURNING id
				""", Long.class, company, code, name, barcode, price);
	}

	private void suspend(Long company) {
		jdbc.update("UPDATE company SET suspended_at = now(), suspension_reason = 'Falta de pago' WHERE id = ?", company);
	}

	private Browser signedIn(String email) {
		var another = new Browser(port);
		assertThat(another.signIn(email, PASSWORD).status()).isEqualTo(200);
		return another;
	}

}
