package com.stockempresas;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ShipmentsMigrationTest extends AbstractMigrationTest {

	static final String INSERT_MOVEMENT = """
			INSERT INTO stock_movement
			    (product_id, company_id, type, quantity, resulting_stock, user_id, shipment_id)
			VALUES (?, ?, ?, ?, ?, ?, ?)
			""";

	Long originId;
	Long destinationId;
	Long userId;
	Long originProductId;
	Long destinationProductId;
	Long shipmentId;
	Long lineId;

	@BeforeEach
	void insertShipmentOfTenUnits() {
		originId = insertCompany("20111111112");
		destinationId = insertCompany("20222222223");
		userId = insertUser(destinationId, "ana@empresa.example");
		originProductId = insertProduct(originId, "GAS");
		destinationProductId = insertProduct(destinationId, "GAS");
		shipmentId = jdbc.queryForObject("""
				INSERT INTO shipment (origin_id, destination_id, status, request_key, request_hash)
				VALUES (?, ?, 'IN_TRANSIT', ?, repeat('a', 64)) RETURNING id
				""", Long.class, originId, destinationId, UUID.randomUUID());
		lineId = jdbc.queryForObject("""
				INSERT INTO shipment_line
				    (shipment_id, origin_id, destination_id, origin_product_id, name, sent_quantity)
				VALUES (?, ?, ?, ?, 'Gaseosa', 10) RETURNING id
				""", Long.class, shipmentId, originId, destinationId, originProductId);
	}

	@Test
	void rejectsReceivingMoreThanWasSent() {
		assertRejected("received_valid", "UPDATE shipment_line SET received_quantity = 11 WHERE id = ?", lineId);
	}

	@Test
	void rejectsADifferenceWithoutAReason() {
		assertRejected("difference_with_reason",
				"UPDATE shipment_line SET received_quantity = 8 WHERE id = ?", lineId);
	}

	@Test
	void rejectsAddingTheSameShipmentToTheStockTwice() {
		Object[] received = {destinationProductId, destinationId, "SHIPMENT_RECEIVED", 10, 20, userId, shipmentId};
		jdbc.update(INSERT_MOVEMENT, received);

		assertRejected("stock_movement_once_per_shipment", INSERT_MOVEMENT, received);
	}

	@Test
	void rejectsADispatchWithAPositiveQuantity() {
		assertRejected("movement_sign", INSERT_MOVEMENT,
				originProductId, originId, "SHIPMENT_DISPATCHED", 10, 20, userId, shipmentId);
	}

	@Test
	void rejectsAReturnWithANegativeQuantity() {
		assertRejected("movement_sign", INSERT_MOVEMENT,
				originProductId, originId, "SHIPMENT_RETURNED", -10, 0, userId, shipmentId);
	}

	@Test
	void rejectsAShipmentMovementWithoutItsShipment() {
		assertRejected("shipment_movement_with_shipment", INSERT_MOVEMENT,
				originProductId, originId, "SHIPMENT_DISPATCHED", -10, 0, userId, null);
	}

	@Test
	void acceptsADispatchWithItsShipment() {
		jdbc.update(INSERT_MOVEMENT,
				originProductId, originId, "SHIPMENT_DISPATCHED", -10, 0, userId, shipmentId);

		assertThat(jdbc.queryForMap(
				"SELECT type, quantity, shipment_id FROM stock_movement WHERE product_id = ?", originProductId))
				.containsEntry("type", "SHIPMENT_DISPATCHED")
				.containsEntry("quantity", -10)
				.containsEntry("shipment_id", shipmentId);
	}

	@Test
	void keepsTheFirstCountWhenThereIsASecondOne() {
		insertCountWithDifferences(7);
		insertCountWithDifferences(8);

		assertThat(jdbc.queryForList("SELECT quantity FROM shipment_count ORDER BY event_id", Integer.class))
				.containsExactly(7, 8);
	}

	@Test
	void rejectsADestinationProductOfAnotherCompany() {
		Long otherProductId = insertProduct(insertCompany("20333333334"), "GAS");

		assertRejected("shipment_line_destination_product_id_destination_id_fkey",
				"UPDATE shipment_line SET destination_product_id = ? WHERE id = ?", otherProductId, lineId);
	}

	private void insertCountWithDifferences(int quantity) {
		Long eventId = jdbc.queryForObject("""
				INSERT INTO shipment_event (shipment_id, type, user_id)
				VALUES (?, 'COUNTED_WITH_DIFFERENCES', ?) RETURNING id
				""", Long.class, shipmentId, userId);
		jdbc.update("""
				INSERT INTO shipment_count (event_id, line_id, shipment_id, quantity, reason)
				VALUES (?, ?, ?, ?, 'MISSING')
				""", eventId, lineId, shipmentId, quantity);
	}

}
