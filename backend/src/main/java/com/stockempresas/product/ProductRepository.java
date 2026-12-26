package com.stockempresas.product;

import java.util.Optional;

import org.springframework.data.repository.Repository;

/** Every search asks for the company, so a product of another one is never found. */
interface ProductRepository extends Repository<Product, Long> {

	Product save(Product product);

	void flush();

	Optional<Product> findByIdAndCompanyId(Long id, Long companyId);

}
