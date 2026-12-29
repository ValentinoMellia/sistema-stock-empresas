package com.stockempresas.shipment;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.stockempresas.AbstractApiTest;
import com.stockempresas.Browser;
import com.stockempresas.Browser.Answer;

/**
 * Lucía sent 10 waters, 5 packs of chips and 6 candies to the kiosk of Pedro. He counted 8 waters, all the chips
 * and no candy, and she has to answer. The kiosk already has 4 units of the same water with another name.
 */
class ResolveDifferenceTest extends AbstractApiTest {

	private static final String WATER = "2000000000015";

	private static final String CHIPS = "2000000000039";

	private static final String CANDY = "2000000000022";

	private static final String REASON = "Salieron 10, contalas de nuevo";

	/** What the two companies have until the difference is accepted. */
	private static final String BEFORE = "WATER|90,CHIPS|45,CANDY|14,CHICA|4";

	/** The 2 waters and the 6 candies are back, and the candy never gets a product in the kiosk. */
	private static final String ACCEPTED = "WATER|92,CHIPS|45,CANDY|20,CHICA|12,AUTO-0001|5";

	private Long kiosk;

	private Long pedroId;

	private Browser pedro;

	private Long water;

	private Long chips;

	private Long candy;

	private Long small;

	private Long shipment;

	@BeforeEach
	void countADifference() {
		browser.signIn(EMAIL, PASSWORD);
		kiosk = insertCompany("Kiosco La Esquina", "30999999992");
		pedroId = insertUser(kiosk, "pedro@prueba.example", "OPERATOR");
		pedro = signedIn("pedro@prueba.example");
		water = insertProduct(companyId, "WATER", "Agua mineral", WATER, 100);
		chips = insertProduct(companyId, "CHIPS", "Papas fritas", CHIPS, 50);
		candy = insertProduct(companyId, "CANDY", "Caramelos", CANDY, 20);
		small = insertProduct(kiosk, "CHICA", "Agua chica", WATER, 4);
		jdbc.update("UPDATE product SET price = 100 WHERE company_id = ?", companyId);
		shipment = dispatch(browser, kiosk, item(water, 10), item(chips, 5), item(candy, 6));
		count(pedro, shipment, 0, 8, 5, 0);
	}

	@AfterEach
	void stopCreatingFailures() {
		jdbc.execute("DROP FUNCTION IF EXISTS test_failure() CASCADE");
	}

