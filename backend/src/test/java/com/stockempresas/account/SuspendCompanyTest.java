package com.stockempresas.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.InstanceOfAssertFactories.LIST;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.transaction.support.TransactionTemplate;

import com.stockempresas.AbstractApiTest;
import com.stockempresas.Browser;
import com.stockempresas.Browser.Answer;

/**
 * Sol administers the platform and suspends the distributor of Lucía. What happens to a purchase in progress is in
 * SuspensionTest, and the registrations that arrive at the same time in RegistrationTest.
 */
class SuspendCompanyTest extends AbstractApiTest {

	private static final String COMPANIES = "/api/v1/platform/companies/";

	private static final String ACTIVE = "active";

	private Long solId;

	private Browser sol;

	private Long otherCompany;

	@BeforeEach
	void signInToThePlatform() {
		solId = insertUser(null, "sol@prueba.example", "PLATFORM_ADMIN");
		sol = signedIn("sol@prueba.example");
		otherCompany = insertCompany("Kiosco Norte", "30222222222");
		insertUser(otherCompany, "pedro@prueba.example", "ADMIN");
	}

	@Test
	void suspendsWithAReasonAndReactivates() {
		var suspended = suspend("  Falta de pago ");

		assertThat(suspended.status()).isEqualTo(200);
		assertThat(suspended.body()).containsOnlyKeys("id", "name", "cuit", "type", "createdAt", "suspended",
				"suspensionReason").containsEntry("id", companyId.intValue()).containsEntry("suspended", true)
			.containsEntry("suspensionReason", "Falta de pago");
		assertThat(state(companyId)).isEqualTo("Falta de pago");
		assertThat(jdbc.queryForObject("SELECT suspended_at = ?::timestamptz FROM company WHERE id = ?", Boolean.class,
				clock.instant().toString(), companyId)).isTrue();
		assertThat(state(otherCompany)).isEqualTo(ACTIVE);

		var reactivated = reactivate();

		assertThat(reactivated.status()).isEqualTo(200);
		assertThat(reactivated.body()).containsEntry("suspended", false).containsEntry("suspensionReason", null);
		assertThat(state(companyId)).isEqualTo(ACTIVE);
	}

	@Test
	void closesTheSessionsAndHidesTheCompanyUntilItComesBack() {
		var lucia = signedIn(EMAIL);
		var pedro = signedIn("pedro@prueba.example");
		assertThat(pedro.get("/api/v1/companies/" + companyId).status()).isEqualTo(200);

		suspend("Falta de pago");

		assertThat(lucia.get("/api/v1/session").error()).isEqualTo("401 SESSION_REQUIRED");
		var refused = lucia.signIn(EMAIL, PASSWORD);
		assertThat(refused.error()).isEqualTo("403 COMPANY_SUSPENDED");
		assertThat(refused.body()).containsEntry("data", Map.of("reason", "Falta de pago"));
		assertThat(pedro.get("/api/v1/companies/" + companyId).error()).isEqualTo("404 NOT_FOUND");
		assertThat(pedro.get("/api/v1/companies/" + companyId + "/catalog").error()).isEqualTo("404 NOT_FOUND");

		reactivate();

		assertThat(lucia.signIn(EMAIL, PASSWORD).status()).isEqualTo(200);
		assertThat(pedro.get("/api/v1/companies/" + companyId).status()).isEqualTo(200);
	}

	// The first reason stays.
	@Test
	void refusesWhatIsAlreadyDone() {
		assertThat(reactivate().error()).isEqualTo("409 INVALID_STATUS");
		assertThat(state(companyId)).isEqualTo(ACTIVE);

		suspend("Falta de pago");

		assertThat(suspend("Otro motivo").error()).isEqualTo("409 INVALID_STATUS");
		assertThat(state(companyId)).isEqualTo("Falta de pago");
	}

	@Test
	void onlyOneOfTwoSimultaneousSuspensionsWins() {
		var answers = overlapping("SELECT id FROM company FOR UPDATE", () -> suspend("Falta de pago"),
				() -> suspend("Falta de pago"));

		assertThat(answers).extracting(Answer::status).containsExactlyInAnyOrder(200, 409);
		assertThat(answers).filteredOn(answer -> answer.status() == 409).extracting(Answer::error)
			.containsExactly("409 INVALID_STATUS");
		assertThat(state(companyId)).isEqualTo("Falta de pago");
	}

	@Test
	void doesNotFindACompanyThatDoesNotExist() {
		assertThat(send(sol, 999_999L, "suspend", "{\"reason\":\"Falta de pago\"}").error()).isEqualTo("404 NOT_FOUND");
		assertThat(send(sol, 999_999L, "reactivate", "").error()).isEqualTo("404 NOT_FOUND");
	}

