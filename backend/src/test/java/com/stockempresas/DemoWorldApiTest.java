package com.stockempresas;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import com.stockempresas.Browser.Answer;

/** The demo world seen through the API, on its own context: what it does here stays in this database. */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT,
		properties = { "app.rate-limit.sign-in.requests=1000000", "app.rate-limit.per-person.requests=1000000" })
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("demo")
class DemoWorldApiTest {

	private static final String PASSWORD = "demo-password-2026";

	@LocalServerPort
	int port;

	@Autowired
	JdbcTemplate jdbc;

	@Test
	void everyActiveAccountSignsInAndTheOthersDoNot() {
		var accounts = jdbc.queryForList("""
				SELECT u.email, u.active, c.suspended_at IS NOT NULL AS suspended
				FROM app_user u JOIN company c ON c.id = u.company_id WHERE NOT u.two_factor
				""");
		assertThat(accounts).hasSize(39);

		for (var account : accounts) {
			var email = (String) account.get("email");
			var answer = new Browser(port).signIn(email, PASSWORD);
			if (!(boolean) account.get("active")) {
				assertThat(answer.error()).as(email).isEqualTo("401 BAD_CREDENTIALS");
			}
			else if ((boolean) account.get("suspended")) {
				assertThat(answer.error()).as(email).isEqualTo("403 COMPANY_SUSPENDED");
			}
			else {
				assertThat(answer.status()).as(email).isEqualTo(200);
			}
		}
	}

	@Test
	@SuppressWarnings("unchecked")
	void aNewPurchaseCanBeFollowedUntilItIsReceived() {
		var buyer = signedIn("operador@almacen-sur.example");
		var supplier = signedIn("operador@sur.example");
		var supplierId = companyOf("operador@sur.example");
		var item = ((List<Map<String, Object>>) buyer.get("/api/v1/companies/" + supplierId + "/catalog?size=100")
				.body().get("content")).stream().filter(p -> "Gaseosa cola 2,25 L".equals(p.get("name"))).findFirst()
				.orElseThrow();

		var sent = withKey(buyer, "/api/v1/purchases", "{\"supplierId\":%d,\"lines\":[{\"productId\":%s,"
				.formatted(supplierId, item.get("id")) + "\"quantity\":3,\"seenPrice\":" + item.get("price") + "}]}");
		assertThat(sent.status()).as(sent.response().body()).isLessThan(300);
		var purchase = "/api/v1/purchases/" + sent.body().get("id");
		var accepted = supplier.send("POST", purchase + "/accept", "{\"version\":0}");
		assertThat(accepted.status()).as(accepted.response().body()).isLessThan(300);
		var shipment = withKey(supplier, purchase + "/dispatch", "{\"version\":1}");
		assertThat(shipment.status()).as(shipment.response().body()).isLessThan(300);

		assertThat(countAll(buyer, shipment.body())).isEqualTo("RECEIVED");
		assertThat(buyer.get(purchase).body().get("status")).isEqualTo("DISPATCHED");
	}

	@Test
	void aNewShipmentCanBeFollowedUntilItIsReceived() {
		var sender = signedIn("operador@canada.example");
		var receiver = signedIn("supervisor@faro.example");
		var product = jdbc.queryForObject("""
				SELECT p.id FROM product p JOIN app_user u ON u.company_id = p.company_id
				WHERE u.email = 'operador@canada.example' AND p.code = 'C-07'
				""", Long.class);

		var shipment = withKey(sender, "/api/v1/shipments", "{\"destinationId\":%d,\"lines\":[{\"productId\":%d,"
				.formatted(companyOf("admin@faro.example"), product) + "\"quantity\":2}]}");
		assertThat(shipment.status()).as(shipment.response().body()).isLessThan(300);

		assertThat(countAll(receiver, shipment.body())).isEqualTo("RECEIVED");
	}

	@Test
	@SuppressWarnings("unchecked")
	void theAcceptedDemoPurchaseCanBeDispatchedAndReceived() {
		var supplier = signedIn("operador@sur.example");
		var buyer = signedIn("operador@dona-clara.example");
		var purchase = "/api/v1/purchases/" + jdbc.queryForObject(
				"SELECT id FROM purchase WHERE request_key = '00000000-0000-4000-9000-000000000005'", Long.class);

		var shipment = withKey(supplier, purchase + "/dispatch",
				"{\"version\":" + supplier.get(purchase).body().get("version") + "}");
		assertThat(shipment.status()).as(shipment.response().body()).isLessThan(300);

		assertThat(countAll(buyer, shipment.body())).isEqualTo("RECEIVED");
	}

	@Test
	void theDemoShipmentOnItsWayCanBeReceived() {
		var receiver = signedIn("operador@kiosco.example");
		var shipment = receiver.get("/api/v1/shipments/" + jdbc.queryForObject("""
				SELECT s.id FROM shipment s JOIN app_user u ON u.company_id = s.origin_id
				WHERE u.email = 'admin@sierra.example' AND s.request_key = '00000000-0000-4000-9000-000000000012'
				""", Long.class)).body();

		assertThat(countAll(receiver, shipment)).isEqualTo("RECEIVED");
	}

	/** Counts every line as it was sent and answers the status that is left. */
	@SuppressWarnings("unchecked")
	private Object countAll(Browser receiver, Map<String, Object> shipment) {
		var path = "/api/v1/shipments/" + shipment.get("id");
		var lines = ((List<Map<String, Object>>) shipment.get("lines")).stream()
				.map(line -> "{\"lineId\":" + line.get("id") + ",\"quantity\":" + line.get("sentQuantity") + "}")
				.collect(Collectors.joining(","));
		var counted = receiver.send("POST", path + "/count", "{\"version\":0,\"lines\":[" + lines + "]}");
		assertThat(counted.status()).as(counted.response().body()).isLessThan(300);
		return receiver.get(path).body().get("status");
	}

	private Browser signedIn(String email) {
		var browser = new Browser(port);
		assertThat(browser.signIn(email, PASSWORD).status()).isEqualTo(200);
		return browser;
	}

	private Answer withKey(Browser browser, String path, String json) {
		return browser.sendWithHeader("Idempotency-Key", UUID.randomUUID().toString(), "POST", path, json);
	}

	private Long companyOf(String email) {
		return jdbc.queryForObject("SELECT company_id FROM app_user WHERE email = ?", Long.class, email);
	}

}
