package com.stockempresas.purchase;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import com.stockempresas.Browser;

/** The buttons that the screen shows are the ones that work, for each status and each company. */
class PurchaseActionsTest extends AbstractAnswerTest {

	@ParameterizedTest
	@EnumSource
	void offersExactlyWhatTheServerAllows(PurchaseStatus status) {
		String reason = "{\"version\":0,\"reason\":\"" + REASON + "\"}";
		var bodies = Map.of("accept", version(0), "reject", reason, "adjust",
				"{\"version\":0,\"lines\":[{\"productId\":" + soda + ",\"quantity\":1}]}", "confirm-adjustment", version(0),
				"cancel", reason, "dispatch", version(0), "hold", version(0), "lines",
				"{\"version\":0,\"lines\":[" + line(soda, 2, "1500.00") + "]}");

		for (Browser person : List.of(browser, pedro)) {
			for (var action : bodies.entrySet()) {
				Long id = send(line(soda, 1, "1500.00"));
				jdbc.update("UPDATE purchase SET status = ? WHERE id = ?", status.name(), id);
				if (status.state().reserves()) {
					jdbc.update("UPDATE purchase_line SET accepted_quantity = 1 WHERE purchase_id = ?", id);
					jdbc.update("UPDATE product SET reserved = reserved + 1 WHERE id = ?", soda);
				}
				var offered = (List<?>) person.get(PURCHASES + "/" + id).body().get("actions");
				String before = stored();

				// Only the dispatch reads the key.
				var answer = person.sendWithHeader("Idempotency-Key", UUID.randomUUID().toString(),
						"lines".equals(action.getKey()) ? "PUT" : "POST", PURCHASES + "/" + id + "/" + action.getKey(), action.getValue());

				if (offered.contains(action.getKey())) {
					assertThat(answer.status()).isEqualTo("dispatch".equals(action.getKey()) ? 201 : 200);
				}
				else {
					assertThat(answer.error()).isIn("403 NOT_ALLOWED", "409 INVALID_STATUS");
					assertThat(stored()).isEqualTo(before);
				}
				assertThat(offered).allSatisfy(offer -> assertThat(bodies).containsKey((String) offer));
			}
		}
	}

}
