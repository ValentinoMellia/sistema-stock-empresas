package com.stockempresas.purchase;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.stockempresas.Browser;
import com.stockempresas.Browser.Answer;

/**
 * The purchase of Pedro left, and from here on its shipment says what happens. Another one is accepted, with 4 sodas
 * and 1 pack of chips reserved that have to stay.
 */
class TrackPurchaseTest extends AbstractAnswerTest {

	private static final String SHIPMENTS = "/api/v1/shipments";

	private static final String LEFT = "SODA|290|4|0,CHIPS|45|1|0";

	private Duration passed = Duration.ZERO;

	private Long other;

	private Long shipment;

	@BeforeEach
	void dispatchThePurchase() {
		jdbc.update("UPDATE product SET barcode = '2000000000039' WHERE id = ?", chips);
		other = send(line(soda, 4, "1500.00"), line(chips, 1, "700.00"));
		assertThat(act(browser, other, "accept", version(0)).status()).isEqualTo(200);
		minuteLater();
		assertThat(accept(0).status()).isEqualTo(200);
		minuteLater();
		var sent = browser.sendWithHeader("Idempotency-Key", UUID.randomUUID().toString(), "POST",
				PURCHASES + "/" + purchase + "/dispatch", version(1));
		assertThat(sent.status()).isEqualTo(201);
		shipment = ((Number) sent.body().get("id")).longValue();
	}

	@AfterEach
	void restoreTheClock() {
		clock.advance(passed.negated());
	}

	@Test
	void linksThePurchaseAndItsShipmentForBothCompanies() {
		var alone = browser.sendWithHeader("Idempotency-Key", UUID.randomUUID().toString(), "POST", SHIPMENTS,
				"{\"destinationId\":%d,\"lines\":[{\"productId\":%d,\"quantity\":1}]}".formatted(kiosk, soda));
		assertThat(alone.status()).isEqualTo(201);

		for (Browser person : List.of(pedro, browser)) {
			assertThat(purchase(person)).containsEntry("status", "DISPATCHED").containsEntry("actions", List.of())
				.containsEntry("shipment", Map.of("id", shipment.intValue(), "status", "IN_TRANSIT"));
			assertThat(person.get(PURCHASES + "/" + other).body()).containsEntry("shipment", null);
			assertThat(list(person.get(PURCHASES + "?sort=createdAt,asc").body(), "content"))
				.extracting(row -> join(row.get("id"), row.get("status"), row.get("shipmentStatus")))
				.containsExactlyInAnyOrder(join(purchase, "DISPATCHED", "IN_TRANSIT"), join(other, "ACCEPTED", null));
			assertThat(person.get(SHIPMENTS + "/" + shipment).body()).containsEntry("purchaseId", purchase.intValue());
			assertThat(person.get(SHIPMENTS + "/" + alone.body().get("id")).body()).containsEntry("purchaseId", null);
			assertThat(list(person.get(SHIPMENTS).body(), "content")).extracting(row -> join(row.get("id"), row.get("purchaseId")))
				.containsExactlyInAnyOrder(join(shipment, purchase), join(alone.body().get("id"), null));
		}
	}

