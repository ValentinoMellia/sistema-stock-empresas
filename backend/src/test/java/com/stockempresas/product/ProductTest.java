package com.stockempresas.product;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.InstanceOfAssertFactories.LIST;

import java.sql.Timestamp;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;

import tools.jackson.databind.json.JsonMapper;

import com.stockempresas.AbstractApiTest;
import com.stockempresas.Browser;
import com.stockempresas.Browser.Answer;

class ProductTest extends AbstractApiTest {

	private static final String PRODUCTS = "/api/v1/products";

	private static final String COLA = "\"code\":\"G-225\",\"name\":\"Gaseosa cola 2,25 L\",\"barcode\":\"4006381333931\"";

	@BeforeEach
	void signIn() {
		jdbc.update("UPDATE app_user SET role = 'OPERATOR' WHERE id = ?", userId);
		browser.signIn(EMAIL, PASSWORD);
	}

	@Test
	void createsAProductAndShowsIt() {
		var created = create("""
				{"code":"  G-225 ","name":" Gaseosa cola 2,25 L  ","barcode":" 4006381333931 ","initialStock":300}""");

		assertThat(created.status()).isEqualTo(201);
		var expected = new HashMap<String, Object>(Map.of("code", "G-225", "name", "Gaseosa cola 2,25 L",
				"barcode", "4006381333931", "stock", 300, "reserved", 0, "available", 300, "published", false, "version", 0));
		expected.put("id", created.body().get("id"));
		expected.put("price", null);
		assertThat(created.body()).isEqualTo(expected);
		assertThat(browser.get(path(created)).status()).isEqualTo(200);
		assertThat(browser.get(path(created)).body()).isEqualTo(expected);
	}

	@Test
	void showsAsAvailableWhatIsNotReserved() {
		var created = create("{" + COLA + ",\"initialStock\":300}");
		jdbc.update("UPDATE product SET reserved = 10");

		assertThat(browser.get(path(created)).body()).containsEntry("reserved", 10).containsEntry("available", 290);
	}

	@Test
	void writesAMovementForTheInitialStock() {
		var created = create("{" + COLA + ",\"initialStock\":50}");

		assertThat(created.body()).containsEntry("stock", 50);
		assertThat(jdbc.queryForList("""
				SELECT concat_ws('|', product_id, company_id, type, quantity, resulting_stock, user_id) FROM stock_movement
				""", String.class))
			.containsExactly(String.join("|", "" + created.body().get("id"), "" + companyId, "INITIAL_STOCK", "50", "50",
					"" + userId));
		assertThat(jdbc.queryForObject("SELECT created_at FROM stock_movement", Timestamp.class).toInstant())
			.isEqualTo(clock.instant());
	}

	@ParameterizedTest
	@ValueSource(strings = { "", ",\"initialStock\":0", ",\"initialStock\":null" })
	void writesNoMovementWithoutInitialStock(String initialStock) {
		var created = create("{" + COLA + initialStock + "}");

		assertThat(created.status()).isEqualTo(201);
		assertThat(created.body()).containsEntry("stock", 0);
		assertThat(count("stock_movement")).isZero();
	}

	@Test
	void keepsNoProductWhenItsMovementFails() {
		jdbc.execute("ALTER TABLE stock_movement ADD CONSTRAINT no_movements CHECK (quantity = 0)");
		try {
			assertThat(create("{" + COLA + ",\"initialStock\":50}").error()).isEqualTo("500 UNEXPECTED_ERROR");
			assertThat(count("product")).isZero();
		}
		finally {
			jdbc.execute("ALTER TABLE stock_movement DROP CONSTRAINT no_movements");
		}
	}

