package com.stockempresas.product;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.InstanceOfAssertFactories.LIST;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.Socket;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import jakarta.persistence.EntityManagerFactory;

import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;

import tools.jackson.databind.json.JsonMapper;

import com.stockempresas.AbstractApiTest;
import com.stockempresas.Browser;
import com.stockempresas.Browser.Answer;

class ProductListTest extends AbstractApiTest {

	private static final String PRODUCTS = "/api/v1/products";

	@Autowired
	private EntityManagerFactory entityManagerFactory;

	@BeforeEach
	void signIn() {
		jdbc.update("UPDATE app_user SET role = 'OPERATOR' WHERE id = ?", userId);
		browser.signIn(EMAIL, PASSWORD);
	}

	@Test
	void answersEachProductAsItIsShownAlone() {
		var id = product("G-225", "Gaseosa cola", 10);

		var answer = list("");

		assertThat(answer.status()).isEqualTo(200);
		assertThat(content(answer)).containsExactly(browser.get(PRODUCTS + "/" + id).body());
		assertThat(answer.body()).containsOnlyKeys("content", "page")
			.containsEntry("page", Map.of("size", 20, "number", 0, "totalElements", 1, "totalPages", 1));
	}

	// A page of 100 holds every product, so Spring Data does not ask for the total.
	@Test
	void usesTheSameQueriesForOneAndForFiftyProducts() {
		products(1);
		long one = queries("?size=100", 1);

		products(2, 50);

		assertThat(queries("?size=100", 50)).isEqualTo(one);
	}

	@Test
	void usesTheSameQueriesWhenThereAreMorePages() {
		products(21);
		long few = queries("?size=20", 20);

		products(22, 50);

		assertThat(queries("?size=20", 20)).isEqualTo(few);
	}

	// The ids are inserted backwards, so the order of the rows on disk is not the order of the ids.
	@Test
	void showsEveryProductOnceWhenNamesRepeat() {
		for (int id = 1045; id > 1000; id--) {
			jdbc.update("INSERT INTO product (id, company_id, code, name) VALUES (?, ?, ?, ?)", id, companyId, "C-" + id,
					"Name " + id % 3);
		}

		var seen = new ArrayList<Object>();
		for (int page = 0; page < 3; page++) {
			seen.addAll(values(list("?page=" + page), "id"));
		}

		assertThat(seen).isEqualTo(jdbc.queryForList("SELECT id::int FROM product ORDER BY name, id", Integer.class));
		assertThat(list("?page=3").body()).containsEntry("content", List.of());
		assertThat(values(list("?sort=stock,desc&size=100"), "id"))
			.isEqualTo(jdbc.queryForList("SELECT id::int FROM product ORDER BY id", Integer.class));
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			''               | B C A D
			?sort=           | B C A D
			?sort=name,asc   | B C A D
			?sort=name,desc  | D A C B
			?sort=code,asc   | A B C D
			?sort=code,desc  | D C B A
			?sort=stock,asc  | C D B A
			?sort=stock,desc | A B D C
			?sort=price,asc  | D A B C
			?sort=price,desc | A D B C
			""")
	void sortsByEachAllowedField(String query, String codes) {
		insert(companyId, "A", "Cccc", null, 40, 0, "20.00", false);
		insert(companyId, "B", "Aaaa", null, 30, 0, null, false);
		insert(companyId, "C", "Bbbb", null, 10, 0, null, false);
		insert(companyId, "D", "Dddd", null, 20, 0, "10.50", false);

		assertThat(values(list(query), "code")).containsExactly((Object[]) codes.split(" "));
	}

	// Byte by byte it would be capitals first, then small letters, and accents at the end.
	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			?sort=name,asc  | Álvaro mario Nico Ñandú Oso Zoe
			?sort=name,desc | Zoe Oso Ñandú Nico mario Álvaro
			""")
	void sortsNamesAsTheyAreReadInSpanish(String query, String names) {
		int number = 0;
		for (String name : List.of("Zoe", "Nico", "Álvaro", "Oso", "mario", "Ñandú")) {
			product("P" + number++, name, 1);
		}

		assertThat(values(list(query), "name")).containsExactly((Object[]) names.split(" "));
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			?sort=code,asc  | a-1 A-10 b-2
			?sort=code,desc | b-2 A-10 a-1
			""")
	void sortsCodesWithoutPuttingCapitalsFirst(String query, String codes) {
		for (String code : List.of("b-2", "A-10", "a-1")) {
			product(code, "Product", 1);
		}

		assertThat(values(list(query), "code")).containsExactly((Object[]) codes.split(" "));
	}

	// The order of the columns must not change what the search finds: case is ignored, accents are not.
	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			álvaro | A B
			ÁLVARO | A B
			alvaro | C
			ALV    | C
			""")
	void searchesIgnoringTheCaseButNotTheAccents(String text, String codes) {
		insert(companyId, "A", "Álvaro", null, 1, 0, null, false);
		insert(companyId, "B", "álvaro", null, 1, 0, null, false);
		insert(companyId, "C", "Alvaro", null, 1, 0, null, false);

		assertThat(values(list("?sort=code,asc&q=" + encode(text)), "code")).containsExactly((Object[]) codes.split(" "));
	}

