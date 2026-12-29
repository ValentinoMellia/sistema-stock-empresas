package com.stockempresas.network;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.stockempresas.Browser;
import com.stockempresas.Browser.Answer;

class NetworkTest extends AbstractNetworkTest {

	private static final String NEWS = "{\"name\":\"Avisos del Centro\"}";

	@BeforeEach
	void signIn() {
		browser.signIn(EMAIL, PASSWORD);
	}

	@Test
	void createsTheNetworkAndShowsIt() {
		assertThat(browser.get(NETWORK).error()).isEqualTo("404 NOT_FOUND");

		var created = createNetwork(browser, "{\"name\":\"  Avisos del Centro  \"}");

		assertThat(created.status()).isEqualTo(201);
		Integer id = jdbc.queryForObject("SELECT id::int FROM network", Integer.class);
		assertThat(created.body()).isEqualTo(Map.of("id", id, "name", "Avisos del Centro"));
		assertThat(browser.get(NETWORK).body()).isEqualTo(created.body());
		assertThat(rows()).containsExactly("Avisos del Centro|" + companyId);
	}

	@ParameterizedTest
	@ValueSource(strings = { "{}", "{\"name\":\"\"}", "{\"name\":\"   \"}", "{\"name\":\"a\\u0000b\"}",
			"{\"name\":\"a\\u200Bb\"}", "{\"name\":\"two\\nlines\"}" })
	void namesTheFieldOfAWrongName(String json) {
		var answer = createNetwork(browser, json);

		assertWrongName(answer);
	}

	@Test
	void takesANameOfUpTo120Characters() {
		assertWrongName(createNetwork(browser, "{\"name\":\"" + "a".repeat(121) + "\"}"));
		assertThat(createNetwork(browser, "{\"name\":\"" + "a".repeat(120) + "\"}").status()).isEqualTo(201);
	}

	@ParameterizedTest
	@ValueSource(strings = { "OPERATOR", "SUPERVISOR" })
	void letsTheOthersOfTheCompanyOnlyLook(String role) {
		var other = signedIn(companyId, "otra@prueba.example", role);

		assertThat(createNetwork(other, NEWS).error()).isEqualTo("403 NOT_ALLOWED");
		assertThat(count("network")).isZero();

		createNetwork(browser, NEWS);
		assertThat(other.get(NETWORK).status()).isEqualTo(200);
	}

	@Test
	void asksToSignInWithTheCsrfTokenAndLeavesThePlatformOut() {
		var platform = signedIn(null, "platform@prueba.example", "PLATFORM_ADMIN");

		assertThat(platform.get(NETWORK).error()).isEqualTo("403 NOT_ALLOWED");
		assertThat(createNetwork(platform, NEWS).error()).isEqualTo("403 NOT_ALLOWED");
		assertThat(new Browser(port).get(NETWORK).error()).isEqualTo("401 SESSION_REQUIRED");
		assertThat(browser.sendWithoutCsrf("POST", NETWORK, NEWS).error()).isEqualTo("403 INVALID_CSRF");
		assertThat(count("network")).isZero();
	}

	@Test
	void letsOnlyACompanyThatSellsCreateItButStillShowsIt() {
		stopSelling();

		assertThat(createNetwork(browser, NEWS).error()).isEqualTo("403 COMPANY_DOES_NOT_SELL");
		assertThat(count("network")).isZero();

		jdbc.update("INSERT INTO network (company_id, name) VALUES (?, 'Old news')", companyId);
		assertThat(browser.get(NETWORK).body()).containsEntry("name", "Old news");
	}

	@Test
	void keepsOneNetworkPerCompany() {
		createNetwork(browser, NEWS);

		var second = createNetwork(browser, "{\"name\":\"Another one\"}");

		assertThat(second.error()).isEqualTo("409 NETWORK_EXISTS");
		assertThat(second.body()).containsEntry("detail", "Tu empresa ya tiene una red.");
		assertThat(rows()).containsExactly("Avisos del Centro|" + companyId);
	}

	// The screen must not say that there is a network when what failed is something else.
	@Test
	void doesNotSayThatThereIsOneWhenAnotherRuleOfTheDatabaseFails() {
		jdbc.execute("ALTER TABLE network ADD CONSTRAINT other_rule CHECK (name <> 'Avisos del Centro')");
		try {
			assertThat(createNetwork(browser, NEWS).error()).isEqualTo("500 UNEXPECTED_ERROR");
			assertThat(count("network")).isZero();
		}
		finally {
			jdbc.execute("ALTER TABLE network DROP CONSTRAINT other_rule");
		}
	}

	// Both have arrived before either is saved: asking first would let the two through.
	@Test
	void createsOnlyOneWhenTwoAdministratorsDoItAtOnce() {
		var colleague = signedIn(companyId, "pablo@prueba.example", "ADMIN");

		var answers = overlapping("LOCK TABLE network IN SHARE MODE", () -> createNetwork(browser, NEWS),
				() -> createNetwork(colleague, NEWS));

		assertThat(answers).filteredOn(answer -> answer.status() == 201).hasSize(1);
		assertThat(answers).filteredOn(answer -> answer.status() != 201)
			.extracting(Answer::error)
			.containsExactly("409 NETWORK_EXISTS");
		assertThat(count("network")).isEqualTo(1);
	}

	@Test
	void showsEachCompanyOnlyItsOwnNetwork() {
		createNetwork(browser, NEWS);
		var stranger = signedIn(insertCompany("Mayorista Norte", "30111111111"), "norte@prueba.example", "ADMIN");

		assertThat(stranger.get(NETWORK).error()).isEqualTo("404 NOT_FOUND");
		assertThat(createNetwork(stranger, "{\"name\":\"Norte\"}").status()).isEqualTo(201);
		assertThat(stranger.get(NETWORK).body()).containsEntry("name", "Norte");
		assertThat(browser.get(NETWORK).body()).containsEntry("name", "Avisos del Centro");
	}

	private void assertWrongName(Answer answer) {
		assertThat(answer.error()).isEqualTo("400 VALIDATION_ERROR");
		assertThat(answer.body().get("errors")).asList().singleElement().extracting("field").isEqualTo("name");
		assertThat(count("network")).isZero();
	}

	private Iterable<String> rows() {
		return jdbc.queryForList("SELECT concat_ws('|', name, company_id) FROM network", String.class);
	}

}