	@ParameterizedTest
	@ValueSource(strings = { "{}", "{\"reason\":null}", "{\"reason\":\"  \"}", "{\"reason\":\"Falta\\u0000\"}" })
	void asksForAReason(String json) {
		assertWrongReason(json);
	}

	@Test
	void acceptsAReasonOfUpToFiveHundredCharacters() {
		assertWrongReason("{\"reason\":\"" + "x".repeat(501) + "\"}");

		assertThat(suspend("x".repeat(500)).status()).isEqualTo(200);
		assertThat(state(companyId)).hasSize(500);
	}

	@ParameterizedTest
	@ValueSource(strings = { "ADMIN", "SUPERVISOR", "OPERATOR" })
	void nobodyOfACompanySuspendsOrReactivates(String role) {
		jdbc.update("UPDATE app_user SET role = ? WHERE id = ?", role, userId);
		jdbc.update("UPDATE company SET suspended_at = now(), suspension_reason = 'Falta de pago' WHERE id = ?",
				otherCompany);

		assertRefused(signedIn(EMAIL), "403 NOT_ALLOWED");
	}

	@Test
	void asksForASessionAndForTheCsrfToken() {
		var visitor = new Browser(port);
		visitor.get("/api/v1/session");
		jdbc.update("UPDATE company SET suspended_at = now(), suspension_reason = 'Falta de pago' WHERE id = ?",
				otherCompany);

		assertRefused(visitor, "401 SESSION_REQUIRED");
		assertThat(sol.sendWithoutCsrf("POST", COMPANIES + companyId + "/suspend", "{\"reason\":\"x\"}").error())
			.isEqualTo("403 INVALID_CSRF");
		assertThat(sol.sendWithoutCsrf("POST", COMPANIES + otherCompany + "/reactivate", "").error())
			.isEqualTo("403 INVALID_CSRF");
		assertThat(state(companyId)).isEqualTo(ACTIVE);
		assertThat(state(otherCompany)).isEqualTo("Falta de pago");
	}

	@Test
	void answersBusyWhenTheCompanyIsNotReleased(@Autowired TransactionTemplate transaction) {
		transaction.executeWithoutResult(status -> {
			jdbc.execute("SELECT id FROM company FOR UPDATE");
			assertThat(CompletableFuture.supplyAsync(() -> suspend("Falta de pago"))).succeedsWithin(Duration.ofSeconds(8))
				.extracting(Answer::error)
				.isEqualTo("503 BUSY");
		});

		assertThat(state(companyId)).isEqualTo(ACTIVE);
	}

	@Test
	void logsWhoDidItAndToWhomWithoutTheReason(CapturedOutput output) {
		suspend("Falta de pago");
		reactivate();

		assertThat(output.toString()).containsOnlyOnce("Company suspended. companyId=" + companyId + " by=" + solId)
			.containsOnlyOnce("Company reactivated. companyId=" + companyId + " by=" + solId)
			.doesNotContain("Falta de pago", "Distribuidora de prueba", "sol@prueba.example");
	}

	// Spring MVC writes the request in its debug log.
	@Test
	void theRequestDoesNotShowItsReason() {
		assertThat(new SuspendCompanyRequest("Falta de pago")).asString().doesNotContain("Falta de pago");
	}

	private Answer suspend(String reason) {
		return send(sol, companyId, "suspend", "{\"reason\":\"" + reason + "\"}");
	}

	/** Without a body, as the screen sends it. */
	private Answer reactivate() {
		return send(sol, companyId, "reactivate", "");
	}

	private Answer send(Browser who, Long company, String action, String json) {
		return who.send("POST", COMPANIES + company + "/" + action, json);
	}

	private void assertWrongReason(String json) {
		var answer = send(sol, companyId, "suspend", json);

		assertThat(answer.error()).isEqualTo("400 VALIDATION_ERROR");
		assertThat(answer.body().get("errors")).asInstanceOf(LIST).isNotEmpty()
			.allSatisfy(error -> assertThat(error).extracting("field").isEqualTo("reason"));
		assertThat(state(companyId)).isEqualTo(ACTIVE);
	}

	private void assertRefused(Browser who, String error) {
		assertThat(List.of(send(who, companyId, "suspend", "{\"reason\":\"x\"}").error(),
				send(who, otherCompany, "reactivate", "").error())).containsOnly(error);
		assertThat(state(companyId)).isEqualTo(ACTIVE);
		assertThat(state(otherCompany)).isEqualTo("Falta de pago");
	}

	/** The reason of the suspension, as it is in the database. */
	private String state(Long company) {
		return jdbc.queryForObject("SELECT CASE WHEN suspended_at IS NULL THEN 'active' ELSE suspension_reason END "
				+ "FROM company WHERE id = ?", String.class, company);
	}

	private Browser signedIn(String email) {
		var other = new Browser(port);
		assertThat(other.signIn(email, PASSWORD).status()).isEqualTo(200);
		return other;
	}

}
