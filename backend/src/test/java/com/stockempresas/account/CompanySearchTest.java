package com.stockempresas.account;

import static org.assertj.core.api.Assertions.assertThat;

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
import org.springframework.beans.factory.annotation.Autowired;

import com.stockempresas.AbstractApiTest;
import com.stockempresas.Browser;
import com.stockempresas.Browser.Answer;

/** Each test starts with an operator of "Distribuidora de prueba". */
class CompanySearchTest extends AbstractApiTest {

	private static final String COMPANIES = "/api/v1/companies";

	@Autowired
	private EntityManagerFactory entityManagerFactory;

	@BeforeEach
	void signIn() {
		jdbc.update("UPDATE app_user SET role = 'OPERATOR' WHERE id = ?", userId);
		browser.signIn(EMAIL, PASSWORD);
	}

	@Test
	void showsOnlyTheFiveFieldsOfACompany() {
		Long id = visible("Mayorista Centro", "30111111111");
		jdbc.update("UPDATE company SET type = 'MANUFACTURER', delivers = true WHERE id = ?", id);

		var answer = find(id);

		assertThat(answer.status()).isEqualTo(200);
		assertThat(answer.body()).isEqualTo(Map.of("id", id.intValue(), "name", "Mayorista Centro", "type",
				"MANUFACTURER", "delivers", true, "sellsToCompanies", true));
	}

	@Test
	void answersTheSameForASuspendedAnUnconfirmedAndAMissingCompany() {
		Long suspended = visible("Suspendida", "30111111111");
		jdbc.update("UPDATE company SET suspended_at = now(), suspension_reason = 'Falta de pago' WHERE id = ?",
				suspended);
		Long unconfirmed = insertCompany("Sin confirmar", "30222222222");
		unconfirmedUser(unconfirmed, "nueva@prueba.example");
		Long empty = insertCompany("Sin personas", "30333333333");

		for (Long id : List.of(suspended, unconfirmed, empty, 999_999L)) {
			var answer = find(id);

			assertThat(answer.error()).isEqualTo("404 NOT_FOUND");
			assertThat(answer.body().get("detail")).isEqualTo("No lo encontramos.");
		}
		assertThat(names("")).isEmpty();
	}

	@Test
	void showsACompanyWithAtLeastOneConfirmedPerson() {
		Long id = visible("Mayorista Centro", "30111111111");
		unconfirmedUser(id, "nueva@prueba.example");

		assertThat(find(id).status()).isEqualTo(200);
		assertThat(names("")).containsExactly("Mayorista Centro");
	}

