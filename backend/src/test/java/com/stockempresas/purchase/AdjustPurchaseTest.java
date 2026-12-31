package com.stockempresas.purchase;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.logging.LogLevel;
import org.springframework.boot.logging.LoggingSystem;
import org.springframework.boot.test.system.CapturedOutput;

import com.stockempresas.Browser;
import com.stockempresas.Browser.Answer;

/** Lucía can only send 6 of the 10 sodas and none of the chips. Pedro confirms it. */
class AdjustPurchaseTest extends AbstractAnswerTest {

	private static final String ADJUSTED = "SODA|300|6|0,CHIPS|50|0|0";

	@Test
	void reservesOnlyWhatIsOfferedAndNothingElseWhenItIsConfirmed() {
		var adjusted = adjust(0, item(chips, 0), item(soda, 6));

		assertThat(adjusted.status()).isEqualTo(200);
		assertThat(adjusted.body()).isEqualTo(browser.get(PURCHASES + "/" + purchase).body())
			.containsEntry("status", "ADJUSTED")
			.containsEntry("version", 1)
			.containsEntry("total", 9000.0)
			.containsEntry("actions", List.of("cancel"));
		assertThat(list(adjusted.body(), "lines"))
			.extracting(line -> join(line.get("requestedQuantity"), line.get("acceptedQuantity"), line.get("available")))
			.containsExactly("10|6|294", "5|0|50");
		assertProducts(ADJUSTED);
		assertPurchase("ADJUSTED|1");
		assertAccepted("6", "0");
		assertReservedIsWhatWasAccepted();

		var confirmed = confirm(pedro, 1);

		assertThat(confirmed.status()).isEqualTo(200);
		assertThat(confirmed.body()).isEqualTo(pedro.get(PURCHASES + "/" + purchase).body())
			.containsEntry("status", "ACCEPTED")
			.containsEntry("version", 2)
			.containsEntry("total", 9000.0)
			.containsEntry("actions", List.of("cancel"));
		assertProducts(ADJUSTED);
		assertPurchase("ACCEPTED|2");
		assertAccepted("6", "0");
		assertThat(rows("""
				SELECT concat_ws('|', type, user_id, reason IS NULL, created_at = '%s') FROM purchase_event
				ORDER BY id""".formatted(clock.instant())))
			.containsExactly(join("SENT", pedroId, "t", "t"), join("ADJUSTED", userId, "t", "t"),
					join("ADJUSTMENT_CONFIRMED", pedroId, "t", "t"));
		assertThat(rows("SELECT id::text FROM stock_movement")).isEmpty();
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			lines             | SODA:6
			lines             | SODA:6,SODA:6
			lines             | SODA:6,CHIPS:5,CHIPS:5
			lines             | SODA:6,OTHER:5
			lines             | SODA:6,CHIPS:5,OTHER:1
			lines             | SODA:0,CHIPS:0
			lines[1].quantity | SODA:10,CHIPS:6
			lines[0].quantity | SODA:-1,CHIPS:5
			lines[0].quantity | SODA:null,CHIPS:5
			lines[1].productId | SODA:6,null:5
			""")
	void namesTheWrongLine(String field, String lines) {
		Long other = insertProduct(companyId, "OTHER", "Otro", null, 10, "1.00", true);
		String items = List.of(lines.split(","))
			.stream()
			.map(line -> "{\"productId\":" + line.replace(":", ",\"quantity\":") + "}")
			.collect(Collectors.joining(","))
			.replace("SODA", "" + soda)
			.replace("CHIPS", "" + chips)
			.replace("OTHER", "" + other);

		assertRejected(adjust(0, items), field);

		jdbc.update("DELETE FROM product WHERE id = ?", other);
		assertNothingChanged();
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			adjust             | lines    | {"version":0}
			adjust             | lines    | {"version":0,"lines":[]}
			adjust             | lines[0] | {"version":0,"lines":[null]}
			confirm-adjustment | version  | {}
			""")
	void namesTheWrongField(String action, String field, String json) {
		assertRejected(act("adjust".equals(action) ? browser : pedro, purchase, action, json), field);
		assertNothingChanged();
	}

	@Test
	void asksForAVersionAndForUpToAHundredLines() {
		assertRejected(act(browser, purchase, "adjust", "{\"lines\":[" + item(soda, 6) + "," + item(chips, 0) + "]}"),
				"version");
		// The amount goes first: the lines are wrong too, and nobody looks at them.
		assertRejected(adjust(0, IntStream.range(0, 101).mapToObj(number -> item(soda, -1)).toArray(String[]::new)), "lines");
		assertNothingChanged();
	}

