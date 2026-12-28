package com.stockempresas.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.InstanceOfAssertFactories.LIST;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import java.util.stream.Stream;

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
import org.springframework.transaction.support.TransactionTemplate;

import com.stockempresas.AbstractApiTest;
import com.stockempresas.Browser;
import com.stockempresas.Browser.Answer;

/** Lucía is the administrator of AbstractApiTest. Carla works with her, and Pedro in another company. */
class UserManagementTest extends AbstractApiTest {

	private static final String USERS = "/api/v1/users";

	private static final String LOCK_PEOPLE = "SELECT id FROM app_user FOR UPDATE";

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

	@Test
	void changesTheRoleFromTheNextRequestWithTheSameSession() {
		var carla = signedIn(CARLA);
		assertThat(carla.get(USERS).status()).isEqualTo(403);

		var answer = changeRole(browser, carlaId, "SUPERVISOR");

		assertThat(answer.status()).isEqualTo(200);
		assertThat(answer.body()).isEqualTo(Map.of("id", carlaId.intValue(), "name", "Lucía Prueba", "email", CARLA,
				"role", "SUPERVISOR", "active", true));
		assertThat(carla.get(USERS).status()).isEqualTo(200);
		assertThat(carla.get("/api/v1/session").body()).containsEntry("role", "SUPERVISOR");
		assertThat(people()).containsExactly("lucia ADMIN true", "carla SUPERVISOR true", "pedro ADMIN true");
	}

	@Test
	void answersTheSameWhenThePersonAlreadyHasTheRole() {
		assertThat(changeRole(browser, carlaId, "OPERATOR").body()).containsEntry("role", "OPERATOR");
		// Also for the only administrator: nothing is lost.
		assertThat(changeRole(browser, userId, "ADMIN").status()).isEqualTo(200);

		assertNothingChanged();
	}

	@Test
	void changesTheRoleOfAnInactivePersonWithoutBringingThemBack() {
		change(carlaId, "active = false");

		assertThat(changeRole(browser, carlaId, "ADMIN").body()).containsEntry("role", "ADMIN").containsEntry("active", false);

		assertThat(people()).contains("carla ADMIN false");
		assertThat(changeRole(browser, userId, "OPERATOR").error()).isEqualTo("409 LAST_ADMIN");
	}

	@ParameterizedTest
	@ValueSource(strings = { "{}", "{\"role\":null}", "{\"role\":\"\"}", "{\"role\":\"BOSS\"}", "{\"role\":\"supervisor\"}",
			"{\"role\":\"PLATFORM_ADMIN\"}", "{\"role\":2}", "{\"role\":[\"ADMIN\"]}" })
	void namesTheRoleWhenItIsNotOneOfTheThree(String json) {
		assertWrongField(browser.send("PUT", USERS + "/" + carlaId + "/role", json), "role");

		assertNothingChanged();
	}

	@Test
	void deactivatesAPersonAndClosesTheirSession() {
		var carla = signedIn(CARLA);

		var answer = deactivate(browser, carlaId);

		assertThat(answer.status()).isEqualTo(204);
		assertThat(answer.response().body()).isEmpty();
		assertThat(carla.get("/api/v1/session").error()).isEqualTo("401 SESSION_REQUIRED");
		assertThat(new Browser(port).signIn(CARLA, PASSWORD).error()).isEqualTo("401 BAD_CREDENTIALS");
		assertThat(people()).containsExactly("lucia ADMIN true", "carla OPERATOR false", "pedro ADMIN true");

		assertThat(deactivate(browser, carlaId).status()).isEqualTo(204);
		assertThat(people()).contains("carla OPERATOR false");
	}

	// Carla is an administrator in name only: she is inactive or has not confirmed her email.
	@ParameterizedTest
	@ValueSource(strings = { "role = 'SUPERVISOR'", "role = 'ADMIN', active = false",
			"role = 'ADMIN', email_confirmed_at = NULL" })
	void keepsTheOnlyAdministrator(String carla) {
		change(carlaId, carla);
		var before = people();

		var answer = deactivate(browser, userId);

		assertThat(answer.error()).isEqualTo("409 LAST_ADMIN");
		assertThat(answer.body()).containsEntry("detail", "Tu empresa necesita al menos un administrador activo.");
		assertThat(changeRole(browser, userId, "SUPERVISOR").error()).isEqualTo("409 LAST_ADMIN");
		assertThat(people()).isEqualTo(before);
	}

	@Test
	void letsAnAdministratorStepDownWhenAnotherOneStays() {
		change(carlaId, "role = 'ADMIN'");

		assertThat(changeRole(browser, userId, "OPERATOR").body()).containsEntry("role", "OPERATOR");
		assertThat(people()).contains("lucia OPERATOR true", "carla ADMIN true");

		assertThat(changeRole(browser, carlaId, "OPERATOR").error()).isEqualTo("403 NOT_ALLOWED");
	}

