package com.stockempresas.product;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.transaction.support.TransactionTemplate;

import com.stockempresas.AbstractApiTest;
import com.stockempresas.Browser;
import com.stockempresas.Browser.Answer;

/** Each test starts with one product that has 10 units. */
class StockMovementTest extends AbstractApiTest {

	private static final String KEY = "7c1f0b52-6d0e-4d0b-9a55-0c9f5b1c2f11";

	private static final String SELL_SIX = "{\"type\":\"OUTBOUND\",\"quantity\":6,\"reason\":\"Venta de mostrador\"}";

	private Long productId;

	@BeforeEach
	void signInWithAProduct() {
		jdbc.update("UPDATE app_user SET role = 'OPERATOR' WHERE id = ?", userId);
		browser.signIn(EMAIL, PASSWORD);
		productId = insertProduct(companyId, "G-225");
	}

	@ParameterizedTest
	@CsvSource({ "OUTBOUND, -6, 4", "INBOUND, 6, 16" })
	void registersWhatGoesOutAndWhatComesIn(String type, int quantity, int stock) {
		var answer = register(KEY, "{\"type\":\"" + type + "\",\"quantity\":6,\"reason\":\" Venta de mostrador \"}");

		assertThat(answer.status()).isEqualTo(201);
		var expected = new HashMap<String, Object>(Map.of("id", answer.body().get("id"), "type", type, "quantity", quantity,
				"resultingStock", stock, "reason", "Venta de mostrador", "user", "Lucía Prueba", "createdAt",
				clock.instant().toString()));
		expected.put("otherCompany", null);
		assertThat(answer.body()).isEqualTo(expected);
		assertThat(movements()).containsExactly(String.join("|", "" + answer.body().get("id"), "" + productId, "" + companyId,
				type, "" + quantity, "" + stock, "Venta de mostrador", KEY, "" + userId));
		assertThat(products()).containsExactly("G-225|" + stock + "|0|0");
	}

	@ParameterizedTest
	@ValueSource(strings = { "", ",\"reason\":null", ",\"reason\":\"\"", ",\"reason\":\"  \"" })
	void takesAnEmptyReasonAsNone(String reason) {
		var answer = register(KEY, "{\"type\":\"OUTBOUND\",\"quantity\":6" + reason + "}");

		assertThat(answer.status()).isEqualTo(201);
		assertThat(answer.body()).containsEntry("reason", null);
		assertThat(count("stock_movement WHERE reason IS NULL")).isEqualTo(1);
	}

	@Test
	void letsOnlyOneOfTwoSimultaneousSalesTakeTheLastUnits() {
		var answers = overlapping("SELECT id FROM product FOR UPDATE", () -> register(newKey(), SELL_SIX),
				() -> register(newKey(), SELL_SIX));

		assertThat(answers).extracting(Answer::status).containsExactlyInAnyOrder(201, 409);
		assertThat(answers).filteredOn(answer -> answer.status() == 409).first().satisfies(this::hasFourOfSix);
		assertThat(products()).containsExactly("G-225|4|0|0");
		assertThat(count("stock_movement")).isEqualTo(1);
	}

	// The clock of a server has more digits than the database: the first answer must not have them.
	@Test
	void repeatsTheAnswerForARepeatedKey() {
		Duration digits = Duration.ofNanos(123_456_789);
		clock.advance(digits);
		try {
			var first = register(KEY, SELL_SIX);
			var second = register(KEY.toUpperCase(), SELL_SIX);

			assertThat(first.status()).isEqualTo(201);
			assertThat(second.status()).isEqualTo(201);
			assertThat(second.body()).isEqualTo(first.body());
			assertOneSale();
		}
		finally {
			clock.advance(digits.negated());
		}
	}

	@Test
	void registersOnceWhenTheSameKeyArrivesTwiceAtOnce() {
		var answers = overlapping("SELECT id FROM product FOR UPDATE", () -> register(KEY, SELL_SIX),
				() -> register(KEY, SELL_SIX));

		assertThat(answers).extracting(Answer::status).containsExactly(201, 201);
		assertThat(answers.getFirst().body()).isEqualTo(answers.getLast().body());
		assertOneSale();
	}

	@Test
	void repeatsTheAnswerEvenWhenNothingIsLeft() {
		String sellAll = "{\"type\":\"OUTBOUND\",\"quantity\":10}";
		var first = register(KEY, sellAll);

		var second = register(KEY, sellAll);

		assertThat(second.status()).isEqualTo(201);
		assertThat(second.body()).isEqualTo(first.body()).containsEntry("resultingStock", 0);
		assertThat(count("stock_movement")).isEqualTo(1);
	}

