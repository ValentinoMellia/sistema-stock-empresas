package com.stockempresas.purchase;

import java.util.List;

import org.springframework.data.repository.Repository;

interface PurchaseLineRepository extends Repository<PurchaseLine, Long> {

	PurchaseLine save(PurchaseLine line);

	List<PurchaseLine> findByPurchaseIdOrderById(Long purchaseId);

}
