package com.stockempresas.account;

import java.util.Optional;

import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

interface CompanyRepository extends Repository<Company, Long> {

	Optional<Company> findByCuit(String cuit);

	Company save(Company company);

	void delete(Company company);

	/** Visible: not suspended, and at least one of its people confirmed the email. */
	@Query("""
			select c from Company c
			where c.id = :id and c.suspendedAt is null
			and exists (select 1 from AppUser u where u.company = c and u.emailConfirmedAt is not null)""")
	Optional<Company> findVisible(Long id);

}