	@ParameterizedTest
	@ValueSource(strings = { "{\"type\":\"INBOUND\",\"quantity\":6,\"reason\":\"Venta de mostrador\"}",
			"{\"type\":\"OUTBOUND\",\"quantity\":1,\"reason\":\"Venta de mostrador\"}",
			"{\"type\":\"OUTBOUND\",\"quantity\":6,\"reason\":\"Otro\"}", "{\"type\":\"OUTBOUND\",\"quantity\":6}" })
	void refusesAKeyThatWasUsedForSomethingElse(String another) {
		register(KEY, SELL_SIX);

		assertThat(register(KEY, another).error()).isEqualTo("422 KEY_REUSED");

		assertOneSale();
	}

	@Test
	void refusesTheKeyOfAnotherPerson() {
		insertUser(companyId, "martin@prueba.example", "OPERATOR");
		register(KEY, SELL_SIX);

		assertThat(register(signedIn("martin@prueba.example"), productId, KEY, SELL_SIX).error()).isEqualTo("422 KEY_REUSED");

		assertOneSale();
	}

	@Test
	void refusesAKeyThatWasUsedForAnotherProduct() {
		Long other = insertProduct(companyId, "OTRO");
		register(KEY, SELL_SIX);

		assertThat(register(browser, other, KEY, SELL_SIX).error()).isEqualTo("422 KEY_REUSED");

		assertThat(products()).containsExactly("G-225|4|0|0", "OTRO|10|0|0");
		assertThat(count("stock_movement")).isEqualTo(1);
	}

	// Each one locks its own product and finds the key free, so only the unique index can stop the second.
	@Test
	void refusesOneOfTwoProductsThatUseTheSameKeyAtOnce() {
		Long other = insertProduct(companyId, "OTRO");

		var answers = overlapping("LOCK TABLE stock_movement IN SHARE MODE", () -> register(KEY, SELL_SIX),
				() -> register(browser, other, KEY, SELL_SIX));

		assertThat(answers).extracting(Answer::status).containsExactlyInAnyOrder(201, 422);
		assertThat(answers).filteredOn(answer -> answer.status() == 422).extracting(Answer::error)
			.containsExactly("422 KEY_REUSED");
		boolean firstSold = answers.getFirst().status() == 201;
		assertThat(products()).containsExactly(firstSold ? "G-225|4|0|0" : "G-225|10|0|0",
				firstSold ? "OTRO|10|0|0" : "OTRO|4|0|0");
		assertThat(count("stock_movement")).isEqualTo(1);
	}

