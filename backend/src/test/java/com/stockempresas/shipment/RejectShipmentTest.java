package com.stockempresas.shipment;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.stockempresas.AbstractApiTest;
import com.stockempresas.Browser;
import com.stockempresas.Browser.Answer;

/** Lucía sent 10 waters and 5 packs of chips to the kiosk of Pedro, who does not take them. */
class RejectShipmentTest extends AbstractApiTest {

	private static final String WATER = "2000000000015";

	private static final String CHIPS = "2000000000039";

	private static final String REASON = "No lo pedimos";

	/** What the two companies have while the shipment is on its way. */
	private static final String BEFORE = "WATER|90,CHIPS|45,CHICA|4";

	private static final String RETURNED = "WATER|100,CHIPS|50,CHICA|4";

	private Long kiosk;

	private Long pedroId;

	private Browser pedro;

	private Long water;

	private Long chips;

	private Long shipment;

	@BeforeEach
	void sendAShipment() {
		browser.signIn(EMAIL, PASSWORD);
		kiosk = insertCompany("Kiosco La Esquina", "30999999992");
		jdbc.update("UPDATE company SET type = 'RETAILER', sells_to_companies = false WHERE id = ?", kiosk);
		pedroId = insertUser(kiosk, "pedro@prueba.example", "OPERATOR");
		pedro = signedIn("pedro@prueba.example");
		water = insertProduct(companyId, "WATER", "Agua mineral", WATER, 100);
		chips = insertProduct(companyId, "CHIPS", "Papas fritas", CHIPS, 50);
		insertProduct(kiosk, "CHICA", "Agua chica", WATER, 4);
		shipment = dispatch(item(water, 10), item(chips, 5));
	}

	@Test
	void givesEverythingBackToTheSender() {
		jdbc.update("UPDATE product SET reserved = 3 WHERE id = ?", water);

		var answer = reject(body(0, REASON));

		assertThat(answer.status()).isEqualTo(200);
		assertThat(answer.body()).isEqualTo(pedro.get("/api/v1/shipments/" + shipment).body())
			.containsEntry("status", "REJECTED")
			.containsEntry("version", 1)
			.containsEntry("actions", List.of());
		for (Browser person : List.of(pedro, browser)) {
			assertThat(list(person.get("/api/v1/shipments/" + shipment), "events"))
				.extracting(event -> join(event.get("type"), event.get("reason")))
				.containsExactly("DISPATCHED|null", "REJECTED|" + REASON);
		}

		assertStock(RETURNED);
		assertThat(rows("SELECT reserved::text FROM product WHERE id = " + water)).containsExactly("3");
		assertThat(rows("""
				SELECT concat_ws('|', product_id, company_id, quantity, resulting_stock, user_id, shipment_id,
				num_nulls(reason, request_key, request_hash), created_at = '%s') FROM stock_movement
				WHERE type = 'SHIPMENT_RETURNED' ORDER BY product_id""".formatted(clock.instant())))
			.containsExactly(join(water, companyId, 10, 100, pedroId, shipment, 3, "t"),
					join(chips, companyId, 5, 50, pedroId, shipment, 3, "t"));
		assertThat(rows("""
				SELECT concat_ws('|', shipment_id, user_id, reason, created_at = '%s') FROM shipment_event
				WHERE type = 'REJECTED'""".formatted(clock.instant())))
			.containsExactly(join(shipment, pedroId, REASON, "t"));
		assertThat(rows("SELECT concat_ws('|', status, version) FROM shipment")).containsExactly("REJECTED|1");
		assertThat(rows("""
				SELECT id::text FROM shipment_line WHERE num_nulls(received_quantity, difference_reason,
				destination_product_id) < 3""")).isEmpty();
		assertThat(browser.get("/api/v1/products/" + water + "/movements").response().body())
			.contains("\"type\":\"SHIPMENT_RETURNED\",\"quantity\":10,\"resultingStock\":100");
	}

