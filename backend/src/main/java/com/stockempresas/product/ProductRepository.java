package com.stockempresas.product;

import java.util.Optional;

import jakarta.persistence.LockModeType;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

/** Every search asks for the company, so a product of another one is never found. */
interface ProductRepository extends Repository<Product, Long> {

	Product save(Product product);

	void flush();

	/**
	 * A page and its total. The specification must come from ProductSpecifications, which always
	 * asks for the company. JpaSpecificationExecutor would also bring ways to skip it.
	 */
	Page<Product> findAll(Specification<Product> specification, Pageable pageable);

	Optional<Product> findByIdAndCompanyId(Long id, Long companyId);

	/** Waits for whoever is changing the product, and reads it as they left it. */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select p from Product p where p.id = :id and p.companyId = :companyId")
	Optional<Product> findByIdAndCompanyIdForUpdate(Long id, Long companyId);

}
