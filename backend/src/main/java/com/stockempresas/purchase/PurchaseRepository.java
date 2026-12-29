package com.stockempresas.purchase;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

interface PurchaseRepository extends Repository<Purchase, Long> {

	Purchase save(Purchase purchase);

	void flush();

	/** Only for one of its two companies: for the rest it does not exist. */
	@Query("select p from Purchase p where p.id = :id and (p.buyerId = :companyId or p.supplierId = :companyId)")
	Optional<Purchase> findVisible(Long id, Long companyId);

	/** The key belongs to the company that buys. */
	Optional<Purchase> findByBuyerIdAndRequestKey(Long buyerId, UUID requestKey);

}