	@Test
	void reservesNothingAndNamesEveryProductThatIsNotEnough() {
		jdbc.update("UPDATE product SET stock = 2");

		var answer = adjust(0, item(soda, 6), item(chips, 3));

		assertThat(answer.error()).isEqualTo("409 NOT_ENOUGH_STOCK");
		assertThat(answer.body()).containsEntry("data", Map.of("products", List.of(shortage(soda, 6), shortage(chips, 3))));
		assertProducts("SODA|2|0|0,CHIPS|2|0|0");
		assertPurchase("SENT|0");
		assertAccepted("-", "-");

		// A line with nothing does not need stock.
		jdbc.update("UPDATE product SET stock = 0 WHERE id = ?", chips);
		assertThat(adjust(0, item(soda, 2), item(chips, 0)).status()).isEqualTo(200);
		assertProducts("SODA|2|2|0,CHIPS|0|0|0");
	}

	@Test
	void letsOnlyTheSupplierAdjustAndOnlyTheBuyerConfirm() {
		insertUser(insertCompany("Almacén Don Pepe", "30999999993"), "marta@prueba.example", "ADMIN");
		insertUser(null, "platform@prueba.example", "PLATFORM_ADMIN");
		var marta = signedIn("marta@prueba.example");
		var platform = signedIn("platform@prueba.example");

		assertRefusesTheOthers("adjust", offer(0), pedro, marta, platform);
		assertNothingChanged();

		assertThat(adjust(0, item(soda, 6), item(chips, 0)).status()).isEqualTo(200);
		String before = stored();
		assertRefusesTheOthers("confirm-adjustment", version(1), browser, marta, platform);
		assertThat(stored()).isEqualTo(before);
	}

	@Test
	void asksOnlyTheSupplierToKeepSelling() {
		jdbc.update("UPDATE company SET sells_to_companies = false WHERE id = ?", companyId);
		assertThat(act(browser, purchase, "adjust", offer(0)).error()).isEqualTo("403 COMPANY_DOES_NOT_SELL");
		assertNothingChanged();

		jdbc.update("UPDATE company SET sells_to_companies = true WHERE id = ?", companyId);
		assertThat(act(browser, purchase, "adjust", offer(0)).status()).isEqualTo(200);
		assertThat(pedro.get(PURCHASES + "/" + purchase).body()).containsEntry("actions", List.of("cancel", "confirm-adjustment"));
		assertThat(confirm(pedro, 1).status()).isEqualTo(200);
	}

	@Test
	void waitsWhileTheOtherCompanyIsSuspended() {
		suspend(kiosk);
		assertThat(act(browser, purchase, "adjust", offer(7)).error()).isEqualTo("409 OTHER_COMPANY_SUSPENDED");
		jdbc.update("UPDATE company SET suspended_at = NULL, suspension_reason = NULL");
		assertThat(act(browser, purchase, "adjust", offer(0)).status()).isEqualTo(200);

		suspend(companyId);

		assertThat(confirm(pedro, 7).error()).isEqualTo("409 OTHER_COMPANY_SUSPENDED");
		assertThat(pedro.get(PURCHASES + "/" + purchase).body()).containsEntry("actions", List.of());
		assertPurchase("ADJUSTED|1");
		assertProducts(ADJUSTED);
	}

	// The status goes before the lines, which are wrong here.
	@Test
	void refusesAnOldVersionBeforeLookingAtTheStatusAndTheLines() {
		assertThat(act(browser, purchase, "adjust", offer(0)).status()).isEqualTo(200);
		assertThat(adjust(0, item(soda, 99)).error()).isEqualTo("409 VERSION_CONFLICT");
		assertThat(adjust(1, item(soda, 99)).error()).isEqualTo("409 INVALID_STATUS");
		assertThat(confirm(pedro, 0).error()).isEqualTo("409 VERSION_CONFLICT");
		assertThat(confirm(pedro, 1).status()).isEqualTo(200);
		String before = stored();

		assertThat(confirm(pedro, 1).error()).isEqualTo("409 VERSION_CONFLICT");
		assertThat(confirm(pedro, 2).error()).isEqualTo("409 INVALID_STATUS");
		assertThat(stored()).isEqualTo(before);
	}

