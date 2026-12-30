package com.stockempresas.purchase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;

import com.stockempresas.Browser;
import com.stockempresas.Browser.Answer;
import com.stockempresas.product.DispatchItem;
import com.stockempresas.product.StockService;

/**
 * Pedro or Lucía calls the purchase off before it leaves. Another purchase of the same products is accepted, with 4
 * sodas and 1 pack of chips reserved: they have to stay, whatever happens to this one.
 */
class CancelPurchaseTest extends AbstractAnswerTest {

	private static final String ONLY_THE_OTHER = "SODA|300|4|0,CHIPS|50|1|0";

	private static final String BOTH = "SODA|300|14|0,CHIPS|50|6|0";

	private Long other;

	@BeforeEach
	void acceptAnotherPurchase() {
		other = send(line(soda, 4, "1500.00"), line(chips, 1, "700.00"));
		assertThat(act(browser, other, "accept", version(0)).status()).isEqualTo(200);
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			SENT     | buyer    | 4  | 1
			SENT     | supplier | 4  | 1
			ADJUSTED | buyer    | 10 | 1
			ADJUSTED | supplier | 10 | 1
			ACCEPTED | buyer    | 14 | 6
			ACCEPTED | supplier | 14 | 6
			ON_HOLD  | buyer    | 4  | 1
			ON_HOLD  | supplier | 4  | 1
			""")
	void givesBackOnlyWhatThisPurchaseHadReserved(PurchaseStatus status, String side, int sodas, int packs) {
		int version = reach(status);
		assertProducts("SODA|300|" + sodas + "|0,CHIPS|50|" + packs + "|0");
		boolean buys = "buyer".equals(side);
		var person = buys ? pedro : browser;

		var answer = cancel(person, version, "  " + REASON + "  ");

		assertThat(answer.status()).isEqualTo(200);
		assertThat(answer.body()).isEqualTo(person.get(PURCHASES + "/" + purchase).body())
			.containsEntry("status", "CANCELLED")
			.containsEntry("version", version + 1)
			.containsEntry("actions", List.of());
		// What the supplier has is private.
		assertThat(list(answer.body(), "lines")).extracting(line -> join(line.get("stock"), line.get("available")))
			.containsExactly(buys ? "null|null" : "300|296", buys ? "null|null" : "50|49");
		for (Browser reader : List.of(pedro, browser)) {
			assertThat(list(reader.get(PURCHASES + "/" + purchase).body(), "events").getLast())
				.containsEntry("type", "CANCELLED")
				.containsEntry("user", buys ? "Pedro Prueba" : "Lucía Prueba")
				.containsEntry("reason", REASON);
		}
		assertProducts(ONLY_THE_OTHER);
		assertPurchase("CANCELLED|" + (version + 1));
		assertThat(rows("""
				SELECT concat_ws('|', purchase_id, user_id, reason, created_at = '%s') FROM purchase_event
				WHERE type = 'CANCELLED'""".formatted(clock.instant())))
			.containsExactly(join(purchase, buys ? pedroId : userId, REASON, "t"));
		assertThat(rows("SELECT status FROM purchase WHERE id = " + other)).containsExactly("ACCEPTED");
		assertThat(rows("SELECT id::text FROM stock_movement")).isEmpty();
	}

	@Test
	void sellsWhatWasGivenBack() {
		reach(PurchaseStatus.ACCEPTED);
		assertThat(sell(soda, 296).error()).isEqualTo("409 NOT_ENOUGH_STOCK");

		assertThat(cancel(pedro, 1, REASON).status()).isEqualTo(200);

		assertThat(sell(soda, 296).status()).isEqualTo(201);
		assertProducts("SODA|4|4|0,CHIPS|50|1|0");
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			version | {"reason":"Me equivoqué"}
			reason  | {"version":1}
			reason  | {"version":1,"reason":""}
			reason  | {"version":1,"reason":"   "}
			reason  | {"version":1,"reason":"nulo\\u0000"}
			""")
	void namesTheWrongField(String field, String json) {
		reach(PurchaseStatus.ACCEPTED);
		String before = stored();

		assertRejected(act(pedro, purchase, "cancel", json), field);
		assertThat(stored()).isEqualTo(before);
	}

	@Test
	void takesAReasonOfUpToFiveHundredCharacters() {
		assertRejected(cancel(pedro, 0, "a".repeat(501)), "reason");
		assertPurchase("SENT|0");

		assertThat(cancel(pedro, 0, "a".repeat(500)).status()).isEqualTo(200);
		assertThat(rows("SELECT reason FROM purchase_event WHERE type = 'CANCELLED'")).containsExactly("a".repeat(500));
	}

