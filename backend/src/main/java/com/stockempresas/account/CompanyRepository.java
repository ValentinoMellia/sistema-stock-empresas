package com.stockempresas.account;

import java.util.Optional;

import org.springframework.data.repository.Repository;

interface CompanyRepository extends Repository<Company, Long> {

	Optional<Company> findByCuit(String cuit);

	Company save(Company company);

	void delete(Company company);

}
