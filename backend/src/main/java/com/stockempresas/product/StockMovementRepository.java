package com.stockempresas.product;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.repository.Repository;

/** Only saves and searches: the history is never changed. */
interface StockMovementRepository extends Repository<StockMovement, Long> {

	StockMovement save(StockMovement movement);

	void flush();

	Optional<StockMovement> findByCompanyIdAndRequestKey(Long companyId, UUID requestKey);

}