	// Who is not part of it does not learn that a company is suspended.
	@Test
	void letsOnlyItsTwoCompaniesCancel() {
		insertUser(insertCompany("Almacén Don Pepe", "30999999993"), "marta@prueba.example", "ADMIN");
		insertUser(null, "platform@prueba.example", "PLATFORM_ADMIN");
		var marta = signedIn("marta@prueba.example");
		var platform = signedIn("platform@prueba.example");
		var visitor = new Browser(port);
		visitor.get("/api/v1/session");
		reach(PurchaseStatus.ACCEPTED);
		suspend(kiosk);
		String before = stored();

		for (Long number : List.of(purchase, 999_999L)) {
			assertNotFound(act(marta, number, "cancel", body(1, REASON)));
		}
		assertThat(cancel(platform, 1, REASON).error()).isEqualTo("403 NOT_ALLOWED");
		assertThat(cancel(visitor, 1, REASON).error()).isEqualTo("401 SESSION_REQUIRED");
		assertThat(browser.sendWithoutCsrf("POST", PURCHASES + "/" + purchase + "/cancel", body(1, REASON)).error())
			.isEqualTo("403 INVALID_CSRF");
		assertThat(stored()).isEqualTo(before);
	}

	@Test
	void doesNotAskTheSupplierToKeepSelling() {
		reach(PurchaseStatus.ACCEPTED);
		jdbc.update("UPDATE company SET sells_to_companies = false WHERE id = ?", companyId);
		assertThat(browser.get(PURCHASES + "/" + purchase).body()).containsEntry("actions", List.of("cancel"));

		assertThat(cancel(browser, 1, REASON).status()).isEqualTo(200);
		assertProducts(ONLY_THE_OTHER);
	}

	@ParameterizedTest
	@ValueSource(booleans = { true, false })
	void waitsWhileTheOtherCompanyIsSuspended(boolean buys) {
		reach(PurchaseStatus.ACCEPTED);
		suspend(buys ? companyId : kiosk);
		var person = buys ? pedro : browser;

		// Before the version, which is wrong too.
		assertThat(cancel(person, 7, REASON).error()).isEqualTo("409 OTHER_COMPANY_SUSPENDED");
		assertThat(person.get(PURCHASES + "/" + purchase).body()).containsEntry("actions", List.of());
		assertProducts(BOTH);
		assertPurchase("ACCEPTED|1");
		assertEvents("SENT", "ACCEPTED");
	}

