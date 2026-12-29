package com.stockempresas.account;

import java.util.Collection;
import java.util.List;

import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

/** The query of {@link CompanyDirectory}. It does not leave the suspended companies out. */
interface CompanySummaryRepository extends Repository<Company, Long> {

	/** Only the data that is shown, and all of it in one query. */
	@Query("""
			select c.id as id, c.name as name, c.type as type, c.sellsToCompanies as sellsToCompanies,
			    case when c.suspendedAt is null then false else true end as suspended
			from Company c where c.id in :ids""")
	List<SummaryRow> findSummaries(Collection<Long> ids);

	interface SummaryRow {

		Long getId();

		String getName();

		CompanyType getType();

		boolean getSellsToCompanies();

		boolean getSuspended();

	}

}
