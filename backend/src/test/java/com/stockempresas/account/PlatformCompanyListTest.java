package com.stockempresas.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.InstanceOfAssertFactories.LIST;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashMap;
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

import com.stockempresas.AbstractApiTest;
import com.stockempresas.Browser;
import com.stockempresas.Browser.Answer;

/** Sol administers the platform. Every test starts with the distributor of Lucía already registered. */
class PlatformCompanyListTest extends AbstractApiTest {

	private static final String COMPANIES = "/api/v1/platform/companies";

	private Browser sol;

	@Autowired
	private EntityManagerFactory entityManagerFactory;

	@BeforeEach
	void signInToThePlatform() {
		insertUser(null, "sol@prueba.example", "PLATFORM_ADMIN");
		sol = signedIn("sol@prueba.example");
	}

	// No emails, phones or amounts: exactly these seven fields.
	@Test
	void showsSevenFieldsOfEachCompany() {
		Long kiosk = suspended("Kiosco Norte", "30222222222");

		var answer = sol.get(COMPANIES);

		assertThat(content(answer)).containsExactly(company(companyId, "Distribuidora de prueba", "30999999990", null),
				company(kiosk, "Kiosco Norte", "30222222222", "Falta de pago"));
		assertThat(answer.body().get("page"))
			.isEqualTo(Map.of("size", 20, "number", 0, "totalElements", 2, "totalPages", 1));
	}

	// The search between companies hides all of these.
	@Test
	void alsoShowsWhoIsSuspendedOrDidNotConfirmTheEmail() {
		suspended("Suspendida", "30111111111");
		Long unconfirmed = insertCompany("Sin confirmar", "30222222222");
		insertUser(unconfirmed, "nueva@prueba.example", "ADMIN");
		jdbc.update("UPDATE app_user SET email_confirmed_at = NULL WHERE company_id = ?", unconfirmed);

		assertThat(names("")).containsExactly("Distribuidora de prueba", "Sin confirmar", "Suspendida");
		assertThat(names("?sort=name,desc")).containsExactly("Suspendida", "Sin confirmar", "Distribuidora de prueba");
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			?q=                          | Distribuidora de prueba, Kiosco 100%, Kiosco Norte
			?q=++KIOSCO++                | Kiosco 100%, Kiosco Norte
			?q=30222222222               | Kiosco Norte
			?q=30-22222222-2             | Kiosco Norte
			?q=3022222222                | ''
			?q=-                         | ''
			?q=%25                       | Kiosco 100%
			?q=_                         | ''
			?suspended=true              | Kiosco Norte
			?suspended=false             | Distribuidora de prueba, Kiosco 100%
			?suspended=                  | Distribuidora de prueba, Kiosco 100%, Kiosco Norte
			?q=kiosco&suspended=true     | Kiosco Norte
			?q=30222222222&suspended=false | ''
			""")
	void filtersByNameOrWholeCuitAndByWhoIsSuspended(String query, String names) {
		insertCompany("Kiosco 100%", "30111111111");
		suspended("Kiosco Norte", "30222222222");

		assertThat(String.join(", ", names(query))).isEqualTo(names);
	}

	@ParameterizedTest
	@CsvSource({ "suspended, ?suspended=maybe", "q, ?q=%00", "sort, '?sort=cuit,asc'", "size, ?size=101" })
	void namesTheWrongParameter(String field, String query) {
		assertWrong(field, query);
	}

	@Test
	void refusesATextLongerThanAnyName() {
		assertWrong("q", "?q=" + "x".repeat(161));
	}

	@Test
	void makesTheSameQueriesWithOneCompanyAndWithFifty() {
		long withOne = queries(1);
		for (int number = 1; number < 50; number++) {
			suspended("Kiosco " + number, "3000000" + (1000 + number));
		}

		assertThat(queries(50)).isEqualTo(withOne);
	}

	@ParameterizedTest
	@ValueSource(strings = { "ADMIN", "SUPERVISOR", "OPERATOR" })
	void nobodyOfACompanySeesTheList(String role) {
		jdbc.update("UPDATE app_user SET role = ? WHERE id = ?", role, userId);

		assertThat(signedIn(EMAIL).get(COMPANIES).error()).isEqualTo("403 NOT_ALLOWED");
		assertThat(new Browser(port).get(COMPANIES).error()).isEqualTo("401 SESSION_REQUIRED");
	}

	@ParameterizedTest
	@ValueSource(strings = { "products", "purchases", "shipments", "network", "network/members", "memberships", "news",
			"users", "invitations", "company/settings", "companies" })
	void thePlatformSeesNothingOfTheCompanies(String list) {
		assertThat(sol.get("/api/v1/" + list).error()).isEqualTo("403 NOT_ALLOWED");
	}

	private Map<String, Object> company(Long id, String name, String cuit, String suspensionReason) {
		var company = new HashMap<String, Object>(Map.of("id", id.intValue(), "name", name, "cuit", cuit, "type",
				"DISTRIBUTOR", "createdAt", createdAt(id).toString(), "suspended", suspensionReason != null));
		company.put("suspensionReason", suspensionReason);
		return company;
	}

	private Instant createdAt(Long id) {
		return jdbc.queryForObject("SELECT created_at FROM company WHERE id = ?", Timestamp.class, id).toInstant();
	}

	private Long suspended(String name, String cuit) {
		Long id = insertCompany(name, cuit);
		jdbc.update("UPDATE company SET suspended_at = now(), suspension_reason = 'Falta de pago' WHERE id = ?", id);
		return id;
	}

	private void assertWrong(String field, String query) {
		var answer = sol.get(COMPANIES + query);

		assertThat(answer.error()).isEqualTo("400 VALIDATION_ERROR");
		assertThat(answer.body().get("errors")).asInstanceOf(LIST).singleElement().extracting("field").isEqualTo(field);
	}

	@SuppressWarnings("unchecked")
	private List<Map<String, Object>> content(Answer answer) {
		assertThat(answer.status()).isEqualTo(200);
		return (List<Map<String, Object>>) answer.body().get("content");
	}

	private List<String> names(String query) {
		return content(sol.get(COMPANIES + query)).stream().map(company -> (String) company.get("name")).toList();
	}

	/** The statements that Hibernate prepares to answer the list, including the ones of the session. */
	private long queries(int rows) {
		Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
		statistics.setStatisticsEnabled(true);
		statistics.clear();
		assertThat(content(sol.get(COMPANIES + "?size=" + rows))).hasSize(rows);
		return statistics.getPrepareStatementCount();
	}

	private Browser signedIn(String email) {
		var other = new Browser(port);
		assertThat(other.signIn(email, PASSWORD).status()).isEqualTo(200);
		return other;
	}

}