	@Test
	void rejectsACodeOrABarcodeThatTheCompanyAlreadyUses() {
		create("{" + COLA + ",\"initialStock\":50}");
		var before = rows();

		assertThat(create("{\"code\":\"G-225\",\"name\":\"Otra\",\"barcode\":\"96385074\",\"initialStock\":7}").error())
			.isEqualTo("409 CODE_TAKEN");
		assertThat(create("{\"code\":\"OTRO\",\"name\":\"Otra\",\"barcode\":\"4006381333931\",\"initialStock\":7}").error())
			.isEqualTo("409 BARCODE_TAKEN");

		assertThat(rows()).isEqualTo(before);
		assertThat(count("stock_movement")).isEqualTo(1);
	}

	@Test
	void keepsCodesThatOnlyDifferInTheirCapitalsAsDifferentCodes() {
		assertThat(create("{\"code\":\"gas\",\"name\":\"Chica\",\"barcode\":\"4006381333931\"}").status()).isEqualTo(201);
		assertThat(create("{\"code\":\"GAS\",\"name\":\"Grande\",\"barcode\":\"5901234123457\"}").status()).isEqualTo(201);

		assertThat(create("{\"code\":\"GAS\",\"name\":\"Otra\",\"barcode\":\"96385074\"}").error()).isEqualTo("409 CODE_TAKEN");
		assertThat(jdbc.queryForList("SELECT code FROM product ORDER BY id", String.class)).containsExactly("gas", "GAS");
	}

	// PostgreSQL checks the unique keys in the order their indexes were created, and the answer depends on it.
	@Test
	void namesTheCodeWhenTheCodeAndTheBarcodeAreBothRepeated() {
		create("{\"code\":\"G-225\",\"name\":\"Cola\",\"barcode\":\"4006381333931\"}");
		var other = create("{\"code\":\"B\",\"name\":\"B\",\"barcode\":\"96385074\"}");

		assertThat(create("{\"code\":\"G-225\",\"name\":\"Otra\",\"barcode\":\"4006381333931\"}").error())
			.isEqualTo("409 CODE_TAKEN");
		assertThat(edit(other, "{\"code\":\"G-225\",\"name\":\"B\",\"barcode\":\"4006381333931\",\"version\":0}").error())
			.isEqualTo("409 CODE_TAKEN");
		assertThat(jdbc.queryForList("SELECT concat_ws('|', code, name, barcode) FROM product ORDER BY id", String.class))
			.containsExactly("G-225|Cola|4006381333931", "B|B|96385074");
	}

