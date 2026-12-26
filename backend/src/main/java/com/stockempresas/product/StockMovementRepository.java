package com.stockempresas.product;

import org.springframework.data.repository.Repository;

/** Only saves: the history is never changed. */
interface StockMovementRepository extends Repository<StockMovement, Long> {

	StockMovement save(StockMovement movement);

}
