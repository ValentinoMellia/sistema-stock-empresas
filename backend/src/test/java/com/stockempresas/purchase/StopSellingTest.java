package com.stockempresas.purchase;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

import com.stockempresas.Browser.Answer;

/** Lucía, now an administrator, wants the distributor to stop selling to other companies. */
class StopSellingTest extends AbstractPurchaseTest {

	private static final String SETTINGS = "/api/v1/company/settings";

	@Autowired
	private TransactionTemplate transaction;

	@BeforeEach
	void makeLuciaAnAdministrator() {
		jdbc.update("UPDATE app_user SET role = 'ADMIN' WHERE id = ?", userId);
	}

	@ParameterizedTest
	@ValueSource(strings = { "SENT", "ADJUSTED", "ACCEPTED", "ON_HOLD" })
	void keepsSellingWhileAPurchaseIsOpen(String status) {
		insertPurchase(kiosk, companyId, status);
		insertPurchase(kiosk, companyId, "DISPATCHED");

		var answer = sells(false);

		assertThat(answer.error()).isEqualTo("409 OPEN_PURCHASES");
		assertThat(answer.body()).containsEntry("data", null).containsEntry("detail",
				"Tenés pedidos sin terminar. Respondelos o cancelalos antes de dejar de vender.");
		assertSells(true);
	}

	@ParameterizedTest
	@ValueSource(strings = { "DISPATCHED", "REJECTED", "CANCELLED" })
	void stopsSellingWhenEveryPurchaseEnded(String status) {
		insertPurchase(kiosk, companyId, status);

		assertThat(sells(false).status()).isEqualTo(200);

		assertSells(false);
	}

	@Test
	void ignoresWhatTheCompanyBuysAndWhatOthersSell() {
		Long factory = insertCompany("Fábrica de prueba", "30999999993");
		insertPurchase(companyId, factory, "SENT");
		insertPurchase(kiosk, factory, "ACCEPTED");

		assertThat(sells(false).status()).isEqualTo(200);

		assertSells(false);
	}

	// Nobody can read the purchases meanwhile, so an answer means that they were not needed.
	@Test
	void doesNotLookAtThePurchasesWhenItGoesOnSelling() {
		insertPurchase(kiosk, companyId, "SENT");

		transaction.executeWithoutResult(status -> {
			jdbc.execute("LOCK TABLE purchase IN ACCESS EXCLUSIVE MODE");
			assertThat(CompletableFuture.supplyAsync(() -> settings("MANUFACTURER", true, true)))
				.succeedsWithin(Duration.ofSeconds(8))
				.extracting(Answer::status)
				.isEqualTo(200);
		});

		assertThat(rows("SELECT concat_ws('|', type, sells_to_companies, delivers) FROM company WHERE id = " + companyId))
			.containsExactly("MANUFACTURER|t|t");
	}

	@Test
	void hidesTheCatalogUntilItSellsAgain() {
		assertThat(catalog()).containsExactly("Gaseosa", "Papas fritas");

		assertThat(sells(false).status()).isEqualTo(200);
		assertThat(catalog()).isEmpty();
		assertThat(rows("SELECT concat_ws('|', code, published) FROM product ORDER BY id")).containsExactly("SODA|t",
				"CHIPS|t");

		assertThat(sells(true).status()).isEqualTo(200);
		assertThat(catalog()).containsExactly("Gaseosa", "Papas fritas");
	}

	// Modifying does not lock the company: the purchase is open before and after, so the company goes on selling.
	@Test
	void keepsSellingWhileAPurchaseIsBeingModified() {
		Long purchase = ((Number) send().body().get("id")).longValue();
		jdbc.update("UPDATE purchase SET status = 'ON_HOLD' WHERE id = ?", purchase);

		var modified = transaction.execute(status -> {
			jdbc.execute("LOCK TABLE purchase_line IN EXCLUSIVE MODE");
			var running = CompletableFuture.supplyAsync(() -> pedro.send("PUT", PURCHASES + "/" + purchase + "/lines",
					"{\"version\":0,\"lines\":[{\"productId\":" + soda + ",\"quantity\":3,\"seenPrice\":1500}]}"));
			waitUntilBlocked(1);
			assertThat(sells(false).error()).isEqualTo("409 OPEN_PURCHASES");
			return running;
		});

		assertThat(modified.join().status()).isEqualTo(200);
		assertThat(rows("SELECT status FROM purchase")).containsExactly("SENT");
		assertSells(true);
	}

