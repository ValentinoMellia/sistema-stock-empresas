package com.stockempresas.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.InstanceOfAssertFactories.LIST;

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

/** Lucía is the administrator of AbstractApiTest. Carla works with her, and Pedro in another company. */
class UserManagementTest extends AbstractApiTest {

	private static final String USERS = "/api/v1/users";

	private static final String CARLA = "carla@prueba.example";

	private static final String PEDRO = "pedro@prueba.example";

	@Autowired
	private EntityManagerFactory entityManagerFactory;

	private Long carlaId;

	private Long pedroId;

	@BeforeEach
	void signInAndAddPeople() {
		carlaId = insertUser(companyId, CARLA, "OPERATOR");
		pedroId = insertUser(insertCompany("Kiosco de prueba", "30999999992"), PEDRO, "ADMIN");
		browser.signIn(EMAIL, PASSWORD);
	}

	@Test
	void listsThePeopleOfTheCompanyWithFiveFieldsOnly() {
		change(carlaId, "active = false, failed_attempts = 3, locked_until = now()");

		var answer = browser.get(USERS + "?sort=email,asc");

		assertThat(answer.status()).isEqualTo(200);
		assertThat(answer.body()).containsOnlyKeys("content", "page")
			.containsEntry("page", Map.of("size", 20, "number", 0, "totalElements", 2, "totalPages", 1));
		assertThat(content(answer)).containsExactly(
				Map.of("id", carlaId.intValue(), "name", "Lucía Prueba", "email", CARLA, "role", "OPERATOR", "active", false),
				Map.of("id", userId.intValue(), "name", "Lucía Prueba", "email", EMAIL, "role", "ADMIN", "active", true));
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			''               | b c a
			?sort=name,desc  | a c b
			?sort=email,asc  | a b c
			?sort=email,desc | c b a
			?sort=role,asc   | c a b
			?sort=role,desc  | b a c
			""")
	void sortsByEachAllowedField(String query, String emails) {
		jdbc.update("DELETE FROM app_user WHERE id = ?", carlaId);
		change(userId, "email = 'c', name = 'Bbbb'");
		change(insertUser(companyId, "a", "OPERATOR"), "name = 'Cccc'");
		change(insertUser(companyId, "b", "SUPERVISOR"), "name = 'Aaaa'");

		assertThat(emails(browser.get(USERS + query))).containsExactly((Object[]) emails.split(" "));
	}

	@ParameterizedTest
	@ValueSource(strings = { "phone,asc", "passwordHash,asc", "active,asc", "company.name,asc", "name" })
	void refusesToSortByAnythingElse(String sort) {
		assertWrongField(browser.get(USERS + "?sort=" + sort), "sort");
	}

	// Everyone has the same name, so only the id decides the order.
	@Test
	void showsEachPersonOnceAcrossThePages() {
		people(43);

		var first = browser.get(USERS + "?size=30");
		var second = browser.get(USERS + "?size=30&page=1");

		assertThat(first.body()).containsEntry("page", Map.of("size", 30, "number", 0, "totalElements", 45, "totalPages", 2));
		assertThat(emails(first)).hasSize(30).doesNotContainAnyElementsOf(emails(second));
		assertThat(emails(second)).hasSize(15);
	}

	@Test
	void usesTheSameQueriesForOneAndForFiftyPeople() {
		jdbc.update("DELETE FROM app_user WHERE id = ?", carlaId);
		long one = queries(1);

		people(49);

		assertThat(queries(50)).isEqualTo(one);
	}

	@Test
	void showsTheListOnlyToSupervisorsAndAdministrators() {
		insertUser(null, "platform@prueba.example", "PLATFORM_ADMIN");
		var carla = signedIn(CARLA);

		assertThat(carla.get(USERS).error()).isEqualTo("403 NOT_ALLOWED");
		assertThat(signedIn("platform@prueba.example").get(USERS).error()).isEqualTo("403 NOT_ALLOWED");
		assertThat(new Browser(port).get(USERS).error()).isEqualTo("401 SESSION_REQUIRED");
		change(carlaId, "role = 'SUPERVISOR'");
		assertThat(carla.get(USERS).status()).isEqualTo(200);
	}

	private void people(int howMany) {
		for (int number = 0; number < howMany; number++) {
			insertUser(companyId, "person" + number + "@prueba.example", "OPERATOR");
		}
	}

	private Browser signedIn(String email) {
		var other = new Browser(port);
		assertThat(other.signIn(email, PASSWORD).status()).isEqualTo(200);
		return other;
	}

	private void change(Long id, String values) {
		jdbc.update("UPDATE app_user SET " + values + " WHERE id = ?", id);
	}

	@SuppressWarnings("unchecked")
	private List<Map<String, Object>> content(Answer answer) {
		assertThat(answer.status()).isEqualTo(200);
		return (List<Map<String, Object>>) answer.body().get("content");
	}

	private List<Object> emails(Answer answer) {
		return content(answer).stream().map(person -> person.get("email")).toList();
	}

	private void assertWrongField(Answer answer, String field) {
		assertThat(answer.error()).isEqualTo("400 VALIDATION_ERROR");
		assertThat(answer.body().get("errors")).asInstanceOf(LIST).singleElement().extracting("field").isEqualTo(field);
	}

	/** The statements that Hibernate prepares to answer the list, including the ones of the session. */
	private long queries(int rows) {
		Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
		statistics.setStatisticsEnabled(true);
		statistics.clear();
		assertThat(content(browser.get(USERS + "?size=100"))).hasSize(rows);
		return statistics.getPrepareStatementCount();
	}

}
