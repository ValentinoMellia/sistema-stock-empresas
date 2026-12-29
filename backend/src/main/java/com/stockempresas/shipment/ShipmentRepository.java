package com.stockempresas.shipment;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

interface ShipmentRepository extends Repository<Shipment, Long> {

	Shipment save(Shipment shipment);

	void flush();

	/** A page and its total. The specification must come from ShipmentSpecifications, which always asks for the company. */
	Page<Shipment> findAll(Specification<Shipment> specification, Pageable pageable);

	/** Only for one of its two companies: for the rest it does not exist. */
	@Query("select s from Shipment s where s.id = :id and (s.originId = :companyId or s.destinationId = :companyId)")
	Optional<Shipment> findVisible(Long id, Long companyId);

	/** The key belongs to the company that sends. */
	Optional<Shipment> findByOriginIdAndRequestKey(Long originId, UUID requestKey);

}