	@Test
	void listsTheOtherCompaniesByNameAsEachIsShownAlone() {
		Long second = visible("Mayorista Sur", "30222222222");
		Long first = visible("Mayorista Centro", "30111111111");
		// Two confirmed people do not repeat the company.
		insertUser(first, "otra@prueba.example", "OPERATOR");

		var answer = list("");

		assertThat(answer.status()).isEqualTo(200);
		assertThat(content(answer)).containsExactly(find(first).body(), find(second).body());
		assertThat(answer.body().get("page"))
			.isEqualTo(Map.of("size", 20, "number", 0, "totalElements", 2, "totalPages", 1));
		assertThat(names("?sort=name,desc")).containsExactly("Mayorista Sur", "Mayorista Centro");
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			''                 | Kiosco Norte, Mayorista Centro
			?q=                | Kiosco Norte, Mayorista Centro
			?q=centro          | Mayorista Centro
			?q=YORISTA         | Mayorista Centro
			?q=++norte++       | Kiosco Norte
			?q=30111111111     | Mayorista Centro
			?q=3011111111      | ''
			?q=301111111110    | ''
			?q=111111          | ''
			?q=30999999990     | ''
			?sells=true        | Mayorista Centro
			?sells=false       | Kiosco Norte
			?sells=            | Kiosco Norte, Mayorista Centro
			?q=norte&sells=true | ''
			""")
	void filtersByNameOrWholeCuitAndByWhoSells(String query, String names) {
		visible("Mayorista Centro", "30111111111");
		Long kiosk = visible("Kiosco Norte", "30222222222");
		jdbc.update("UPDATE company SET type = 'RETAILER', sells_to_companies = false WHERE id = ?", kiosk);

		assertThat(String.join(", ", names(query))).isEqualTo(names);
	}

	// In SQL, "%" and "_" stand for any text, and "\" removes that meaning.
	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			%    | A 100% Juice
			0%   | A 100% Juice
			_    | A a_b
			a_b  | A a_b
			\\    | A c\\d
			c\\d | A c\\d
			""")
	void searchesTheSignsOfSqlAsText(String text, String name) {
		int number = 0;
		for (String each : List.of("A 100% Juice", "A 1000 Juice", "A a_b", "A axb", "A c\\d", "A cd")) {
			visible(each, "3011111111" + number++);
		}

		assertThat(names("?q=" + URLEncoder.encode(text, StandardCharsets.UTF_8))).containsExactly(name);
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			sells | ?sells=abc
			q     | ?q=a%00b
			sort  | ?sort=cuit,asc
			sort  | ?sort=type,asc
			sort  | ?sort=name
			size  | ?size=101
			page  | ?page=-1
			""")
	void namesTheWrongField(String field, String query) {
		var answer = list(query);

		assertThat(answer.error()).isEqualTo("400 VALIDATION_ERROR");
		assertThat(answer.body().get("errors")).asList().singleElement().extracting("field").isEqualTo(field);
	}

	@Test
	void limitsTheSearchedText() {
		assertThat(list("?q=" + "a".repeat(161)).error()).isEqualTo("400 VALIDATION_ERROR");
		assertThat(list("?q=" + "a".repeat(160)).status()).isEqualTo(200);
	}

	// A page of 100 holds every company, so Spring Data does not ask for the total.
	@Test
	void usesTheSameQueriesForOneAndForFiftyCompanies() {
		companies(1, 1);
		long one = queries(1);

		companies(2, 50);

		assertThat(queries(50)).isEqualTo(one);
	}

	// The ids are inserted backwards, so the order of the rows on disk is not the order of the ids.
	@Test
	void showsEveryCompanyOnceWhenNamesRepeat() {
		for (int id = 1045; id > 1000; id--) {
			jdbc.update("""
					INSERT INTO company (id, name, cuit, type, sells_to_companies)
					VALUES (?, ?, ?, 'DISTRIBUTOR', true)
					""", id, "Mayorista " + id % 3, "3000000" + id);
			insertUser((long) id, id + "@prueba.example", "ADMIN");
		}
		insertUser(1001L, "second@prueba.example", "OPERATOR");

		assertThat(list("").body().get("page"))
			.isEqualTo(Map.of("size", 20, "number", 0, "totalElements", 45, "totalPages", 3));
		var seen = new ArrayList<Object>();
		for (int page = 0; page < 3; page++) {
			seen.addAll(content(list("?page=" + page)).stream().map(company -> company.get("id")).toList());
		}

		assertThat(seen).isEqualTo(jdbc.queryForList("SELECT id::int FROM company WHERE id <> ? ORDER BY name, id",
				Integer.class, companyId));
	}

	@Test
	void showsTheOwnCompanyAsOthersSeeIt() {
		assertThat(find(companyId).body()).containsEntry("name", "Distribuidora de prueba");
	}

	@Test
	void asksToSignInAndLeavesThePlatformAdministratorOut() {
		var platform = platform();
		for (String path : List.of(COMPANIES, COMPANIES + "/" + companyId)) {
			assertThat(new Browser(port).get(path).error()).isEqualTo("401 SESSION_REQUIRED");
			assertThat(platform.get(path).error()).isEqualTo("403 NOT_ALLOWED");
		}
	}

	private Browser platform() {
		insertUser(null, "platform@prueba.example", "PLATFORM_ADMIN");
		var platform = new Browser(port);
		assertThat(platform.signIn("platform@prueba.example", PASSWORD).status()).isEqualTo(200);
		return platform;
	}

	private Answer find(Long id) {
		return browser.get(COMPANIES + "/" + id);
	}

	private Answer list(String query) {
		return browser.get(COMPANIES + query);
	}

	@SuppressWarnings("unchecked")
	private List<Map<String, Object>> content(Answer answer) {
		assertThat(answer.status()).isEqualTo(200);
		return (List<Map<String, Object>>) answer.body().get("content");
	}

	private List<String> names(String query) {
		return content(list(query)).stream().map(company -> (String) company.get("name")).toList();
	}

	/** The statements that Hibernate prepares to answer the list, including the ones of the session. */
	private long queries(int rows) {
		Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
		statistics.setStatisticsEnabled(true);
		statistics.clear();
		assertThat(content(list("?size=100"))).hasSize(rows);
		return statistics.getPrepareStatementCount();
	}

	private void companies(int from, int upTo) {
		for (int number = from; number <= upTo; number++) {
			visible("Mayorista " + number, "3000000" + (1000 + number));
		}
	}

	/** A company with one confirmed person. */
	private Long visible(String name, String cuit) {
		Long id = insertCompany(name, cuit);
		insertUser(id, cuit + "@prueba.example", "ADMIN");
		return id;
	}

	private void unconfirmedUser(Long company, String email) {
		insertUser(company, email, "ADMIN");
		jdbc.update("UPDATE app_user SET email_confirmed_at = NULL WHERE email = ?", email);
	}

}
