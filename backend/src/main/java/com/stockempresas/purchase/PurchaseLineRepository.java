package com.stockempresas.purchase;

import java.util.Collection;
import java.util.List;

import org.springframework.data.repository.Repository;

interface PurchaseLineRepository extends Repository<PurchaseLine, Long> {

	PurchaseLine save(PurchaseLine line);

	List<PurchaseLine> findByPurchaseIdOrderById(Long purchaseId);

	/** The lines of a whole page, in one query. */
	List<PurchaseLine> findByPurchaseIdIn(Collection<Long> purchaseIds);

}
