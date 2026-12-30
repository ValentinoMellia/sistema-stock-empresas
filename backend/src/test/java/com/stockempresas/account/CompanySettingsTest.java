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
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.transaction.support.TransactionTemplate;

import com.stockempresas.AbstractApiTest;
import com.stockempresas.Browser;
import com.stockempresas.Browser.Answer;

/**
 * Lucía is the administrator of a distributor that sells and does not deliver. Carla works with her, and Pedro in
 * another company. What the purchases allow is in StopSellingTest.
 */
class CompanySettingsTest extends AbstractApiTest {

	private static final String SETTINGS = "/api/v1/company/settings";

	private static final String CARLA = "carla@prueba.example";

	private static final String UNCHANGED = "DISTRIBUTOR|t|f";

	private Long carlaId;

	private Long otherCompany;

	@BeforeEach
	void signInAndAddPeople() {
		carlaId = insertUser(companyId, CARLA, "OPERATOR");
		otherCompany = insertCompany("Mayorista de prueba", "30999999992");
		insertUser(otherCompany, "pedro@prueba.example", "ADMIN");
		browser.signIn(EMAIL, PASSWORD);
	}

	@Test
	void showsTheThreeSettings() {
		var answer = browser.get(SETTINGS);

		assertThat(answer.status()).isEqualTo(200);
		assertThat(answer.body()).isEqualTo(Map.of("type", "DISTRIBUTOR", "sellsToCompanies", true, "delivers", false));
	}

	// The type decides nothing by itself: a retailer can sell and a manufacturer may not.
	@ParameterizedTest
	@CsvSource({ "RETAILER, true, true", "MANUFACTURER, false, false", "SUBDISTRIBUTOR, false, true",
			"DISTRIBUTOR, true, false" })
	void savesTheThreeSettingsOfTheOwnCompany(String type, boolean sells, boolean delivers) {
		var answer = change(browser, type, sells, delivers);

		var expected = Map.of("type", type, "sellsToCompanies", sells, "delivers", delivers);
		assertThat(answer.status()).isEqualTo(200);
		assertThat(answer.body()).isEqualTo(expected);
		assertThat(browser.get(SETTINGS).body()).isEqualTo(expected);
		assertThat(settings(companyId)).isEqualTo("%s|%s|%s".formatted(type, sells ? "t" : "f", delivers ? "t" : "f"));
		assertThat(settings(otherCompany)).isEqualTo(UNCHANGED);
		assertThat(jdbc.queryForMap("SELECT name, cuit FROM company WHERE id = ?", companyId))
			.isEqualTo(Map.of("name", "Distribuidora de prueba", "cuit", "30999999990"));
	}

