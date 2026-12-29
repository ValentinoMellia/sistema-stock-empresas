package com.stockempresas.purchase;

import java.util.List;

import org.springframework.data.repository.Repository;

interface PurchaseEventRepository extends Repository<PurchaseEvent, Long> {

	PurchaseEvent save(PurchaseEvent event);

	List<PurchaseEvent> findByPurchaseIdOrderById(Long purchaseId);

}