	@Test
	void asksForAValidKey() {
		var missing = browser.send("POST", path(productId), SELL_SIX);

		assertRejected(missing, "Idempotency-Key");
		for (String key : List.of("", "abc", "1-1-1-1-1")) {
			assertRejected(register(key, SELL_SIX), "Idempotency-Key");
		}
		assertRejected(browser.sendWithHeader("Idempotency-Key", KEY, "POST", "/api/v1/products/abc/movements", SELL_SIX), "id");
		assertNothingChanged();
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			type     | {"quantity":6}
			type     | {"type":null,"quantity":6}
			type     | {"type":"CORRECTION","quantity":6}
			type     | {"type":"INITIAL_STOCK","quantity":6}
			type     | {"type":"INVENTED","quantity":6}
			type     | {"type":1,"quantity":6}
			quantity | {"type":"INBOUND"}
			quantity | {"type":"INBOUND","quantity":null}
			quantity | {"type":"INBOUND","quantity":0}
			quantity | {"type":"INBOUND","quantity":-1}
			quantity | {"type":"INBOUND","quantity":1.5}
			quantity | {"type":"INBOUND","quantity":1000001}
			quantity | {"type":"INBOUND","quantity":99999999999}
			reason   | {"type":"INBOUND","quantity":6,"reason":"A\\u0000B"}
			""")
	void namesTheWrongField(String field, String json) {
		assertRejected(register(KEY, json), field);
		assertNothingChanged();
	}

	@Test
	void acceptsTheLongestReasonAndTheLargestQuantity() {
		String json = "{\"type\":\"INBOUND\",\"quantity\":1000000,\"reason\":\"%s\"}";

		assertRejected(register(KEY, json.formatted("r".repeat(501))), "reason");
		assertThat(register(KEY, json.formatted("r".repeat(500))).status()).isEqualTo(201);
	}

	@Test
	void doesNotSellWhatIsReserved() {
		jdbc.update("UPDATE product SET reserved = 8");

		var tooMany = register(newKey(), "{\"type\":\"OUTBOUND\",\"quantity\":3}");
		assertThat(tooMany.error()).isEqualTo("409 NOT_ENOUGH_STOCK");
		assertThat(tooMany.body()).containsEntry("data", shortage(3, 2));
		assertThat(count("stock_movement")).isZero();

		assertThat(register(newKey(), "{\"type\":\"OUTBOUND\",\"quantity\":2}").status()).isEqualTo(201);
		assertThat(products()).containsExactly("G-225|8|8|0");
	}

	@Test
	void keepsTheStockUnderItsLimit() {
		jdbc.update("UPDATE product SET stock = 999999999");
		String one = "{\"type\":\"INBOUND\",\"quantity\":1}";

		assertThat(register(newKey(), one).body()).containsEntry("resultingStock", 1_000_000_000);
		assertRejected(register(newKey(), one), "quantity");

		assertThat(products()).containsExactly("G-225|1000000000|0|0");
		assertThat(count("stock_movement")).isEqualTo(1);
	}

	// Without a limit, each request would keep a connection until the other one ends.
	@Test
	void answersBusyWhenTheProductIsNotReleased(@Autowired TransactionTemplate transaction, CapturedOutput output) {
		insertUser(companyId, "martin@prueba.example", "SUPERVISOR");
		var martin = signedIn("martin@prueba.example");
		String correctionKey = newKey();
		Supplier<Answer> correct = () -> martin.sendWithHeader("Idempotency-Key", correctionKey, "POST",
				"/api/v1/products/" + productId + "/corrections",
				"{\"newStock\":8,\"seenStock\":10,\"reason\":\"Dos botellas rotas\",\"version\":0}");

		transaction.executeWithoutResult(status -> {
			jdbc.execute("SELECT id FROM product FOR UPDATE");
			long start = System.nanoTime();
			var answers = Stream.<Supplier<Answer>>of(() -> register(KEY, SELL_SIX), this::edit, correct)
				.map(CompletableFuture::supplyAsync).toList();
			assertThat(answers).allSatisfy(answer -> assertThat(answer).succeedsWithin(Duration.ofSeconds(15))
				.extracting(Answer::error).isEqualTo("503 BUSY"));
			assertThat(Duration.ofNanos(System.nanoTime() - start)).isGreaterThanOrEqualTo(Duration.ofSeconds(3));
		});
		assertThat(output.toString()).doesNotContain("Request failed").doesNotContainPattern(" ERROR \\d+ ---");
		assertNothingChanged();

		assertThat(correct.get().status()).isEqualTo(201);
		assertThat(products()).containsExactly("G-225|8|0|1");
		assertThat(register(KEY, SELL_SIX).status()).isEqualTo(201);
		assertThat(products()).containsExactly("G-225|2|0|1");
		assertThat(count("stock_movement")).isEqualTo(2);
	}

	// Both wait for the product. Whoever goes first, the sale stays and the edition does not fail.
	@Test
	void keepsASaleMadeWhileSomeoneEditsTheName() {
		var answers = overlapping("SELECT id FROM product FOR UPDATE", () -> register(KEY, SELL_SIX), this::edit);

		assertThat(answers).extracting(Answer::status).containsExactly(201, 200);
		assertThat(products()).containsExactly("EDITED|4|0|1");
	}

	// The edition started before the sale and is saved after it.
	@Test
	void doesNotMakeAnOpenEditionFail() {
		register(KEY, SELL_SIX);

		assertThat(edit().body()).containsEntry("stock", 4).containsEntry("version", 1);
		assertThat(products()).containsExactly("EDITED|4|0|1");
	}

	@Test
	void keepsTheStockWhenTheMovementFails() {
		jdbc.execute("ALTER TABLE stock_movement ADD CONSTRAINT no_movements CHECK (quantity = 0)");
		try {
			assertThat(register(KEY, SELL_SIX).error()).isEqualTo("500 UNEXPECTED_ERROR");
			assertNothingChanged();
		}
		finally {
			jdbc.execute("ALTER TABLE stock_movement DROP CONSTRAINT no_movements");
		}
	}

	@Test
	void separatesTheCompanies() {
		Long theirCompany = insertCompany("Kiosco de prueba", "30999999992");
		insertUser(theirCompany, "pedro@prueba.example", "ADMIN");
		Long theirProduct = insertProduct(theirCompany, "THEIRS");
		var pedro = signedIn("pedro@prueba.example");
		var mine = register(KEY, SELL_SIX);

		assertThat(register(pedro, productId, KEY, SELL_SIX).error()).isEqualTo("404 NOT_FOUND");
		assertThat(register(pedro, 0L, KEY, SELL_SIX).error()).isEqualTo("404 NOT_FOUND");
		assertOneSale();

		var theirs = register(pedro, theirProduct, KEY, "{\"type\":\"INBOUND\",\"quantity\":1}");
		assertThat(theirs.status()).isEqualTo(201);
		assertThat(theirs.body()).containsEntry("quantity", 1).containsEntry("resultingStock", 11).containsEntry("reason", null);
		assertThat(theirs.body().get("id")).isNotEqualTo(mine.body().get("id"));
	}

	@Test
	void ignoresTheDataThatTheScreenCannotDecide() {
		Long another = insertCompany("Otra empresa", "30999999991");
		Long someone = insertUser(another, "ana@prueba.example", "ADMIN");

		var answer = register(KEY, "{\"type\":\"OUTBOUND\",\"quantity\":6,\"companyId\":" + another + ",\"userId\":" + someone
				+ ",\"resultingStock\":99}");

		assertThat(answer.body()).containsEntry("resultingStock", 4);
		assertThat(jdbc.queryForMap("SELECT company_id, user_id, resulting_stock FROM stock_movement"))
			.isEqualTo(Map.of("company_id", companyId, "user_id", userId, "resulting_stock", 4));
	}

	@Test
	void letsOnlyThePeopleOfACompanyRegister() {
		var visitor = new Browser(port);
		visitor.get("/api/v1/session");
		insertUser(null, "platform@prueba.example", "PLATFORM_ADMIN");

		assertThat(register(visitor, productId, KEY, SELL_SIX).error()).isEqualTo("401 SESSION_REQUIRED");
		assertThat(register(signedIn("platform@prueba.example"), productId, KEY, SELL_SIX).error())
			.isEqualTo("403 NOT_ALLOWED");
		assertThat(browser.sendWithoutCsrf("POST", path(productId), SELL_SIX).error()).isEqualTo("403 INVALID_CSRF");
		assertNothingChanged();
	}

	private Answer register(String key, String json) {
		return register(browser, productId, key, json);
	}

	private Answer register(Browser person, Long product, String key, String json) {
		return person.sendWithHeader("Idempotency-Key", key, "POST", path(product), json);
	}

	private Answer edit() {
		return browser.send("PUT", "/api/v1/products/" + productId, "{\"code\":\"EDITED\",\"name\":\"Edited\",\"barcode\":\"96385074\",\"version\":0}");
	}

	private String path(Long product) {
		return "/api/v1/products/" + product + "/movements";
	}

	private String newKey() {
		return UUID.randomUUID().toString();
	}

	private Long insertProduct(Long company, String code) {
		return jdbc.queryForObject("INSERT INTO product (company_id, code, name, stock) VALUES (?, ?, 'Gaseosa', 10) RETURNING id",
				Long.class, company, code);
	}

	private Browser signedIn(String email) {
		var another = new Browser(port);
		assertThat(another.signIn(email, PASSWORD).status()).isEqualTo(200);
		return another;
	}

	private void hasFourOfSix(Answer answer) {
		assertThat(answer.error()).isEqualTo("409 NOT_ENOUGH_STOCK");
		assertThat(answer.body()).containsEntry("data", shortage(6, 4));
	}

	private Map<String, Object> shortage(int requested, int available) {
		return Map.of("products", List.of(Map.of("productId", productId.intValue(), "requested", requested, "available", available)));
	}

	private void assertRejected(Answer answer, String field) {
		assertThat(answer.error()).isEqualTo("400 VALIDATION_ERROR");
		assertThat((List<?>) answer.body().get("errors")).extracting(error -> ((Map<?, ?>) error).get("field"))
			.isEqualTo(List.of(field));
	}

	private void assertOneSale() {
		assertThat(jdbc.queryForObject("SELECT stock FROM product WHERE id = ?", Integer.class, productId)).isEqualTo(4);
		assertThat(count("stock_movement")).isEqualTo(1);
	}

	private void assertNothingChanged() {
		assertThat(products()).containsExactly("G-225|10|0|0");
		assertThat(count("stock_movement")).isZero();
	}

	private Long count(String rows) {
		return jdbc.queryForObject("SELECT count(*) FROM " + rows, Long.class);
	}

	/** Code, stock, reserved and version of every product. */
	private List<String> products() {
		return jdbc.queryForList("SELECT concat_ws('|', code, stock, reserved, version) FROM product ORDER BY id", String.class);
	}

	private List<String> movements() {
		return jdbc.queryForList("""
				SELECT concat_ws('|', id, product_id, company_id, type, quantity, resulting_stock, reason, request_key, user_id)
				FROM stock_movement
				""", String.class);
	}

}
