package com.stockempresas.shipment;

import java.util.List;

import org.springframework.data.repository.Repository;

interface ShipmentLineRepository extends Repository<ShipmentLine, Long> {

	ShipmentLine save(ShipmentLine line);

	List<ShipmentLine> findByShipmentIdOrderById(Long shipmentId);

}
