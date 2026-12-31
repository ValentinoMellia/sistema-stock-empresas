package com.stockempresas.purchase;

import java.util.Collection;
import java.util.List;

import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

interface PurchaseLineRepository extends Repository<PurchaseLine, Long> {

	PurchaseLine save(PurchaseLine line);

	List<PurchaseLine> findByPurchaseIdOrderById(Long purchaseId);

	/** The lines of a whole page, in one query. */
	List<PurchaseLine> findByPurchaseIdIn(Collection<Long> purchaseIds);

	/** Together and at once: with an entity, Hibernate would insert the new lines before deleting the old ones. */
	@Modifying
	@Query("delete from PurchaseLine l where l.purchaseId = :purchaseId")
	void deleteByPurchaseId(Long purchaseId);

}