	// Both departures are stored, and only the one of the shipment is shown.
	@Test
	void showsOneTimelineAlsoAfterAReceptionWithDifferences() {
		minuteLater();
		assertThat(count(0, 8, 5).status()).isEqualTo(200);
		minuteLater();
		assertThat(onShipment(browser, "reject-difference", "{\"version\":1,\"reason\":\"Contalas de nuevo\"}").status())
			.isEqualTo(200);
		minuteLater();
		assertThat(count(2, 9, 5).status()).isEqualTo(200);
		minuteLater();
		assertThat(onShipment(browser, "accept-difference", version(3)).status()).isEqualTo(200);

		for (Browser person : List.of(pedro, browser)) {
			var events = list(purchase(person), "events");
			assertThat(events).extracting(event -> join(event.get("type"), event.get("user"), event.get("reason")))
				.containsExactly("SENT|Pedro Prueba|null", "ACCEPTED|Lucía Prueba|null", "DISPATCHED|Lucía Prueba|null",
						"COUNTED_WITH_DIFFERENCES|Pedro Prueba|null", "DIFFERENCE_REJECTED|Lucía Prueba|Contalas de nuevo",
						"COUNTED_WITH_DIFFERENCES|Pedro Prueba|null", "DIFFERENCE_ACCEPTED|Lucía Prueba|null");
			assertThat(events).extracting(event -> Instant.parse((String) event.get("createdAt")))
				.isSorted().doesNotHaveDuplicates();
			// The rest of the timeline is the one of the shipment, with the same numbers.
			assertThat(events.subList(2, 7)).isEqualTo(list(person.get(SHIPMENTS + "/" + shipment).body(), "events"));
			assertThat(purchase(person)).containsEntry("shipment", Map.of("id", shipment.intValue(), "status", "RECEIVED"));
		}
		assertEvents("SENT", "ACCEPTED", "DISPATCHED");
		assertThat(rows("SELECT type FROM shipment_event ORDER BY id")).startsWith("DISPATCHED").hasSize(5);
		assertStock("SODA|291|4,CHIPS|45|1,AUTO-0001|9|0,AUTO-0002|5|0");
	}

	@Test
	void receivesEverythingInTheKiosk() {
		assertThat(count(0, 10, 5).body()).containsEntry("status", "RECEIVED");

		assertStock("SODA|290|4,CHIPS|45|1,AUTO-0001|10|0,AUTO-0002|5|0");
		assertPurchase("DISPATCHED|2");
	}

	// The purchase does not come back: what returns can be sold to anyone.
	@Test
	void leavesAvailableWhatTheKioskRejects() {
		assertProducts(LEFT);

		assertThat(onShipment(pedro, "reject", "{\"version\":0,\"reason\":\"" + REASON + "\"}").status()).isEqualTo(200);

		assertProducts("SODA|300|4|0,CHIPS|50|1|0");
		assertPurchase("DISPATCHED|2");
		assertThat(purchase(pedro)).containsEntry("shipment", Map.of("id", shipment.intValue(), "status", "REJECTED"));
		assertThat(sell(soda, 297).error()).isEqualTo("409 NOT_ENOUGH_STOCK");
		assertThat(sell(soda, 296).status()).isEqualTo(201);
	}

	private void minuteLater() {
		clock.advance(Duration.ofMinutes(1));
		passed = passed.plusMinutes(1);
	}

	private Map<String, Object> purchase(Browser person) {
		return person.get(PURCHASES + "/" + purchase).body();
	}

	private Answer onShipment(Browser person, String action, String json) {
		return person.send("POST", SHIPMENTS + "/" + shipment + "/" + action, json);
	}

	/** What Pedro found of the sodas and of the chips. */
	private Answer count(int version, int sodas, int packs) {
		var ids = rows("SELECT id::text FROM shipment_line WHERE shipment_id = " + shipment + " ORDER BY origin_product_id");
		return onShipment(pedro, "count", "{\"version\":%d,\"lines\":[%s,%s]}".formatted(version,
				counted(ids.getFirst(), sodas, 10), counted(ids.getLast(), packs, 5)));
	}

	private String counted(String line, int quantity, int sent) {
		return "{\"lineId\":%s,\"quantity\":%d%s}".formatted(line, quantity,
				quantity < sent ? ",\"reason\":\"MISSING\"" : "");
	}

	/** Code, stock and reserved: the ones that the kiosk receives are new. */
	private void assertStock(String expected) {
		assertThat(rows("SELECT concat_ws('|', code, stock, reserved) FROM product ORDER BY company_id, code DESC"))
			.containsExactlyInAnyOrder(expected.split(","));
	}

}