	@ParameterizedTest
	@ValueSource(strings = { "INSERT ON purchase_event", "UPDATE ON purchase" })
	void leavesNoTraceWhenAStepFails(String when) {
		failOn(when, "true", "SELECT count(*) FROM purchase_line WHERE accepted_quantity IS NOT NULL");
		assertThat(act(browser, purchase, "adjust", offer(0)).error()).isEqualTo("500 UNEXPECTED_ERROR");
		assertThat(probe()).isEqualTo("2");
		assertNothingChanged();
		stopFailing();
		assertThat(act(browser, purchase, "adjust", offer(0)).status()).isEqualTo(200);

		String before = stored();
		failOn(when, "true", "SELECT count(*) FROM purchase_event");
		assertThat(confirm(pedro, 1).error()).isEqualTo("500 UNEXPECTED_ERROR");
		assertThat(probe()).isEqualTo(when.startsWith("INSERT") ? "2" : "3");
		assertThat(stored()).isEqualTo(before);
		stopFailing();
		assertThat(confirm(pedro, 1).status()).isEqualTo(200);
	}

	@Test
	void reservesOnceWhenSomeoneAcceptsAndSomeoneAdjustsAtOnce() {
		var carla = anotherSeller();

		var answers = overlapping("SELECT id FROM purchase FOR UPDATE", () -> accept(0),
				() -> act(carla, purchase, "adjust", offer(0)));

		assertOneWon(answers);
		boolean accepted = answers.getFirst().status() == 200;
		assertProducts(accepted ? RESERVED : ADJUSTED);
		assertPurchase(accepted ? "ACCEPTED|1" : "ADJUSTED|1");
		assertEvents("SENT", accepted ? "ACCEPTED" : "ADJUSTED");
	}

	@Test
	void searchesTheSameForTwoAndForFiftyLines(CapturedOutput output, @Autowired LoggingSystem logging) {
		String[] many = new String[50];
		String[] offers = new String[50];
		for (int number = 0; number < 50; number++) {
			Long product = insertProduct(companyId, "P-" + number, "Producto", null, 5, "1.00", true);
			many[number] = line(product, 2, "1.00");
			offers[number] = item(product, 1);
		}
		Long large = send(many);

		logging.setLogLevel("org.hibernate.SQL", LogLevel.DEBUG);
		try {
			int start = output.toString().length();
			assertThat(adjust(0, item(soda, 6), item(chips, 1)).status()).isEqualTo(200);
			assertThat(confirm(pedro, 1).status()).isEqualTo(200);
			int middle = output.toString().length();
			assertThat(act(browser, large, "adjust", body(0, offers)).status()).isEqualTo(200);
			assertThat(act(pedro, large, "confirm-adjustment", version(1)).status()).isEqualTo(200);

			long two = searches(output.toString().substring(start, middle));
			assertThat(two).isPositive();
			assertThat(searches(output.toString().substring(middle))).isEqualTo(two);
		}
		finally {
			logging.setLogLevel("org.hibernate.SQL", null);
		}
	}

	private void assertRefusesTheOthers(String action, String json, Browser otherSide, Browser stranger, Browser platform) {
		var visitor = new Browser(port);
		visitor.get("/api/v1/session");
		assertThat(act(otherSide, purchase, action, json).error()).isEqualTo("403 NOT_ALLOWED");
		assertNotFound(act(stranger, purchase, action, json));
		assertNotFound(act(stranger, 999_999L, action, json));
		assertThat(act(platform, purchase, action, json).error()).isEqualTo("403 NOT_ALLOWED");
		assertThat(act(visitor, purchase, action, json).error()).isEqualTo("401 SESSION_REQUIRED");
		assertThat(browser.sendWithoutCsrf("POST", PURCHASES + "/" + purchase + "/" + action, json).error())
			.isEqualTo("403 INVALID_CSRF");
	}

	private Answer adjust(int version, String... items) {
		return act(browser, purchase, "adjust", body(version, items));
	}

	private Answer confirm(Browser person, int version) {
		return act(person, purchase, "confirm-adjustment", version(version));
	}

	private String offer(int version) {
		return body(version, item(soda, 6), item(chips, 0));
	}

	private String body(int version, String... items) {
		return "{\"version\":" + version + ",\"lines\":[" + String.join(",", items) + "]}";
	}

	private String item(Long product, int quantity) {
		return "{\"productId\":" + product + ",\"quantity\":" + quantity + "}";
	}

	private Map<String, Object> shortage(Long product, int requested) {
		return Map.of("productId", product.intValue(), "requested", requested, "available", 2);
	}

}
