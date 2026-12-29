package com.stockempresas.network;

import java.util.Optional;

import org.springframework.data.repository.Repository;

/** A network is only searched by its company, so the one of another company is never found. */
interface NetworkRepository extends Repository<Network, Long> {

	Network save(Network network);

	void flush();

	Optional<Network> findByCompanyId(Long companyId);

}
