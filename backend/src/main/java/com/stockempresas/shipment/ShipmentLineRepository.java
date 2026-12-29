package com.stockempresas.shipment;

import java.util.Collection;
import java.util.List;

import org.springframework.data.repository.Repository;

interface ShipmentLineRepository extends Repository<ShipmentLine, Long> {

	ShipmentLine save(ShipmentLine line);

	List<ShipmentLine> findByShipmentIdOrderById(Long shipmentId);

	/** The lines of a whole page, in one query. */
	List<ShipmentLine> findByShipmentIdInOrderById(Collection<Long> shipmentIds);

}