	@Test
	void appliesFromTheNextRequestOfEveryoneInTheCompany() {
		var carla = signedIn(CARLA);

		assertThat(change(browser, "DISTRIBUTOR", false, false).status()).isEqualTo(200);
		assertThat(carla.get("/api/v1/session").body()).containsEntry("sellsToCompanies", false);

		assertThat(change(browser, "DISTRIBUTOR", true, false).status()).isEqualTo(200);
		assertThat(carla.get("/api/v1/session").body()).containsEntry("sellsToCompanies", true);
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			type             | {"sellsToCompanies":false,"delivers":true}
			type             | {"type":null,"sellsToCompanies":false,"delivers":true}
			type             | {"type":"SHOP","sellsToCompanies":false,"delivers":true}
			type             | {"type":"retailer","sellsToCompanies":false,"delivers":true}
			sellsToCompanies | {"type":"RETAILER","delivers":true}
			sellsToCompanies | {"type":"RETAILER","sellsToCompanies":null,"delivers":true}
			sellsToCompanies | {"type":"RETAILER","sellsToCompanies":"si","delivers":true}
			delivers         | {"type":"RETAILER","sellsToCompanies":false}
			delivers         | {"type":"RETAILER","sellsToCompanies":false,"delivers":null}
			delivers         | {"type":"RETAILER","sellsToCompanies":false,"delivers":"si"}
			""")
	void namesTheWrongField(String field, String json) {
		var answer = browser.send("PUT", SETTINGS, json);

		assertThat(answer.error()).isEqualTo("400 VALIDATION_ERROR");
		assertThat(answer.body().get("errors")).asInstanceOf(LIST).singleElement().extracting("field").isEqualTo(field);
		assertNothingChanged();
	}

	@Test
	void letsOnlyAnAdministratorIn() {
		insertUser(null, "platform@prueba.example", "PLATFORM_ADMIN");
		var carla = signedIn(CARLA);
		var visitor = new Browser(port);
		visitor.get("/api/v1/session");

		assertRefused(carla, "403 NOT_ALLOWED");
		jdbc.update("UPDATE app_user SET role = 'SUPERVISOR' WHERE id = ?", carlaId);
		assertRefused(carla, "403 NOT_ALLOWED");
		assertRefused(signedIn("platform@prueba.example"), "403 NOT_ALLOWED");
		assertRefused(visitor, "401 SESSION_REQUIRED");
		assertThat(browser.sendWithoutCsrf("PUT", SETTINGS, json("RETAILER", false, true)).error())
			.isEqualTo("403 INVALID_CSRF");

		assertNothingChanged();
	}

	// The session was right when the request arrived. The answer depends on how things are once it is their turn.
	@ParameterizedTest
	@ValueSource(strings = { "UPDATE app_user SET role = 'SUPERVISOR' WHERE id = %1$d",
			"UPDATE app_user SET active = false WHERE id = %1$d",
			"UPDATE company SET suspended_at = now(), suspension_reason = 'Falta de pago' WHERE id = %2$d" })
	void refusesWhoeverLostThePermissionWhileWaiting(String meanwhile) {
		var answers = overlapping(meanwhile.formatted(userId, companyId) + "; SELECT id FROM company FOR UPDATE",
				() -> change(browser, "RETAILER", false, true));

		assertThat(answers).extracting(Answer::error).containsExactly("403 NOT_ALLOWED");
		assertNothingChanged();
	}

	@Test
	void answersBusyWhenTheCompanyIsNotReleased(@Autowired TransactionTemplate transaction) {
		transaction.executeWithoutResult(status -> {
			jdbc.execute("SELECT id FROM company FOR UPDATE");
			var answer = CompletableFuture.supplyAsync(() -> change(browser, "RETAILER", false, true));
			assertThat(answer).succeedsWithin(Duration.ofSeconds(8)).extracting(Answer::error).isEqualTo("503 BUSY");
		});

		assertNothingChanged();
	}

	@Test
	void logsEachChangeWithNumbersOnly(CapturedOutput output) {
		change(browser, "RETAILER", false, true);

		assertThat(output.toString())
			.containsOnlyOnce("Company settings changed. companyId=" + companyId + " by=" + userId)
			.doesNotContain(EMAIL, "Distribuidora de prueba", "Lucía Prueba");
	}

	private Answer change(Browser who, String type, boolean sells, boolean delivers) {
		return who.send("PUT", SETTINGS, json(type, sells, delivers));
	}

	private String json(String type, boolean sells, boolean delivers) {
		return "{\"type\":\"%s\",\"sellsToCompanies\":%s,\"delivers\":%s}".formatted(type, sells, delivers);
	}

	private void assertRefused(Browser who, String error) {
		assertThat(List.of(who.get(SETTINGS).error(), change(who, "RETAILER", false, true).error())).containsOnly(error);
	}

	private void assertNothingChanged() {
		assertThat(settings(companyId)).isEqualTo(UNCHANGED);
	}

	/** Type, if it sells and if it delivers, as they are in the database. */
	private String settings(Long company) {
		return jdbc.queryForObject("SELECT concat_ws('|', type, sells_to_companies, delivers) FROM company WHERE id = ?",
				String.class, company);
	}

	private Browser signedIn(String email) {
		var other = new Browser(port);
		assertThat(other.signIn(email, PASSWORD).status()).isEqualTo(200);
		return other;
	}

}
