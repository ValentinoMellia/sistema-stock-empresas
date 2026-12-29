package com.stockempresas.product;

import java.util.Collection;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

/** Only saves and searches: an old notice is never changed. */
interface CatalogChangeRepository extends Repository<CatalogChange, Long> {

	CatalogChange save(CatalogChange change);

	Page<CatalogChange> findByProductIdAndCompanyIdAndType(Long productId, Long companyId, CatalogChangeType type,
			Pageable pageable);

	/** The notices that other companies can see, newest first. */
	Page<CatalogChange> findByCompanyIdInAndVisibleTrueOrderByIdDesc(Collection<Long> companyIds, Pageable pageable);

	@Query("select coalesce(max(c.id), 0) from CatalogChange c where c.companyId = :companyId")
	long lastIdOf(Long companyId);

	@Query("select coalesce(max(c.id), 0) from CatalogChange c")
	long lastId();

}