	// Both have already arrived when the first one saves: asking before saving would let the two through.
	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			409 CODE_TAKEN    | {"code":"A","name":"A","barcode":"96385074","initialStock":5} | {"code":"A","name":"B","barcode":"2000000000046","initialStock":5}
			409 BARCODE_TAKEN | {"code":"A","name":"A","barcode":"96385074","initialStock":5} | {"code":"B","name":"B","barcode":"96385074","initialStock":5}
			""")
	void keepsOnlyOneOfTwoSimultaneousProducts(String error, String one, String other) {
		var answers = overlapping("LOCK TABLE product IN SHARE MODE", () -> create(one), () -> create(other));

		assertThat(answers).filteredOn(answer -> answer.status() == 201).hasSize(1);
		assertThat(answers).filteredOn(answer -> answer.status() != 201).extracting(Answer::error).containsExactly(error);
		assertThat(count("product")).isEqualTo(1);
		assertThat(count("stock_movement")).isEqualTo(1);
	}

	@Test
	void letsTwoCompaniesUseTheSameCodeAndBarcode() {
		var mine = create("{" + COLA + "}");
		var theirs = browserOfAnotherCompany().send("POST", PRODUCTS, "{" + COLA + "}");

		assertThat(mine.status()).isEqualTo(201);
		assertThat(theirs.status()).isEqualTo(201);
		assertThat(theirs.body().get("id")).isNotEqualTo(mine.body().get("id"));
	}

	// "gas" and "GAS" are two codes. Old products without a barcode still live together in one company.
	@Test
	void letsOldProductsWithoutABarcodeLiveTogether() {
		insertWithoutBarcode("old");
		insertWithoutBarcode("OLD");

		assertThat(create("{\"code\":\"gas\",\"name\":\"Gas\",\"barcode\":\"96385074\"}").status()).isEqualTo(201);
		assertThat(create("{\"code\":\"GAS\",\"name\":\"Gas\",\"barcode\":\"4006381333931\"}").status()).isEqualTo(201);
		assertThat(count("product")).isEqualTo(4);
	}

	@ParameterizedTest
	@ValueSource(strings = { "", ",\"barcode\":null", ",\"barcode\":\"\"", ",\"barcode\":\"  \"" })
	void asksForTheBarcodeWhenCreating(String barcode) {
		var answer = create("{\"code\":\"A\",\"name\":\"A\",\"initialStock\":5" + barcode + "}");

		assertMissingBarcode(answer);
		assertThat(count("product")).isZero();
		assertThat(count("stock_movement")).isZero();
	}

	@ParameterizedTest
	@ValueSource(strings = { "", ",\"barcode\":null", ",\"barcode\":\"\"", ",\"barcode\":\"  \"" })
	void asksForTheBarcodeWhenEditing(String barcode) {
		var created = create("{" + COLA + "}");
		var before = rows();

		var answer = edit(created, "{\"code\":\"X\",\"name\":\"X\",\"version\":0" + barcode + "}");

		assertMissingBarcode(answer);
		assertThat(rows()).isEqualTo(before);
	}

	@Test
	void asksForTheBarcodeOfAnOldProductOnlyWhenEditingIt() {
		var old = insertWithoutBarcode("OLD");
		var before = rows();

		assertMissingBarcode(edit(old, "{\"code\":\"OLD\",\"name\":\"New name\",\"version\":0}"));
		assertThat(rows()).isEqualTo(before);

		var edited = edit(old, "{\"code\":\"OLD\",\"name\":\"New name\",\"barcode\":\"2000000000046\",\"version\":0}");

		assertThat(edited.status()).isEqualTo(200);
		assertThat(rows()).containsExactly("OLD|New name|2000000000046|30|0|1|" + companyId);
	}

	@Test
	void sellsCorrectsPricesAndPublishesAnOldProductWithoutABarcode() {
		jdbc.update("UPDATE app_user SET role = 'ADMIN' WHERE id = ?", userId);
		var old = insertWithoutBarcode("OLD");

		assertThat(browser.sendWithHeader("Idempotency-Key", UUID.randomUUID().toString(), "POST", path(old) + "/movements",
				"{\"type\":\"OUTBOUND\",\"quantity\":6}").status()).isEqualTo(201);
		assertThat(browser.sendWithHeader("Idempotency-Key", UUID.randomUUID().toString(), "POST", path(old) + "/corrections",
				"{\"newStock\":20,\"seenStock\":24,\"reason\":\"Recount\",\"version\":0}").status()).isEqualTo(201);
		var version = browser.get(path(old)).body().get("version");
		var priced = browser.send("PUT", path(old) + "/price", "{\"price\":1650,\"version\":" + version + "}");
		assertThat(priced.status()).isEqualTo(200);
		assertThat(browser.send("PUT", path(old) + "/publication",
				"{\"published\":true,\"version\":" + priced.body().get("version") + "}").status()).isEqualTo(200);

		assertThat(jdbc.queryForObject("SELECT concat_ws('|', stock, price, published, barcode IS NULL) FROM product",
				String.class)).isEqualTo("20|1650.00|t|t");
	}

	@ParameterizedTest
	@ValueSource(strings = { "96385074", "036000291452", "4006381333931", "10012345678902" })
	void acceptsEveryLengthOfBarcode(String barcode) {
		assertThat(create("{\"code\":\"A\",\"name\":\"A\",\"barcode\":\"" + barcode + "\"}").body())
			.containsEntry("barcode", barcode);
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			code         | {"name":"A","barcode":"96385074"}
			code         | {"code":"  ","name":"A","barcode":"96385074"}
			code         | {"code":"12345678901234567890123456789012345678901","name":"A","barcode":"96385074"}
			code         | {"code":"A\\u0000B","name":"A","barcode":"96385074"}
			name         | {"code":"A","barcode":"96385074"}
			name         | {"code":"A","name":"","barcode":"96385074"}
			name         | {"code":"A","name":"A\\u0000B","barcode":"96385074"}
			barcode      | {"code":"A","name":"A","barcode":"4006381333932"}
			barcode      | {"code":"A","name":"A","barcode":"12345678901"}
			barcode      | {"code":"A","name":"A","barcode":"40063813339ab"}
			barcode      | {"code":"A","name":"A","barcode":"4006381333931\\u0000"}
			initialStock | {"code":"A","name":"A","initialStock":-1,"barcode":"96385074"}
			initialStock | {"code":"A","name":"A","initialStock":1000001,"barcode":"96385074"}
			""")
	void namesTheWrongFieldWhenCreating(String field, String json) {
		var answer = create(json);

		assertThat(answer.error()).isEqualTo("400 VALIDATION_ERROR");
		assertThat(wrongFields(answer)).containsOnly(field);
		assertThat(count("product")).isZero();
	}

	@Test
	void acceptsTheLongestTextsAndTheLargestStock() {
		assertThat(create(longTexts(40, 160)).status()).isEqualTo(201);
		assertThat(wrongFields(create(longTexts(41, 161)))).containsExactlyInAnyOrder("code", "name");
	}

	// The escapes are the ones of JSON: the application receives the character itself.
	@ParameterizedTest
	@ValueSource(strings = { "A\\u0000B", "A\\u0001B", "A\\nB", "A\\tB", "A\\u007FB", "A\\u0085B", "A\\uD800B", "A\\uDC00B",
			"A\\u00ADB", "A\\u200BB", "A\\u200EB", "A\\u2060B", "A\\uFEFFB", "A\\u202EB", "A\\u2066B", "A\\u2067B", "A\\u2068B",
			"A\\u2069B", "A\\u2028B", "A\\u2029B", "A\\u034FB", "A\\u115FB", "A\\u2800B", "A\\u3164B", "A\\uDB40\\uDC41B",
			"A\\u2065B", "A\\uFFF0B", "A\\uFFFFB", "A\\uDB40\\uDD00B",
			"\\uD83D\\uDC69\\u200D\\uD83D\\uDCBB", "\\u00A0", "\\u00A0 \\u00A0", "\\u0301", "\\uFE0F" })
	void rejectsTextsWithInvisibleCharactersOrNothingVisible(String text) {
		var created = create("{" + COLA + "}");
		var before = rows();
		String texts = "{\"code\":\"" + text + "\",\"name\":\"" + text + "\",\"barcode\":\"96385074\",\"version\":0}";

		for (var answer : List.of(create(texts), edit(created, texts))) {
			assertThat(answer.error()).isEqualTo("400 VALIDATION_ERROR");
			assertThat(answer.body().get("errors")).asInstanceOf(LIST)
				.contains(Map.of("field", "code", "message", "Solo puede tener texto visible, en una sola línea"),
						Map.of("field", "name", "message", "Solo puede tener texto visible, en una sola línea"));
		}
		assertThat(rows()).isEqualTo(before);
	}

	@ParameterizedTest
	@ValueSource(strings = { "Ñandú, café y pingüino", "$ 1.500 + 10 % (½ kg) 20 °C", "\\\"Doble\\\" 'simple' \\u201Ccurva\\u201D",
			"A-1 \\u2013 B_2 \\u2014 C/3 & D#4", "Un\\u00A0kilo", "Cafe\\u0301", "\\uD83C\\uDF55 Pizza", "\\u2764\\uFE0F",
			"\\u6C34" })
	void storesVisibleTextsAsTheyAre(String text) {
		String texts = "{\"code\":\"" + text + "\",\"name\":\"" + text + "\",\"barcode\":\"96385074\",\"version\":0}";
		String expected = new JsonMapper().readValue("\"" + text + "\"", String.class);

		var created = create(texts);
		assertThat(created.status()).isEqualTo(201);
		assertStored(created, expected);

		jdbc.update("UPDATE product SET code = 'X', name = 'X'");
		var edited = edit(created, texts);
		assertThat(edited.status()).isEqualTo(200);
		assertStored(edited, expected);
	}

	@ParameterizedTest
	@ValueSource(strings = { "null", "\"\"", "\"  \"" })
	void givesOnlyOneMessageForAnEmptyText(String text) {
		var created = create("{" + COLA + "}");
		String texts = "{\"code\":" + text + ",\"name\":" + text + ",\"barcode\":\"96385074\",\"version\":0}";

		for (var answer : List.of(create(texts), edit(created, texts))) {
			assertThat(answer.body().get("errors")).asInstanceOf(LIST).containsExactlyInAnyOrder(
					Map.of("field", "code", "message", "Falta el código"), Map.of("field", "name", "message", "Falta el nombre"));
		}
	}

	// By default Jackson would turn 12.5 into 12.
	@ParameterizedTest
	@ValueSource(strings = { "12.5", "12.0", "\"12.5\"", "99999999999" })
	void rejectsAnInitialStockThatIsNotAnInteger(String stock) {
		assertThat(create("{" + COLA + ",\"initialStock\":" + stock + "}").error()).isEqualTo("400 VALIDATION_ERROR");
		assertThat(count("product")).isZero();
	}

	@Test
	void ignoresTheDataThatTheScreenCannotDecide() {
		Long another = insertCompany("Otra empresa", "30999999991");

		var created = create("{" + COLA + ",\"companyId\":" + another + ",\"stock\":99,\"reserved\":5,\"price\":1,\"published\":true}");

		assertThat(created.status()).isEqualTo(201);
		assertThat(rows()).containsExactly("G-225|Gaseosa cola 2,25 L|4006381333931|0|0|0|" + companyId);
	}

	@Test
	void hidesTheProductsOfAnotherCompany() {
		var mine = create("{" + COLA + "}");

		assertThat(browserOfAnotherCompany().get(path(mine)).error()).isEqualTo("404 NOT_FOUND");
		assertThat(browser.get(PRODUCTS + "/0").error()).isEqualTo("404 NOT_FOUND");
	}

	@Test
	void asksToSignInAndForTheCsrfToken() {
		var visitor = new Browser(port);
		assertThat(visitor.get(PRODUCTS + "/1").error()).isEqualTo("401 SESSION_REQUIRED");
		assertThat(visitor.send("POST", PRODUCTS, "{" + COLA + "}").error()).isEqualTo("401 SESSION_REQUIRED");

		assertThat(browser.sendWithoutCsrf("POST", PRODUCTS, "{" + COLA + "}").error()).isEqualTo("403 INVALID_CSRF");
		assertThat(count("product")).isZero();
	}

	@Test
	void leavesThePlatformAdministratorOut() {
		var mine = create("{" + COLA + "}");
		var platform = browserOfThePlatform();

		assertThat(platform.send("POST", PRODUCTS, "{" + COLA + "}").error()).isEqualTo("403 NOT_ALLOWED");
		assertThat(platform.get(path(mine)).error()).isEqualTo("403 NOT_ALLOWED");
	}

	@Test
	void editsAProductAndAnswersTheNewVersion() {
		var created = create("{" + COLA + ",\"initialStock\":50}");

		var edited = edit(created, "{\"code\":\" G-226 \",\"name\":\" Cola \",\"barcode\":\" 96385074 \",\"version\":0}");

		assertThat(edited.status()).isEqualTo(200);
		assertThat(edited.body()).containsEntry("code", "G-226").containsEntry("name", "Cola").containsEntry("barcode", "96385074")
			.containsEntry("stock", 50).containsEntry("version", 1);
		assertThat(browser.get(path(created)).body()).isEqualTo(edited.body());
		assertThat(count("stock_movement")).isEqualTo(1);
	}

	@Test
	void refusesAnEditionThatStartedFromAnOldVersion() {
		var created = create("{" + COLA + "}");
		edit(created, "{\"code\":\"G-225\",\"name\":\"Cola\",\"barcode\":\"4006381333931\",\"version\":0}");
		var before = rows();

		var late = edit(created, "{\"code\":\"X\",\"name\":\"X\",\"barcode\":\"4006381333931\",\"version\":0}");

		assertThat(late.error()).isEqualTo("409 VERSION_CONFLICT");
		assertThat(late.body()).containsEntry("detail", "Otra persona lo modificó. Mirá cómo quedó.");
		assertThat(rows()).isEqualTo(before);
	}

	@Test
	void keepsTheFirstOfTwoSimultaneousEditions() {
		var created = create("{" + COLA + "}");
		insertUser(companyId, "martin@prueba.example", "SUPERVISOR");
		var martin = signedIn("martin@prueba.example");

		var answers = overlapping("SELECT id FROM product FOR UPDATE",
				() -> edit(created, "{\"code\":\"G-225\",\"name\":\"Lucía\",\"barcode\":\"4006381333931\",\"version\":0}"),
				() -> martin.send("PUT", path(created), "{\"code\":\"G-225\",\"name\":\"Martín\",\"barcode\":\"4006381333931\",\"version\":0}"));

		assertThat(answers).extracting(Answer::status).containsExactlyInAnyOrder(200, 409);
		var saved = answers.stream().filter(answer -> answer.status() == 200).findFirst().orElseThrow();
		assertThat(answers).filteredOn(answer -> answer != saved).extracting(Answer::error)
			.containsExactly("409 VERSION_CONFLICT");
		assertThat(saved.body()).containsEntry("version", 1);
		assertThat(browser.get(path(created)).body()).isEqualTo(saved.body());
	}

	// Each edition takes the barcode of the other product. Both change their row and then wait for a code
	// that is being deleted; once it is free, each one waits for the other and PostgreSQL stops one of them.
	@Test
	void answersAConflictWhenTwoEditionsWaitForEachOther() {
		var one = create("{\"code\":\"A\",\"name\":\"A\",\"barcode\":\"4006381333931\"}");
		var other = create("{\"code\":\"B\",\"name\":\"B\",\"barcode\":\"96385074\"}");
		var before = rows();
		create("{\"code\":\"FREE-1\",\"name\":\"Free\",\"barcode\":\"036000291452\"}");
		create("{\"code\":\"FREE-2\",\"name\":\"Free\",\"barcode\":\"10012345678902\"}");

		var answers = overlapping("DELETE FROM product WHERE code LIKE 'FREE-%'",
				() -> edit(one, "{\"code\":\"FREE-1\",\"name\":\"X\",\"barcode\":\"96385074\",\"version\":0}"),
				() -> edit(other, "{\"code\":\"FREE-2\",\"name\":\"X\",\"barcode\":\"4006381333931\",\"version\":0}"));

		// The stopped edition gives its barcode back, so the other one finds it taken.
		assertThat(answers).extracting(Answer::error).containsExactlyInAnyOrder("409 VERSION_CONFLICT", "409 BARCODE_TAKEN");
		assertThat(rows()).isEqualTo(before);
	}

	// A sale does not change the version, so only waiting for the row saves it.
	@Test
	void keepsAStockChangeMadeWhileSomeoneEditsTheName() {
		var created = create("{" + COLA + ",\"initialStock\":50}");

		var answers = overlapping("UPDATE product SET stock = 44",
				() -> edit(created, "{\"code\":\"G-225\",\"name\":\"Cola\",\"barcode\":\"4006381333931\",\"version\":0}"));

		assertThat(answers.getFirst().body()).containsEntry("name", "Cola").containsEntry("stock", 44);
		assertThat(rows()).containsExactly("G-225|Cola|4006381333931|44|0|1|" + companyId);
	}

	// Changed by hand to cover the reserved units too: no operation changes them yet.
	@Test
	void doesNotChangeTheVersionWhenOnlyTheStockChanges(@Autowired EntityManager entities,
			@Autowired TransactionTemplate transaction) {
		var created = create("{" + COLA + ",\"initialStock\":50}");

		transaction.executeWithoutResult(status -> {
			var product = entities.find(Product.class, created.body().get("id"));
			ReflectionTestUtils.setField(product, "stock", 44);
			ReflectionTestUtils.setField(product, "reserved", 4);
		});

		assertThat(rows()).containsExactly("G-225|Gaseosa cola 2,25 L|4006381333931|44|4|0|" + companyId);
	}

	@Test
	void rejectsEditingWithACodeOrABarcodeOfAnotherProduct() {
		create("{" + COLA + "}");
		var other = create("{\"code\":\"OTRO\",\"name\":\"Otra\",\"barcode\":\"96385074\"}");
		var before = rows();

		assertThat(edit(other, "{\"code\":\"G-225\",\"name\":\"Otra\",\"barcode\":\"96385074\",\"version\":0}").error()).isEqualTo("409 CODE_TAKEN");
		assertThat(edit(other, "{\"code\":\"OTRO\",\"name\":\"Otra\",\"barcode\":\"4006381333931\",\"version\":0}").error())
			.isEqualTo("409 BARCODE_TAKEN");

		assertThat(rows()).isEqualTo(before);
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			version | {"code":"A","name":"A","barcode":"96385074"}
			code    | {"name":"A","version":0,"barcode":"96385074"}
			code    | {"code":"A\\u0000B","name":"A","version":0,"barcode":"96385074"}
			name    | {"code":"A","name":" ","version":0,"barcode":"96385074"}
			name    | {"code":"A","name":"A\\u0000B","version":0,"barcode":"96385074"}
			barcode | {"code":"A","name":"A","barcode":"4006381333932","version":0}
			barcode | {"code":"A","name":"A","barcode":"12345678901","version":0}
			""")
	void namesTheWrongFieldWhenEditing(String field, String json) {
		var created = create("{" + COLA + "}");
		var before = rows();

		var answer = edit(created, json);

		assertThat(answer.error()).isEqualTo("400 VALIDATION_ERROR");
		assertThat(wrongFields(answer)).containsOnly(field);
		assertThat(rows()).isEqualTo(before);
	}

	@Test
	void rejectsTextsThatAreTooLongWhenEditing() {
		var created = create("{" + COLA + "}");
		var before = rows();

		var answer = edit(created, "{\"code\":\"" + "c".repeat(41) + "\",\"name\":\"" + "n".repeat(161) + "\",\"barcode\":\"96385074\",\"version\":0}");

		assertThat(answer.error()).isEqualTo("400 VALIDATION_ERROR");
		assertThat(wrongFields(answer)).containsExactlyInAnyOrder("code", "name");
		assertThat(rows()).isEqualTo(before);
	}

	@Test
	void ignoresTheDataThatAnEditionCannotChange() {
		Long another = insertCompany("Otra empresa", "30999999991");
		var created = create("{" + COLA + ",\"initialStock\":50}");

		var edited = edit(created, "{\"code\":\"G-225\",\"name\":\"Cola\",\"barcode\":\"4006381333931\",\"version\":0,\"companyId\":" + another
				+ ",\"stock\":99,\"reserved\":5,\"price\":1,\"published\":true}");

		assertThat(edited.status()).isEqualTo(200);
		assertThat(edited.body()).containsEntry("price", null).containsEntry("published", false);
		assertThat(rows()).containsExactly("G-225|Cola|4006381333931|50|0|1|" + companyId);
	}

	@Test
	void letsOnlyTheCompanyOfTheProductEditIt() {
		var created = create("{" + COLA + "}");
		var before = rows();
		String change = "{\"code\":\"X\",\"name\":\"X\",\"barcode\":\"4006381333931\",\"version\":0}";

		assertThat(browserOfAnotherCompany().send("PUT", path(created), change).error()).isEqualTo("404 NOT_FOUND");
		assertThat(browserOfThePlatform().send("PUT", path(created), change).error()).isEqualTo("403 NOT_ALLOWED");
		assertThat(browser.sendWithoutCsrf("PUT", path(created), change).error()).isEqualTo("403 INVALID_CSRF");
		var visitor = new Browser(port);
		visitor.get(PRODUCTS);
		assertThat(visitor.send("PUT", path(created), change).error()).isEqualTo("401 SESSION_REQUIRED");
		assertThat(rows()).isEqualTo(before);
	}

	private void assertMissingBarcode(Answer answer) {
		assertThat(answer.error()).isEqualTo("400 VALIDATION_ERROR");
		assertThat(answer.body().get("errors")).asInstanceOf(LIST)
			.containsExactly(Map.of("field", "barcode", "message", "Falta el código de barras"));
	}

	/** A product from before the barcode was required: only the database can still hold one. */
	private Answer insertWithoutBarcode(String code) {
		Long id = jdbc.queryForObject(
				"INSERT INTO product (company_id, code, name, stock) VALUES (?, ?, 'Gaseosa', 30) RETURNING id", Long.class,
				companyId, code);
		var answer = browser.get(PRODUCTS + "/" + id);
		assertThat(answer.status()).isEqualTo(200);
		assertThat(answer.body()).containsEntry("barcode", null);
		return answer;
	}

	private Answer edit(Answer product, String json) {
		return browser.send("PUT", path(product), json);
	}

	private Answer create(String json) {
		return browser.send("POST", PRODUCTS, json);
	}

	private String path(Answer product) {
		return PRODUCTS + "/" + product.body().get("id");
	}

	private Browser browserOfAnotherCompany() {
		insertUser(insertCompany("Kiosco de prueba", "30999999992"), "pedro@prueba.example", "ADMIN");
		return signedIn("pedro@prueba.example");
	}

	private Browser browserOfThePlatform() {
		insertUser(null, "platform@prueba.example", "PLATFORM_ADMIN");
		return signedIn("platform@prueba.example");
	}

	private Browser signedIn(String email) {
		var another = new Browser(port);
		assertThat(another.signIn(email, PASSWORD).status()).isEqualTo(200);
		return another;
	}

	/** The answer and the database have the same text. */
	private void assertStored(Answer answer, String text) {
		assertThat(answer.body()).containsEntry("code", text).containsEntry("name", text);
		assertThat(jdbc.queryForMap("SELECT code, name FROM product")).isEqualTo(Map.of("code", text, "name", text));
	}

	private String longTexts(int code, int name) {
		return "{\"code\":\"" + "c".repeat(code) + "\",\"name\":\"" + "n".repeat(name) + "\",\"barcode\":\"96385074\",\"initialStock\":1000000}";
	}

	private List<Object> wrongFields(Answer answer) {
		return assertThat(answer.body().get("errors")).asInstanceOf(LIST).actual().stream()
			.map(error -> ((Map<?, ?>) error).get("field")).map(Object.class::cast).toList();
	}

	private Long count(String table) {
		return jdbc.queryForObject("SELECT count(*) FROM " + table, Long.class);
	}

	/** Code, name, barcode, stock, reserved, version and company of every product. */
	private List<String> rows() {
		return jdbc.queryForList("""
				SELECT concat_ws('|', code, name, barcode, stock, reserved, version, company_id) FROM product ORDER BY id
				""", String.class);
	}

}
