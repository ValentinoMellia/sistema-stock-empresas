package com.stockempresas.product;

import java.util.Optional;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

/** Every search asks for the company, so a product of another one is never found. */
interface ProductRepository extends Repository<Product, Long> {

	Product save(Product product);

	void flush();

	Optional<Product> findByIdAndCompanyId(Long id, Long companyId);

	/** Waits for whoever is changing the product, and reads it as they left it. */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select p from Product p where p.id = :id and p.companyId = :companyId")
	Optional<Product> findByIdAndCompanyIdForUpdate(Long id, Long companyId);

}
