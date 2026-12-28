package com.stockempresas.product;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.repository.Repository;

/** Only saves and searches: an old notice is never changed. */
interface CatalogChangeRepository extends Repository<CatalogChange, Long> {

	CatalogChange save(CatalogChange change);

	Page<CatalogChange> findByProductIdAndCompanyIdAndType(Long productId, Long companyId, CatalogChangeType type,
			Pageable pageable);

}
