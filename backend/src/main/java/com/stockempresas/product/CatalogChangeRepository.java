package com.stockempresas.product;

import org.springframework.data.repository.Repository;

/** Only saves and searches: an old notice is never changed. */
interface CatalogChangeRepository extends Repository<CatalogChange, Long> {

	CatalogChange save(CatalogChange change);

}
