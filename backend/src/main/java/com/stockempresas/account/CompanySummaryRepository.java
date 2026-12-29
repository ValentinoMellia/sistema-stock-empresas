package com.stockempresas.account;

import java.util.Collection;
import java.util.List;

import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

/** The queries of {@link CompanyDirectory}. They do not leave the suspended companies out. */
interface CompanySummaryRepository extends Repository<Company, Long> {

	/** Only the data that is shown, and all of it in one query. */
	@Query("""
			select c.id as id, c.name as name, c.type as type, c.sellsToCompanies as sellsToCompanies,
			    case when c.suspendedAt is null then false else true end as suspended
			from Company c where c.id in :ids""")
	List<SummaryRow> findSummaries(Collection<Long> ids);

	/** locate has no wildcards, so "%" and "_" are searched as they are. */
	@Query("select c.id from Company c where locate(lower(:text), lower(c.name)) > 0")
	List<Long> findIdsByName(String text);

	interface SummaryRow {

		Long getId();

		String getName();

		CompanyType getType();

		boolean getSellsToCompanies();

		boolean getSuspended();

	}

}