	@Test
	void sendsItBackToBeCountedAgainAndKeepsTheFirstCount() {
		var answer = refuse(refusal(1, REASON));

		assertThat(answer.status()).isEqualTo(200);
		assertThat(answer.body()).isEqualTo(browser.get("/api/v1/shipments/" + shipment).body())
			.containsEntry("status", "IN_TRANSIT")
			.containsEntry("version", 2)
			.containsEntry("total", 2100.0)
			.containsEntry("actions", List.of());
		var seen = pedro.get("/api/v1/shipments/" + shipment);
		assertThat(seen.body()).containsEntry("actions", List.of("count", "reject"));
		assertThat(list(seen, "events")).extracting(event -> join(event.get("type"), event.get("reason")))
			.containsExactly("DISPATCHED|null", "COUNTED_WITH_DIFFERENCES|null", "DIFFERENCE_REJECTED|" + REASON);
		assertThat(rows("""
				SELECT concat_ws('|', shipment_id, user_id, reason, created_at = '%s') FROM shipment_event
				WHERE type = 'DIFFERENCE_REJECTED'""".formatted(clock.instant())))
			.containsExactly(join(shipment, userId, REASON, "t"));
		assertStock(BEFORE);
		assertThat(entered()).isZero();

		count(pedro, shipment, 2, 9, 5, 6);

		assertThat(rows("""
				SELECT concat_ws('|', c.event_id = (SELECT min(event_id) FROM shipment_count), quantity,
				coalesce(c.reason, '-')) FROM shipment_count c ORDER BY c.event_id, line_id"""))
			.containsExactly("t|8|MISSING", "t|5|-", "t|0|MISSING", "f|9|MISSING", "f|5|-", "f|6|-");
		assertThat(rows("SELECT received_quantity::text FROM shipment_line ORDER BY id")).containsExactly("9", "5", "6");
		assertStock(BEFORE);
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			reason  | {"version":1}
			reason  | {"version":1,"reason":null}
			reason  | {"version":1,"reason":"   "}
			reason  | {"version":1,"reason":"dos\\nrenglones"}
			version | {"reason":"Salieron 10"}
			""")
	void namesTheWrongFieldOfARefusal(String field, String json) {
		String before = stored();

		assertRejected(refuse(json), field);
		assertThat(stored()).isEqualTo(before);
	}

	@Test
	void takesAReasonOfUpToFiveHundredCharacters() {
		String before = stored();

		assertRejected(refuse(refusal(1, "a".repeat(501))), "reason");
		assertThat(stored()).isEqualTo(before);
		assertThat(refuse(refusal(1, "a".repeat(500))).status()).isEqualTo(200);
	}

	private Answer refuse(String json) {
		return answer(browser, shipment, "reject-difference", json);
	}

	/** Reasons are only for the refusals, and accepting ignores them: one body does for both. */
	private Answer answer(Browser person, Long id, String action, String json) {
		return person.send("POST", "/api/v1/shipments/" + id + "/" + action, json);
	}

	private String refusal(int version, String reason) {
		return "{\"version\":" + version + ",\"reason\":\"" + reason + "\"}";
	}

	private Long dispatch(Browser person, Long destination, String... items) {
		var answer = person.sendWithHeader("Idempotency-Key", UUID.randomUUID().toString(), "POST", "/api/v1/shipments",
				"{\"destinationId\":" + destination + ",\"lines\":[" + String.join(",", items) + "]}");
		assertThat(answer.status()).isEqualTo(201);
		return ((Number) answer.body().get("id")).longValue();
	}

	private String item(Long product, int quantity) {
		return "{\"productId\":" + product + ",\"quantity\":" + quantity + "}";
	}

	/** Counts the lines in their order. The reason goes only where something is missing. */
	private void count(Browser person, Long id, int version, int... quantities) {
		var sent = jdbc.queryForList("SELECT id, sent_quantity FROM shipment_line WHERE shipment_id = ? ORDER BY id", id);
		String[] counted = new String[quantities.length];
		for (int index = 0; index < quantities.length; index++) {
			counted[index] = "{\"lineId\":%s,\"quantity\":%d%s}".formatted(sent.get(index).get("id"), quantities[index],
					quantities[index] < (int) sent.get(index).get("sent_quantity") ? ",\"reason\":\"MISSING\"" : "");
		}
		assertThat(person.send("POST", "/api/v1/shipments/" + id + "/count",
				"{\"version\":" + version + ",\"lines\":[" + String.join(",", counted) + "]}").status()).isEqualTo(200);
	}

	private Long insertProduct(Long company, String code, String name, String barcode, int stock) {
		return jdbc.queryForObject("""
				INSERT INTO product (company_id, code, name, barcode, stock) VALUES (?, ?, ?, ?, ?) RETURNING id
				""", Long.class, company, code, name, barcode, stock);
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

	/** Code and stock of every product of both companies. The ones created while testing go last. */
	private void assertStock(String expected) {
		assertThat(rows("SELECT concat_ws('|', code, stock) FROM product ORDER BY code LIKE 'AUTO-%', id"))
			.containsExactly(expected.split(","));
	}

	/** How many times something entered or came back. */
	private int entered() {
		return jdbc.queryForObject("SELECT count(*) FROM stock_movement WHERE type IN ('SHIPMENT_RECEIVED', 'SHIPMENT_RETURNED')",
				Integer.class);
	}

	/** Everything that a refused operation must not change. */
	private String stored() {
		return rows("""
				SELECT concat((SELECT string_agg(s::text, ',' ORDER BY id) FROM shipment s),
				(SELECT string_agg(l::text, ',' ORDER BY id) FROM shipment_line l),
				(SELECT string_agg(e::text, ',' ORDER BY id) FROM shipment_event e),
				(SELECT string_agg(c::text, ',' ORDER BY event_id, line_id) FROM shipment_count c),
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