	// The change holds the company and waits to be written. The other request saw a company that sold, and waits for it.
	@ParameterizedTest
	@CsvSource({ "PURCHASE, 400 VALIDATION_ERROR", "PUBLICATION, 403 COMPANY_DOES_NOT_SELL",
			"SHIPMENT, 403 COMPANY_DOES_NOT_SELL", "NETWORK, 403 COMPANY_DOES_NOT_SELL",
			"INVITATION, 403 COMPANY_DOES_NOT_SELL" })
	void refusesWhatArrivesWhileTheCompanyStopsSelling(Sale sale, String error) {
		prepare(sale);
		var before = sales();

		var answers = overlapping("LOCK TABLE company IN SHARE MODE", () -> sells(false), () -> {
			waitUntilBlocked(1);
			return start(sale);
		});

		assertThat(answers.getFirst().status()).isEqualTo(200);
		assertThat(answers.getLast().error()).isEqualTo(error);
		assertThat(sales()).isEqualTo(before);
		assertSells(false);
	}

	// The session was right when the request arrived. Whoever buys is of another company, and only stops seeing this one.
	@ParameterizedTest
	@CsvSource({ "PURCHASE, 404 NOT_FOUND", "PUBLICATION, 403 COMPANY_SUSPENDED", "SHIPMENT, 403 COMPANY_SUSPENDED",
			"NETWORK, 403 COMPANY_SUSPENDED", "INVITATION, 403 COMPANY_SUSPENDED" })
	void refusesWhatArrivesWhileTheCompanyIsBeingSuspended(Sale sale, String error) {
		insertUser(null, "sol@prueba.example", "PLATFORM_ADMIN");
		var sol = signedIn("sol@prueba.example");
		prepare(sale);
		var before = sales();

		var answers = overlapping("LOCK TABLE company IN SHARE MODE",
				() -> sol.send("POST", "/api/v1/platform/companies/" + companyId + "/suspend",
						"{\"reason\":\"Falta de pago\"}"),
				() -> {
					waitUntilBlocked(1);
					return start(sale);
				});

		assertThat(answers.getFirst().status()).isEqualTo(200);
		assertThat(answers.getLast().error()).isEqualTo(error);
		assertThat(sales()).isEqualTo(before);
	}

	// Only an administrator can do these two.
	@ParameterizedTest
	@CsvSource({ "NETWORK, role = 'SUPERVISOR'", "NETWORK, active = false", "INVITATION, role = 'SUPERVISOR'",
			"INVITATION, active = false" })
	void refusesWhoeverStoppedBeingAnAdministratorWhileWaiting(Sale sale, String change) {
		prepare(sale);
		var before = sales();

		var answers = overlapping("UPDATE app_user SET " + change + " WHERE id = " + userId
				+ "; SELECT id FROM company FOR UPDATE", () -> start(sale));

		assertThat(answers).extracting(Answer::error).containsExactly("403 NOT_ALLOWED");
		assertThat(sales()).isEqualTo(before);
	}

	@Test
	void keepsSellingWhenAPurchaseArrivedFirst() {
		var answers = overlapping("LOCK TABLE purchase_line IN EXCLUSIVE MODE", this::send, () -> {
			waitUntilBlocked(1);
			return sells(false);
		});

		assertThat(answers.getFirst().status()).isEqualTo(201);
		assertThat(answers.getLast().error()).isEqualTo("409 OPEN_PURCHASES");
		assertThat(rows("SELECT status FROM purchase")).containsExactly("SENT");
		assertSells(true);
	}

