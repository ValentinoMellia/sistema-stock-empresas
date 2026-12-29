package com.stockempresas.account;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

import com.stockempresas.account.CompanySummaryRepository.SummaryRow;

/**
 * The basic data of the companies, suspended ones included, for the modules that only keep their ids.
 * It is not an API operation and does not check who asks: the ids must come from the own data of the
 * caller, such as its shipments or its network. Never pass an id sent by the screen: use
 * {@link CompanyService#findVisible} for that.
 */
@Component
public class CompanyDirectory {

	/** What another module shows of a company. */
	public record CompanySummary(String name, CompanyType type, boolean sellsToCompanies, boolean suspended) {
	}

	private final CompanySummaryRepository companies;

	CompanyDirectory(CompanySummaryRepository companies) {
		this.companies = companies;
	}

	/** The data of each id that exists. One query, however many there are. */
	public Map<Long, CompanySummary> summariesOf(Collection<Long> ids) {
		// An empty "in" still goes to the database.
		if (ids.isEmpty()) {
			return Map.of();
		}
		return companies.findSummaries(ids).stream().collect(Collectors.toMap(SummaryRow::getId,
				row -> new CompanySummary(row.getName(), row.getType(), row.getSellsToCompanies(),
						row.getSuspended())));
	}

	/**
	 * The ids of the companies with that text in their name, ignoring case. The person may not know
	 * them: use them only to filter the own data of the caller, and never put them in an answer.
	 */
	public List<Long> idsByName(String text) {
		return companies.findIdsByName(text);
	}

}