	@ParameterizedTest
	@ValueSource(strings = { "DISPATCHED", "REJECTED", "CANCELLED" })
	void refusesAnOldVersionAndThenAPurchaseThatEnded(String status) {
		jdbc.update("UPDATE purchase SET status = ?, version = 1 WHERE id = ?", status, purchase);
		String before = stored();

		for (Browser person : List.of(pedro, browser)) {
			assertThat(cancel(person, 0, REASON).error()).isEqualTo("409 VERSION_CONFLICT");
			var refused = cancel(person, 1, REASON);
			assertThat(refused.error()).isEqualTo("409 INVALID_STATUS");
			assertThat(refused.body()).containsEntry("data", null);
		}
		assertThat(stored()).isEqualTo(before);
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			UPDATE ON product        | NEW.code = 'CHIPS' | SELECT sum(reserved) FROM product                            | 10
			INSERT ON purchase_event | true               | SELECT count(*) FROM purchase_event                          | 4
			UPDATE ON purchase       | true               | SELECT count(*) FROM purchase_event WHERE type = 'CANCELLED' | 1
			""")
	void keepsItsReserveWhenAStepFails(String when, String condition, String seen, String expected) {
		reach(PurchaseStatus.ACCEPTED);
		String before = stored();
		failOn(when, condition, seen);

		assertThat(cancel(pedro, 1, REASON).error()).isEqualTo("500 UNEXPECTED_ERROR");

		assertThat(probe()).isEqualTo(expected);
		assertThat(stored()).isEqualTo(before);
		stopFailing();
		assertThat(cancel(pedro, 1, REASON).status()).isEqualTo(200);
		assertProducts(ONLY_THE_OTHER);
	}

	// It cannot happen, so it is a failure of the system. Pedro learns nothing about the stock of the distributor.
	@Test
	void changesNothingWhenThereIsLessReservedThanAccepted() {
		reach(PurchaseStatus.ACCEPTED);
		jdbc.update("UPDATE product SET reserved = 4 WHERE id = ?", chips);
		String before = stored();

		var answer = cancel(pedro, 1, REASON);

		assertThat(answer.error()).isEqualTo("500 UNEXPECTED_ERROR");
		assertThat(answer.body()).containsEntry("data", null);
		assertThat(answer.response().body()).doesNotContainIgnoringCase("reserved").doesNotContain("CHIPS");
		assertThat(stored()).isEqualTo(before);
		jdbc.update("UPDATE product SET reserved = 6 WHERE id = ?", chips);
	}

	@Test
	void releasesOnlyInsideATransactionAndOnlyFromTheSupplier(@Autowired StockService stock,
			@Autowired TransactionTemplate transaction) {
		var items = List.of(new DispatchItem(soda, 1));

		asLucia(lucia -> {
			assertThatThrownBy(() -> stock.release(companyId, items)).isInstanceOf(IllegalTransactionStateException.class);
			assertThatThrownBy(() -> transaction.executeWithoutResult(status -> stock.release(kiosk, items)))
				.isInstanceOf(IllegalStateException.class)
				.hasMessage("A product to release is missing");
		});

		assertProducts(ONLY_THE_OTHER);
	}

	// Releasing twice would take the units of the other purchase.
	@Test
	void releasesOnceWhenTheTwoCompaniesCancelAtOnce() {
		assertThat(act(browser, send(line(soda, 10, "1500.00"), line(chips, 5, "700.00")), "accept", version(0)).status())
			.isEqualTo(200);
		reach(PurchaseStatus.ACCEPTED);

		assertOneWon(overlapping("SELECT id FROM purchase FOR UPDATE", () -> cancel(pedro, 1, REASON),
				() -> cancel(browser, 1, REASON)));

		assertProducts(BOTH);
		assertPurchase("CANCELLED|2");
		assertEvents("SENT", "ACCEPTED", "CANCELLED");
	}

	@Test
	void doesOneThingWhenOneCancelsAndTheOtherAcceptsAtOnce() {
		var answers = overlapping("SELECT id FROM purchase FOR UPDATE", () -> cancel(pedro, 0, REASON), () -> accept(0));

		assertOneWon(answers);
		boolean cancelled = answers.getFirst().status() == 200;
		assertProducts(cancelled ? ONLY_THE_OTHER : BOTH);
		assertPurchase(cancelled ? "CANCELLED|1" : "ACCEPTED|1");
		assertEvents("SENT", cancelled ? "CANCELLED" : "ACCEPTED");
	}

	@Test
	void doesOneThingWhenOneCancelsAndTheOtherConfirmsAtOnce() {
		reach(PurchaseStatus.ADJUSTED);

		var answers = overlapping("SELECT id FROM purchase FOR UPDATE", () -> cancel(browser, 1, REASON),
				() -> act(pedro, purchase, "confirm-adjustment", version(1)));

		assertOneWon(answers);
		boolean cancelled = answers.getFirst().status() == 200;
		assertProducts(cancelled ? ONLY_THE_OTHER : "SODA|300|10|0,CHIPS|50|1|0");
		assertPurchase(cancelled ? "CANCELLED|2" : "ACCEPTED|2");
		assertEvents("SENT", "ADJUSTED", cancelled ? "CANCELLED" : "ADJUSTMENT_CONFIRMED");
	}

	// The lines of the second one are saved in the opposite order.
	@Test
	void cancelsTwoPurchasesOfTheSameProductsInAnotherOrder() {
		reach(PurchaseStatus.ACCEPTED);
		Long opposite = send(line(chips, 1, "700.00"));
		jdbc.update("""
				INSERT INTO purchase_line (purchase_id, supplier_id, product_id, name, unit_price, requested_quantity)
				VALUES (?, ?, ?, 'Gaseosa', 1500, 2)""", opposite, companyId, soda);
		assertThat(act(browser, opposite, "accept", version(0)).status()).isEqualTo(200);
		assertProducts("SODA|300|16|0,CHIPS|50|7|0");

		var answers = overlapping("SELECT id FROM product FOR UPDATE", () -> cancel(pedro, 1, REASON),
				() -> act(browser, opposite, "cancel", body(1, REASON)));

		assertThat(answers).extracting(Answer::status).containsExactly(200, 200);
		assertProducts(ONLY_THE_OTHER);
	}

	/** Takes the purchase to a status, as the companies would, and returns its version. */
	private int reach(PurchaseStatus status) {
		var answer = switch (status) {
			case ADJUSTED -> act(browser, purchase, "adjust",
					"{\"version\":0,\"lines\":[{\"productId\":%d,\"quantity\":6},{\"productId\":%d,\"quantity\":0}]}"
						.formatted(soda, chips));
			case ACCEPTED -> accept(0);
			default -> null;
		};
		if (answer == null) {
			// There is no action yet that puts it on hold.
			jdbc.update("UPDATE purchase SET status = ? WHERE id = ?", status.name(), purchase);
			return 0;
		}
		assertThat(answer.status()).isEqualTo(200);
		return 1;
	}

	private Answer cancel(Browser person, int version, String reason) {
		return act(person, purchase, "cancel", body(version, reason));
	}

	private String body(int version, String reason) {
		return "{\"version\":" + version + ",\"reason\":\"" + reason + "\"}";
	}

}
