package com.stockempresas.shipment;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.Repository;

interface ShipmentRepository extends Repository<Shipment, Long> {

	Shipment save(Shipment shipment);

	void flush();

	/** A page and its total. The specification must come from ShipmentSpecifications, which always asks for the company. */
	Page<Shipment> findAll(Specification<Shipment> specification, Pageable pageable);

	/** Only for one of its two companies: for the rest it does not exist. */
	@Query("select s from Shipment s where s.id = :id and (s.originId = :companyId or s.destinationId = :companyId)")
	Optional<Shipment> findVisible(Long id, Long companyId);

	/** The same, but it waits for whoever is changing it, up to 3 seconds. Then the answer is BUSY. */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "3000"))
	@Query("select s from Shipment s where s.id = :id and (s.originId = :companyId or s.destinationId = :companyId)")
	Optional<Shipment> findVisibleForUpdate(Long id, Long companyId);

	/** The shipments of many purchases, in one query. Each purchase has one at most. */
	List<Shipment> findByPurchaseIdIn(Collection<Long> purchaseIds);

	/** The key belongs to the company that sends. */
	Optional<Shipment> findByOriginIdAndRequestKey(Long originId, UUID requestKey);

}