	@Test
	void letsAnAdministratorLeaveWhenAnotherOneStays() {
		change(carlaId, "role = 'ADMIN'");

		assertThat(deactivate(browser, userId).status()).isEqualTo(204);

		assertThat(browser.get("/api/v1/session").error()).isEqualTo("401 SESSION_REQUIRED");
		assertThat(people()).contains("lucia ADMIN false", "carla ADMIN true");
	}

	@Test
	void answersNotFoundForAnyoneOutsideTheCompany() {
		Long platformId = insertUser(null, "platform@prueba.example", "PLATFORM_ADMIN");
		var before = people();

		for (Long id : List.of(pedroId, platformId, 999_999_999L)) {
			assertThat(changeRole(browser, id, "OPERATOR").error()).isEqualTo("404 NOT_FOUND");
			assertThat(deactivate(browser, id).error()).isEqualTo("404 NOT_FOUND");
		}

		assertThat(people()).isEqualTo(before);
	}

	@Test
	void letsOnlyAnAdministratorMakeChanges() {
		Long otherId = insertUser(companyId, "ana@prueba.example", "OPERATOR");
		insertUser(null, "platform@prueba.example", "PLATFORM_ADMIN");
		var before = people();
		var carla = signedIn(CARLA);

		assertRefused(carla, otherId, "403 NOT_ALLOWED");
		change(carlaId, "role = 'SUPERVISOR'");
		assertRefused(carla, otherId, "403 NOT_ALLOWED");
		assertRefused(carla, carlaId, "403 NOT_ALLOWED");
		change(carlaId, "role = 'OPERATOR'");
		assertRefused(signedIn("platform@prueba.example"), otherId, "403 NOT_ALLOWED");
		var nobody = new Browser(port);
		nobody.get("/api/v1/session");
		assertRefused(nobody, otherId, "401 SESSION_REQUIRED");
		assertThat(browser.sendWithoutCsrf("PUT", USERS + "/" + otherId + "/role", "{\"role\":\"ADMIN\"}").error())
			.isEqualTo("403 INVALID_CSRF");
		assertThat(browser.sendWithoutCsrf("POST", USERS + "/" + otherId + "/deactivate", "").error())
			.isEqualTo("403 INVALID_CSRF");

		assertThat(people()).isEqualTo(before);
	}

	@Test
	void logsEachChangeWithNumbersOnly(CapturedOutput output) {
		changeRole(browser, carlaId, "SUPERVISOR");
		changeRole(browser, carlaId, "SUPERVISOR");
		deactivate(browser, carlaId);
		deactivate(browser, carlaId);

		assertThat(output.toString())
			.containsOnlyOnce("Role changed from OPERATOR to SUPERVISOR. userId=" + carlaId + " by=" + userId)
			.containsOnlyOnce("User deactivated. userId=" + carlaId + " by=" + userId)
			.doesNotContain(CARLA, EMAIL, "Lucía Prueba");
	}

	// Whoever goes first wins. The other one is no longer an administrator, or is the last one left.
	@ParameterizedTest
	@CsvSource({ "true, true, 204, 204", "false, false, 200, 200", "true, false, 204, 200" })
	void leavesOneAdministratorWhenTwoActAtOnce(boolean luciaDeactivates, boolean carlaDeactivates, int luciaDone,
			int carlaDone) {
		change(carlaId, "role = 'ADMIN'");
		var carla = signedIn(CARLA);

		var onEachOther = overlapping(LOCK_PEOPLE, () -> stepDown(browser, carlaId, luciaDeactivates),
				() -> stepDown(carla, userId, carlaDeactivates));

		assertOneDone(onEachOther, luciaDone, carlaDone, "403 NOT_ALLOWED");

		change(userId, "role = 'ADMIN', active = true");
		change(carlaId, "role = 'ADMIN', active = true");
		var lucia = signedIn(EMAIL);
		var carlaAgain = signedIn(CARLA);

		var onThemselves = overlapping(LOCK_PEOPLE, () -> stepDown(lucia, userId, luciaDeactivates),
				() -> stepDown(carlaAgain, carlaId, carlaDeactivates));

		assertOneDone(onThemselves, luciaDone, carlaDone, "409 LAST_ADMIN");
	}

	// The session was right when the request arrived. The answer depends on how the person is once it is their turn.
	@ParameterizedTest
	@ValueSource(strings = { "role = 'SUPERVISOR'", "active = false" })
	void refusesWhoeverStoppedBeingAnAdministratorWhileWaiting(String lucia) {
		insertUser(companyId, "ana@prueba.example", "ADMIN");
		String sql = "UPDATE app_user SET " + lucia + " WHERE id = " + userId + "; " + LOCK_PEOPLE
				+ "; SELECT id FROM company FOR UPDATE";

		var answers = overlapping(sql, () -> changeRole(browser, carlaId, "ADMIN"), () -> deactivate(browser, carlaId));

		assertThat(answers).extracting(this::result).containsOnly("403 NOT_ALLOWED");
		assertThat(people()).contains("carla OPERATOR true");
	}

