package com.stockempresas.account;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.stockempresas.AbstractApiTest;
import com.stockempresas.Browser;
import com.stockempresas.Browser.Answer;

/** Each test starts with an operator of "Distribuidora de prueba". */
class CompanySearchTest extends AbstractApiTest {

	private static final String COMPANIES = "/api/v1/companies";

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
	}

	@Test
	void showsACompanyWithAtLeastOneConfirmedPerson() {
		Long id = visible("Mayorista Centro", "30111111111");
		unconfirmedUser(id, "nueva@prueba.example");

		assertThat(find(id).status()).isEqualTo(200);
	}

	@Test
	void showsTheOwnCompanyAsOthersSeeIt() {
		assertThat(find(companyId).body()).containsEntry("name", "Distribuidora de prueba");
	}

	@Test
	void asksToSignInAndLeavesThePlatformAdministratorOut() {
		assertThat(new Browser(port).get(COMPANIES + "/" + companyId).error()).isEqualTo("401 SESSION_REQUIRED");
		assertThat(platform().get(COMPANIES + "/" + companyId).error()).isEqualTo("403 NOT_ALLOWED");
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
