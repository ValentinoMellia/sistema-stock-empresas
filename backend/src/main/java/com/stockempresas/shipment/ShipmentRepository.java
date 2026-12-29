package com.stockempresas.shipment;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.repository.Repository;

interface ShipmentRepository extends Repository<Shipment, Long> {

	Shipment save(Shipment shipment);

	void flush();

	/** The key belongs to the company that sends. */
	Optional<Shipment> findByOriginIdAndRequestKey(Long originId, UUID requestKey);

}