	// The sender did not accept that 8 arrived: the shipment is on its way again, and all of it goes back.
	@Test
	void givesBackWhatWasSentAndNotWhatWasCounted() {
		var counted = pedro.send("POST", "/api/v1/shipments/" + shipment + "/count",
				"{\"version\":0,\"lines\":[{\"lineId\":%d,\"quantity\":8,\"reason\":\"MISSING\"},{\"lineId\":%d,\"quantity\":0,\"reason\":\"DAMAGED\"}]}"
					.formatted(lineOf(water), lineOf(chips)));
		assertThat(counted.status()).isEqualTo(200);
		jdbc.update("UPDATE shipment SET status = 'IN_TRANSIT', version = 2");
		jdbc.update("INSERT INTO shipment_event (shipment_id, type, user_id, reason) VALUES (?, 'DIFFERENCE_REJECTED', ?, ?)",
				shipment, userId, "Salieron 10");

		assertThat(reject(body(2, REASON)).status()).isEqualTo(200);

		assertStock(RETURNED);
		assertThat(rows("SELECT quantity::text FROM stock_movement WHERE type = 'SHIPMENT_RETURNED' ORDER BY product_id"))
			.containsExactly("10", "5");
		assertThat(rows("SELECT concat_ws('|', received_quantity, difference_reason) FROM shipment_line ORDER BY id"))
			.containsExactlyInAnyOrder("8|MISSING", "0|DAMAGED");
		assertThat(rows("SELECT count(*)::text FROM shipment_count")).containsExactly("2");
	}

