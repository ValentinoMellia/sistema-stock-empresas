package com.stockempresas.shipment;

import org.springframework.data.repository.Repository;

interface ShipmentEventRepository extends Repository<ShipmentEvent, Long> {

	ShipmentEvent save(ShipmentEvent event);

}
