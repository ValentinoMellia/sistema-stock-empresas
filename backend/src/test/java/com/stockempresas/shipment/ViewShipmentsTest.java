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
		var row = new HashMap<String, Object>();
		row.put("id", id.intValue());
		row.put("otherCompany", otherCompany);
		row.put("status", status);
		row.put("purchaseId", null);
		row.put("total", total);
		row.put("createdAt", createdAt.toString());
		return row;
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
