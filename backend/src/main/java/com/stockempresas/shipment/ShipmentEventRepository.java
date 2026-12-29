package com.stockempresas.shipment;

import java.util.List;

import org.springframework.data.repository.Repository;

interface ShipmentEventRepository extends Repository<ShipmentEvent, Long> {

	ShipmentEvent save(ShipmentEvent event);

	List<ShipmentEvent> findByShipmentIdOrderById(Long shipmentId);

}