	// Whoever only needs the company to go on selling does not wait for another one that needs the same.
	@ParameterizedTest
	@EnumSource
	void doesNotWaitForAnotherSale(Sale sale) {
		prepare(sale);

		var status = transaction.execute(open -> {
			jdbc.execute("SELECT id FROM company FOR SHARE");
			return start(sale).status();
		});

		assertThat(status).isBetween(200, 201);
	}

	@ParameterizedTest
	@EnumSource
	void answersBusyWhenTheCompanyIsNotReleased(Sale sale) {
		prepare(sale);
		var before = sales();

		transaction.executeWithoutResult(open -> {
			jdbc.execute("SELECT id FROM company FOR NO KEY UPDATE");
			assertThat(CompletableFuture.supplyAsync(() -> start(sale))).succeedsWithin(Duration.ofSeconds(8))
				.extracting(Answer::error)
				.isEqualTo("503 BUSY");
		});

		assertThat(sales()).isEqualTo(before);
	}

	/** What needs a company that sells and is not part of an open purchase. */
	private enum Sale {

		PURCHASE, PUBLICATION, SHIPMENT, NETWORK, INVITATION

	}

	private void prepare(Sale sale) {
		if (sale == Sale.PUBLICATION) {
			jdbc.update("UPDATE product SET published = false WHERE id = ?", chips);
		}
		if (sale == Sale.INVITATION) {
			jdbc.update("INSERT INTO network (company_id, name) VALUES (?, 'Red de prueba')", companyId);
		}
	}

	private Answer start(Sale sale) {
		return switch (sale) {
			case PURCHASE -> send();
			case PUBLICATION -> browser.send("PUT", "/api/v1/products/" + chips + "/publication",
					"{\"published\":true,\"version\":0}");
			case SHIPMENT -> browser.sendWithHeader("Idempotency-Key", UUID.randomUUID().toString(), "POST",
					"/api/v1/shipments",
					"{\"destinationId\":" + kiosk + ",\"lines\":[{\"productId\":" + soda + ",\"quantity\":2}]}");
			case NETWORK -> browser.send("POST", "/api/v1/network", "{\"name\":\"Red de prueba\"}");
			case INVITATION -> browser.send("POST", "/api/v1/network/members", "{\"companyId\":" + kiosk + "}");
		};
	}

	/** Everything that those requests save. */
	private String sales() {
		return rows("""
				SELECT concat_ws('/', (SELECT count(*) FROM purchase), (SELECT count(*) FROM shipment),
				(SELECT count(*) FROM network), (SELECT count(*) FROM network_member),
				(SELECT string_agg(p::text, ',' ORDER BY id) FROM product p))""").getFirst();
	}

	private Answer sells(boolean sells) {
		return settings("DISTRIBUTOR", sells, false);
	}

	private Answer settings(String type, boolean sells, boolean delivers) {
		return browser.send("PUT", SETTINGS,
				"{\"type\":\"%s\",\"sellsToCompanies\":%s,\"delivers\":%s}".formatted(type, sells, delivers));
	}

	/** Pedro asks the distributor for two sodas. */
	private Answer send() {
		return pedro.sendWithHeader("Idempotency-Key", UUID.randomUUID().toString(), "POST", PURCHASES, "{\"supplierId\":"
				+ companyId + ",\"lines\":[{\"productId\":" + soda + ",\"quantity\":2,\"seenPrice\":1500}]}");
	}

	private List<Object> catalog() {
		var answer = pedro.get("/api/v1/companies/" + companyId + "/catalog");
		assertThat(answer.status()).isEqualTo(200);
		return list(answer.body(), "content").stream().map(product -> product.get("name")).toList();
	}

	private void insertPurchase(Long buyer, Long supplier, String status) {
		jdbc.update("""
				INSERT INTO purchase (buyer_id, supplier_id, status, request_key, request_hash)
				VALUES (?, ?, ?, gen_random_uuid(), repeat('0', 64))
				""", buyer, supplier, status);
	}

	private void assertSells(boolean expected) {
		assertThat(jdbc.queryForObject("SELECT sells_to_companies FROM company WHERE id = ?", Boolean.class, companyId))
			.isEqualTo(expected);
	}

}