	@Test
	void givesItBackToAProductThatLostItsBarcodeAndItsPublication() {
		jdbc.update("UPDATE product SET barcode = NULL, published = false WHERE id = ?", water);

		assertThat(reject(body(0, REASON)).status()).isEqualTo(200);

		assertStock(RETURNED);
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			reason  | {"version":0}
			reason  | {"version":0,"reason":null}
			reason  | {"version":0,"reason":""}
			reason  | {"version":0,"reason":"   "}
			reason  | {"version":0,"reason":"dos\\nrenglones"}
			reason  | {"version":0,"reason":"nulo\\u0000"}
			version | {"reason":"No lo pedimos"}
			""")
	void namesTheWrongField(String field, String json) {
		assertRejected(reject(json), field);
		assertNothingChanged();
	}

	@Test
	void takesAReasonOfUpToFiveHundredCharactersWithoutTheSpacesAround() {
		assertRejected(reject(body(0, "a".repeat(501))), "reason");
		assertNothingChanged();

		assertThat(reject(body(0, "  " + "a".repeat(500) + "  ")).status()).isEqualTo(200);

		assertThat(rows("SELECT reason FROM shipment_event WHERE type = 'REJECTED'")).containsExactly("a".repeat(500));
	}

	@Test
	void letsOnlyTheReceiverReject() {
		insertUser(insertCompany("Almacén Don Pepe", "30999999993"), "marta@prueba.example", "ADMIN");
		insertUser(null, "platform@prueba.example", "PLATFORM_ADMIN");
		var marta = signedIn("marta@prueba.example");
		var visitor = new Browser(port);
		visitor.get("/api/v1/session");
		String json = body(0, REASON);

		assertThat(reject(browser, shipment, json).error()).isEqualTo("403 NOT_ALLOWED");
		for (Long number : List.of(shipment, 999_999L)) {
			assertThat(reject(marta, number, json).error()).isEqualTo("404 NOT_FOUND");
		}
		assertThat(reject(signedIn("platform@prueba.example"), shipment, json).error()).isEqualTo("403 NOT_ALLOWED");
		assertThat(reject(visitor, shipment, json).error()).isEqualTo("401 SESSION_REQUIRED");
		assertThat(pedro.sendWithoutCsrf("POST", "/api/v1/shipments/" + shipment + "/reject", json).error())
			.isEqualTo("403 INVALID_CSRF");
		assertNothingChanged();
	}

	@Test
	void saysThatTheOtherCompanyIsSuspendedOnlyToTheReceiver() {
		insertUser(insertCompany("Almacén Don Pepe", "30999999993"), "marta@prueba.example", "ADMIN");
		var marta = signedIn("marta@prueba.example");
		suspend(companyId);

		assertThat(reject(body(7, REASON)).error()).isEqualTo("409 OTHER_COMPANY_SUSPENDED");
		assertThat(reject(marta, shipment, body(0, REASON)).error()).isEqualTo("404 NOT_FOUND");

		jdbc.update("UPDATE company SET suspended_at = NULL, suspension_reason = NULL");
		suspend(kiosk);
		assertThat(reject(browser, shipment, body(0, REASON)).error()).isEqualTo("403 NOT_ALLOWED");
		assertNothingChanged();
	}

	@Test
	void refusesAnOldVersionBeforeLookingAtTheStatus() {
		assertThat(reject(body(0, REASON)).status()).isEqualTo(200);
		String before = stored();

		assertThat(reject(body(0, REASON)).error()).isEqualTo("409 VERSION_CONFLICT");
		assertThat(reject(body(1, REASON)).error()).isEqualTo("409 INVALID_STATUS");
		assertThat(stored()).isEqualTo(before);
	}

	@ParameterizedTest
	@ValueSource(strings = { "WITH_DIFFERENCES", "RECEIVED", "REJECTED", "CANCELLED" })
	void rejectsOnlyWhatIsOnItsWay(String status) {
		jdbc.update("UPDATE shipment SET status = ?", status);
		String before = stored();

		assertThat(reject(body(0, REASON)).error()).isEqualTo("409 INVALID_STATUS");
		assertThat(stored()).isEqualTo(before);
	}

	private Long dispatch(String... items) {
		var answer = browser.sendWithHeader("Idempotency-Key", UUID.randomUUID().toString(), "POST", "/api/v1/shipments",
				"{\"destinationId\":" + kiosk + ",\"lines\":[" + String.join(",", items) + "]}");
		assertThat(answer.status()).isEqualTo(201);
		return ((Number) answer.body().get("id")).longValue();
	}

	private String item(Long product, int quantity) {
		return "{\"productId\":" + product + ",\"quantity\":" + quantity + "}";
	}

	private Answer reject(String json) {
		return reject(pedro, shipment, json);
	}

	private Answer reject(Browser person, Long id, String json) {
		return person.send("POST", "/api/v1/shipments/" + id + "/reject", json);
	}

	private String body(int version, String reason) {
		return "{\"version\":" + version + ",\"reason\":\"" + reason + "\"}";
	}

	private Long lineOf(Long product) {
		return jdbc.queryForObject("SELECT id FROM shipment_line WHERE shipment_id = ? AND origin_product_id = ?", Long.class,
				shipment, product);
	}

	private Long insertProduct(Long company, String code, String name, String barcode, int stock) {
		return jdbc.queryForObject("""
				INSERT INTO product (company_id, code, name, barcode, stock) VALUES (?, ?, ?, ?, ?) RETURNING id
				""", Long.class, company, code, name, barcode, stock);
	}

	private void suspend(Long company) {
		jdbc.update("UPDATE company SET suspended_at = now(), suspension_reason = 'Falta de pago' WHERE id = ?", company);
	}

	private Browser signedIn(String email) {
		var another = new Browser(port);
		assertThat(another.signIn(email, PASSWORD).status()).isEqualTo(200);
		return another;
	}

	@SuppressWarnings("unchecked")
	private List<Map<String, Object>> list(Answer answer, String field) {
		return (List<Map<String, Object>>) answer.body().get(field);
	}

	private void assertRejected(Answer answer, String field) {
		assertThat(answer.error()).isEqualTo("400 VALIDATION_ERROR");
		assertThat(list(answer, "errors")).extracting(error -> error.get("field")).containsExactly(field);
	}

	private void assertNothingChanged() {
		assertStock(BEFORE);
		assertThat(returned()).isZero();
		assertThat(rows("SELECT concat_ws('|', status, version) FROM shipment")).containsExactly("IN_TRANSIT|0");
		assertThat(rows("SELECT type FROM shipment_event")).containsExactly("DISPATCHED");
	}

	/** Code and stock of every product of both companies. */
	private void assertStock(String expected) {
		assertThat(rows("SELECT concat_ws('|', code, stock) FROM product ORDER BY code LIKE 'AUTO-%', id"))
			.containsExactly(expected.split(","));
	}

	private int returned() {
		return jdbc.queryForObject("SELECT count(*) FROM stock_movement WHERE type = 'SHIPMENT_RETURNED'", Integer.class);
	}

	/** Everything that a refused rejection must not change. */
	private String stored() {
		return rows("""
				SELECT concat((SELECT string_agg(s::text, ',' ORDER BY id) FROM shipment s),
				(SELECT string_agg(e::text, ',' ORDER BY id) FROM shipment_event e),
				(SELECT string_agg(m::text, ',' ORDER BY id) FROM stock_movement m),
				(SELECT string_agg(p::text, ',' ORDER BY id) FROM product p))""").getFirst();
	}

	private List<String> rows(String sql) {
		return jdbc.queryForList(sql, String.class);
	}

	private String join(Object... values) {
		return Arrays.stream(values).map(String::valueOf).collect(Collectors.joining("|"));
	}

}
