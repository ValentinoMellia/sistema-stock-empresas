package com.stockempresas.network;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.repository.Repository;

/**
 * The screen only reaches the network of its own company. The ids of findByIdIn must come from rows
 * already found for that company, never from the screen.
 */
interface NetworkRepository extends Repository<Network, Long> {

	Network save(Network network);

	void flush();

	Optional<Network> findByCompanyId(Long companyId);

	List<Network> findByIdIn(Collection<Long> ids);

}