	@Test
	void changesNothingWhenTheCompanyIsSuspendedWhileWaiting() {
		var answers = overlapping("UPDATE company SET suspended_at = now(), suspension_reason = 'Falta de pago' WHERE id = "
				+ companyId, () -> changeRole(browser, carlaId, "SUPERVISOR"), () -> deactivate(browser, carlaId));

		assertThat(answers).extracting(this::result).containsOnly("403 NOT_ALLOWED");
		assertNothingChanged();
	}

	// Three failures are being stored when the change arrives, and one more comes at the same time.
	// The second case is an administrator who leaves: the one who asks and the person are the same.
	@ParameterizedTest
	@ValueSource(strings = { CARLA, EMAIL })
	void keepsTheFailedAttemptsCountedDuringADeactivation(String email) {
		insertUser(companyId, "ana@prueba.example", "ADMIN");
		Long id = email.equals(EMAIL) ? userId : carlaId;

		var answers = overlapping("UPDATE app_user SET failed_attempts = 3 WHERE id = " + id,
				() -> deactivate(browser, id), () -> new Browser(port).signIn(email, "wrong"));

		assertThat(answers).extracting(Answer::status).containsExactly(204, 401);
		assertThat(jdbc.queryForMap("SELECT active, failed_attempts FROM app_user WHERE id = ?", id))
			.isEqualTo(Map.of("active", false, "failed_attempts", 4));
	}

	@ParameterizedTest
	@ValueSource(strings = { "SELECT id FROM company FOR UPDATE", LOCK_PEOPLE })
	void answersBusyWhenTheRowsAreNotReleased(String sql, @Autowired TransactionTemplate transaction) {
		transaction.executeWithoutResult(status -> {
			jdbc.execute(sql);
			long start = System.nanoTime();
			var answers = Stream.<Supplier<Answer>>of(() -> changeRole(browser, carlaId, "SUPERVISOR"),
					() -> deactivate(browser, carlaId)).map(CompletableFuture::supplyAsync).toList();
			assertThat(answers).allSatisfy(answer -> assertThat(answer).succeedsWithin(Duration.ofSeconds(15))
				.satisfies(busy -> {
					assertThat(result(busy)).isEqualTo("503 BUSY");
					assertThat(busy.body()).containsEntry("detail",
							"Otra operación está en curso y no se guardó nada. Probá de nuevo.");
				}));
			assertThat(Duration.ofNanos(System.nanoTime() - start)).isGreaterThanOrEqualTo(Duration.ofSeconds(3));
		});

		assertNothingChanged();
	}

	// Without the permission they are refused before waiting for the company.
	@Test
	void refusesAnOperatorWithoutWaitingForTheCompany(@Autowired TransactionTemplate transaction) {
		var carla = signedIn(CARLA);

		transaction.executeWithoutResult(status -> {
			jdbc.execute("SELECT id FROM company FOR UPDATE");
			assertRefused(carla, userId, "403 NOT_ALLOWED");
		});

		assertNothingChanged();
	}

	/** A 204 has no body to read the code from. */
	private String result(Answer answer) {
		return answer.status() == 204 ? "204" : answer.error();
	}

	private Answer stepDown(Browser who, Long id, boolean deactivates) {
		return deactivates ? deactivate(who, id) : changeRole(who, id, "OPERATOR");
	}

	private void assertOneDone(List<Answer> answers, int firstDone, int secondDone, String refusal) {
		boolean firstWon = answers.get(0).status() == firstDone;
		assertThat(answers.get(firstWon ? 0 : 1).status()).isEqualTo(firstWon ? firstDone : secondDone);
		assertThat(result(answers.get(firstWon ? 1 : 0))).isEqualTo(refusal);
		assertThat(people()).filteredOn(person -> person.matches("(lucia|carla) ADMIN true")).hasSize(1);
	}

	private Answer changeRole(Browser who, Long id, String role) {
		return who.send("PUT", USERS + "/" + id + "/role", "{\"role\":\"" + role + "\"}");
	}

	private Answer deactivate(Browser who, Long id) {
		return who.send("POST", USERS + "/" + id + "/deactivate", "");
	}

	private void assertRefused(Browser who, Long id, String error) {
		assertThat(changeRole(who, id, "ADMIN").error()).isEqualTo(error);
		assertThat(deactivate(who, id).error()).isEqualTo(error);
	}

	/** Everyone in the database, such as "carla OPERATOR true". */
	private List<String> people() {
		return jdbc.queryForList("""
				SELECT split_part(email, '@', 1) || ' ' || role || ' ' || active FROM app_user ORDER BY id
				""", String.class);
	}

	private void assertNothingChanged() {
		assertThat(people()).containsExactly("lucia ADMIN true", "carla OPERATOR true", "pedro ADMIN true");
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
