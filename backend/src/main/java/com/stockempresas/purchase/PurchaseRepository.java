package com.stockempresas.purchase;

import java.util.Collection;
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

interface PurchaseRepository extends Repository<Purchase, Long> {

	Purchase save(Purchase purchase);

	void flush();

	/** A page and its total. The specification must come from PurchaseSpecifications, which always asks for the company. */
	Page<Purchase> findAll(Specification<Purchase> specification, Pageable pageable);

	/** Only for one of its two companies: for the rest it does not exist. */
	@Query("select p from Purchase p where p.id = :id and (p.buyerId = :companyId or p.supplierId = :companyId)")
	Optional<Purchase> findVisible(Long id, Long companyId);

	/** The same, but it waits for whoever is changing it, up to 3 seconds. Then the answer is BUSY. */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "3000"))
	@Query("select p from Purchase p where p.id = :id and (p.buyerId = :companyId or p.supplierId = :companyId)")
	Optional<Purchase> findVisibleForUpdate(Long id, Long companyId);

	boolean existsBySupplierIdAndStatusIn(Long supplierId, Collection<PurchaseStatus> statuses);

	/** The key belongs to the company that buys. */
	Optional<Purchase> findByBuyerIdAndRequestKey(Long buyerId, UUID requestKey);

}