	// Sorted by name: Agua (COCA-3), Coca cola (GAS-1), Coca zero (gas-2), Pan (P-4).
	// GAS-1 has one unit left to sell, gas-2 has none.
	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			?q=coca                                        | COCA-3 GAS-1 gas-2
			?q=OCA                                         | COCA-3 GAS-1 gas-2
			?q=gas-                                        | GAS-1 gas-2
			?q=4006381333931                               | GAS-1
			?q=400638133393                                | ''
			?q=                                            | COCA-3 GAS-1 gas-2 P-4
			?q=++                                          | COCA-3 GAS-1 gas-2 P-4
			?q=++coca++                                    | COCA-3 GAS-1 gas-2
			?published=true                                | GAS-1 gas-2
			?published=false                               | COCA-3 P-4
			?published=                                    | COCA-3 GAS-1 gas-2 P-4
			?withoutStock=true                             | COCA-3 gas-2
			?withoutStock=false                            | GAS-1 P-4
			?q=coca&published=true                         | GAS-1 gas-2
			?q=coca&withoutStock=true                      | COCA-3 gas-2
			?published=false&withoutStock=false            | P-4
			?q=coca&published=true&withoutStock=false      | GAS-1
			?q=coca&published=false&withoutStock=true      | COCA-3
			""")
	void filtersTheList(String query, String codes) {
		insert(companyId, "GAS-1", "Coca cola", "4006381333931", 10, 9, "10.00", true);
		insert(companyId, "gas-2", "Coca zero", null, 10, 10, "10.00", true);
		insert(companyId, "COCA-3", "Agua", null, 0, 0, null, false);
		insert(companyId, "P-4", "Pan", null, 5, 2, null, false);
		Object[] expected = codes.isEmpty() ? new Object[0] : codes.split(" ");

		var answer = list(query);

		assertThat(values(answer, "code")).containsExactly(expected);
		assertThat(answer.body().get("page")).extracting("totalElements").isEqualTo(expected.length);
	}

	@Test
	void countsEveryProductThatMatches() {
		products(5);
		insert(companyId, "X", "Other", null, 1, 0, null, false);

		assertThat(list("?q=product&size=2").body().get("page"))
			.isEqualTo(Map.of("size", 2, "number", 0, "totalElements", 5, "totalPages", 3));
	}

	@Test
	void ignoresTheCaseOfLettersWithAccents() {
		product("A", "ÑANDÚ", 1);
		product("B", "Other", 1);

		assertThat(values(list("?q=" + encode("ñandú")), "code")).containsExactly("A");
	}

	// In SQL, "%" and "_" stand for any text, and "\" removes that meaning.
	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			%    | 100% juice
			0%   | 100% juice
			_    | a_b
			a_b  | a_b
			\\    | c\\d
			c\\d | c\\d
			""")
	void searchesTheSignsOfSqlAsText(String text, String name) {
		int number = 0;
		for (String each : List.of("100% juice", "1000 juice", "a_b", "axb", "c\\d", "cd")) {
			product("P" + number++, each, 1);
		}

		assertThat(values(list("?q=" + encode(text)), "name")).containsExactly(name);
	}

	@Test
	void namesTheWrongFilter() {
		assertThat(wrongField(list("?published=abc"))).isEqualTo("published");
		assertThat(wrongField(list("?withoutStock=abc"))).isEqualTo("withoutStock");
		assertThat(wrongField(list("?q=" + "a".repeat(161)))).isEqualTo("q");
		assertThat(wrongField(list("?q=a%00b"))).isEqualTo("q");
		assertThat(list("?q=" + "a".repeat(160)).status()).isEqualTo(200);
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			sort | ?sort=companyId,asc
			sort | ?sort=name,otro
			sort | ?sort=name
			sort | ?sort=name,asc,id
			sort | ?sort=name,asc&sort=code,asc
			size | ?size=0
			size | ?size=101
			size | ?size=abc
			page | ?page=-1
			page | ?page=1000001
			page | ?page=abc
			""")
	void namesTheWrongFieldOfThePage(String field, String query) {
		assertThat(wrongField(list(query))).isEqualTo(field);
	}

	@ParameterizedTest
	@ValueSource(strings = { "?q=%ZZ", "?q=%C3", "?=1" })
	void rejectsAMalformedQueryStringWithoutLoggingAnError(String query, CapturedOutput output) throws IOException {
		String response = sendAsWritten(PRODUCTS + query);

		assertThat(response).startsWith("HTTP/1.1 400").contains("Content-Type: application/problem+json");
		assertThat(new JsonMapper().readValue(response.substring(response.indexOf("\r\n\r\n") + 4), Map.class))
			.containsEntry("code", "VALIDATION_ERROR")
			.containsEntry("errors", List.of());
		assertThat(output).doesNotContain(" ERROR ", "InvalidParameterException");
	}

	// Spring reads a dot or brackets as a part inside the field. "%5B" and "%5D" are the brackets.
	@ParameterizedTest
	@ValueSource(strings = { "sort.x=1", "sort%5B0%5D=1", "sort%5Bx%5D=1", "page%5B0%5D=1", "q.x=1", "published%5B0%5D=1" })
	void ignoresAPartOfAFieldWithoutLoggingAnError(String parameter, CapturedOutput output) {
		products(3);

		var answer = list("?" + parameter);

		assertThat(values(answer, "code")).containsExactly("C-1", "C-2", "C-3");
		assertThat(output).doesNotContain(" ERROR ");
	}

	@Test
	void acceptsTheLargestPageAndSize() {
		products(1);

		assertThat(list("?size=100").status()).isEqualTo(200);
		assertThat(list("?size=1").status()).isEqualTo(200);
		assertThat(list("?page=1000000&size=100").body()).containsEntry("content", List.of());
	}

	@Test
	void neverShowsTheProductsOfAnotherCompany() {
		Long another = insertCompany("Kiosco de prueba", "30999999992");
		insert(another, "A", "Theirs", "4006381333931", 1, 0, null, false);
		// Published, priced and with nothing to sell: only its company keeps it out of those filters.
		insert(another, "B", "Sold out", null, 5, 5, "10.00", true);
		insert(companyId, "A", "Mine", "4006381333931", 1, 0, null, false);

		for (String query : List.of("", "?companyId=" + another, "?sort=code,asc&companyId=" + another,
				"?q=4006381333931", "?q=A", "?published=false", "?withoutStock=false",
				"?q=4006381333931&published=false&withoutStock=false&companyId=" + another)) {
			assertThat(values(list(query), "name")).containsExactly("Mine");
		}
		for (String query : List.of("?q=Theirs", "?published=true", "?withoutStock=true")) {
			assertThat(values(list(query), "name")).isEmpty();
		}
	}

	@Test
	void asksToSignInAndLeavesThePlatformAdministratorOut() {
		insertUser(null, "platform@prueba.example", "PLATFORM_ADMIN");
		var platform = new Browser(port);
		assertThat(platform.signIn("platform@prueba.example", PASSWORD).status()).isEqualTo(200);

		assertThat(new Browser(port).get(PRODUCTS).error()).isEqualTo("401 SESSION_REQUIRED");
		assertThat(platform.get(PRODUCTS).error()).isEqualTo("403 NOT_ALLOWED");
	}

	// java.net.URI refuses "%ZZ", so the request is written byte by byte. With HTTP/1.0 the body is not chunked.
	private String sendAsWritten(String target) throws IOException {
		try (var socket = new Socket("localhost", port)) {
			String request = "GET " + target + " HTTP/1.0\r\nHost: localhost\r\nCookie: JSESSIONID="
					+ browser.cookie("JSESSIONID") + "\r\n\r\n";
			socket.getOutputStream().write(request.getBytes(StandardCharsets.US_ASCII));
			return new String(socket.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
		}
	}

	private Object wrongField(Answer answer) {
		assertThat(answer.error()).isEqualTo("400 VALIDATION_ERROR");
		return assertThat(answer.body().get("errors")).asInstanceOf(LIST)
			.singleElement()
			.extracting("field")
			.actual();
	}

	private String encode(String text) {
		return URLEncoder.encode(text, StandardCharsets.UTF_8);
	}

	private Answer list(String query) {
		return browser.get(PRODUCTS + query);
	}

	@SuppressWarnings("unchecked")
	private List<Map<String, Object>> content(Answer answer) {
		assertThat(answer.status()).isEqualTo(200);
		return (List<Map<String, Object>>) answer.body().get("content");
	}

	private List<Object> values(Answer answer, String field) {
		return content(answer).stream().map(product -> product.get(field)).toList();
	}

	/** The statements that Hibernate prepares to answer the list, including the ones of the session. */
	private long queries(String query, int rows) {
		Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
		statistics.setStatisticsEnabled(true);
		statistics.clear();
		assertThat(content(list(query))).hasSize(rows);
		return statistics.getPrepareStatementCount();
	}

	private void products(int upTo) {
		products(1, upTo);
	}

	private void products(int from, int upTo) {
		for (int number = from; number <= upTo; number++) {
			product("C-" + number, "Product " + number, number);
		}
	}

	private Integer product(String code, String name, int stock) {
		return insert(companyId, code, name, null, stock, 0, null, false);
	}

	/** Returns the id as the number that the answer has. */
	private Integer insert(Long company, String code, String name, String barcode, int stock, int reserved, String price,
			boolean published) {
		return jdbc.queryForObject("""
				INSERT INTO product (company_id, code, name, barcode, stock, reserved, price, published)
				VALUES (?, ?, ?, ?, ?, ?, ?, ?) RETURNING id
				""", Integer.class, company, code, name, barcode, stock, reserved,
				price == null ? null : new BigDecimal(price), published);
	}

}
