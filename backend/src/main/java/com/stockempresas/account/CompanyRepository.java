package com.stockempresas.account;

import java.util.Optional;

import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;

import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;
import org.springframework.data.repository.Repository;

interface CompanyRepository extends Repository<Company, Long> {

	Optional<Company> findByCuit(String cuit);

	/**
	 * Changes to the people of one company go one by one until the transaction ends. Waits up to 3
	 * seconds, as ProductRepository does. Then the answer is BUSY.
	 */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "3000"))
	@Query("select c from Company c where c.id = :id")
	Company findByIdForUpdate(Long id);

	Company save(Company company);

	void delete(Company company);

}
