package com.stockempresas.purchase;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;

import com.stockempresas.Browser;
import com.stockempresas.Browser.Answer;
import com.stockempresas.account.Role;
import com.stockempresas.account.SignedInUser;

/**
 * Pedro asked for 10 sodas and 5 packs of chips, and nobody answered yet. The distributor has 300 and 50. After
 * each test, what is reserved has to be what was accepted.
 */
abstract class AbstractAnswerTest extends AbstractPurchaseTest {

	protected static final String BEFORE = "SODA|300|0|0,CHIPS|50|0|0";

	protected static final String RESERVED = "SODA|300|10|0,CHIPS|50|5|0";

	protected static final String REASON = "No llegamos con el reparto";

	protected Long purchase;

	@BeforeEach
	void sendAPurchase() {
		jdbc.update("UPDATE product SET stock = 300, reserved = 0 WHERE id = ?", soda);
		purchase = send(line(soda, 10, "1500.00"), line(chips, 5, "700.00"));
	}

	@AfterEach
	void reservesWhatWasAccepted() {
		stopFailing();
		assertReservedIsWhatWasAccepted();
	}

	protected Long send(String... lines) {
		var answer = pedro.sendWithHeader("Idempotency-Key", UUID.randomUUID().toString(), "POST", PURCHASES,
				"{\"supplierId\":" + companyId + ",\"lines\":[" + String.join(",", lines) + "]}");
		assertThat(answer.status()).isEqualTo(201);
		return ((Number) answer.body().get("id")).longValue();
	}

	protected String line(Long product, int quantity, String seenPrice) {
		return "{\"productId\":%d,\"quantity\":%d,\"seenPrice\":%s}".formatted(product, quantity, seenPrice);
	}

	protected Answer act(Browser person, Long id, String action, String json) {
		return person.send("POST", PURCHASES + "/" + id + "/" + action, json);
	}

	protected Answer accept(int version) {
		return act(browser, purchase, "accept", version(version));
	}

	protected Answer reject(int version, String reason) {
		return act(browser, purchase, "reject", "{\"version\":" + version + ",\"reason\":\"" + reason + "\"}");
	}

	protected String version(int version) {
		return "{\"version\":" + version + "}";
	}

	protected Browser anotherSeller() {
		insertUser(companyId, "carla@prueba.example", "OPERATOR");
		return signedIn("carla@prueba.example");
	}

	protected Answer sell(Long product, int quantity) {
		return browser.sendWithHeader("Idempotency-Key", UUID.randomUUID().toString(), "POST",
				"/api/v1/products/" + product + "/movements", "{\"type\":\"OUTBOUND\",\"quantity\":" + quantity + "}");
	}

	/** For what the API cannot ask of a service. */
	protected void asLucia(Consumer<SignedInUser> work) {
		var lucia = new SignedInUser(userId, "Lucía Prueba", Role.OPERATOR, companyId, "Distribuidora de prueba", true, false,
				null);
		SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(lucia, null,
				AuthorityUtils.createAuthorityList("ROLE_OPERATOR")));
		try {
			work.accept(lucia);
		}
		finally {
			SecurityContextHolder.clearContext();
		}
	}

	/** Each one that lost says only that: the other person changed it. */
	protected void assertOneWon(List<Answer> answers) {
		assertThat(answers).extracting(Answer::status).containsExactlyInAnyOrder(200, 409);
		assertThat(answers).filteredOn(answer -> answer.status() == 409).extracting(Answer::error)
			.containsExactly("409 VERSION_CONFLICT");
	}

	protected void assertPurchase(String statusAndVersion) {
		assertThat(rows("SELECT concat_ws('|', status, version) FROM purchase WHERE id = " + purchase))
			.containsExactly(statusAndVersion);
	}

	protected void assertEvents(String... types) {
		assertThat(rows("SELECT type FROM purchase_event WHERE purchase_id = " + purchase + " ORDER BY id"))
			.containsExactly(types);
	}

	/** What was accepted of each line, with a dash while there is no answer. */
	protected void assertAccepted(String... quantities) {
		assertThat(rows("SELECT coalesce(accepted_quantity::text, '-') FROM purchase_line WHERE purchase_id = " + purchase
				+ " ORDER BY id")).containsExactly(quantities);
	}

	protected void assertNothingChanged() {
		assertProducts(BEFORE);
		assertPurchase("SENT|0");
		assertEvents("SENT");
		assertAccepted("-", "-");
	}

	/** Everything that a refused answer must not change. */
	protected String stored() {
		return rows("""
				SELECT concat((SELECT string_agg(p::text, ',' ORDER BY id) FROM purchase p),
				(SELECT string_agg(l::text, ',' ORDER BY id) FROM purchase_line l),
				(SELECT string_agg(e::text, ',' ORDER BY id) FROM purchase_event e),
				(SELECT string_agg(p::text, ',' ORDER BY id) FROM product p))""").getFirst();
	}

	/**
	 * The database fails in that step. The probe is a sequence because a rollback does not undo it: it keeps what the
	 * transaction saw, so the test knows that there was something to undo.
	 */
	protected void failOn(String when, String condition, String seen) {
		jdbc.execute("CREATE SEQUENCE test_probe");
		jdbc.execute("""
				CREATE FUNCTION test_failure() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN
				IF %s THEN PERFORM setval('test_probe', (%s)); RAISE EXCEPTION 'test failure'; END IF;
				RETURN coalesce(NEW, OLD); END $$""".formatted(condition, seen));
		jdbc.execute("CREATE TRIGGER test_failure BEFORE " + when + " FOR EACH ROW EXECUTE FUNCTION test_failure()");
	}

	protected String probe() {
		return rows("SELECT last_value::text FROM test_probe").getFirst();
	}

	protected void stopFailing() {
		jdbc.execute("DROP FUNCTION IF EXISTS test_failure() CASCADE");
		jdbc.execute("DROP SEQUENCE IF EXISTS test_probe");
	}

	/** How many searches there are in a part of the log. */
	protected long searches(String log) {
		return log.lines().filter(row -> row.contains("org.hibernate.SQL") && row.contains(": select ")
				&& !row.contains("nextval")).count();
	}

}
