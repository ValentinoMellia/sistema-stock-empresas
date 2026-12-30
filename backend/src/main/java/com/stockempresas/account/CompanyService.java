package com.stockempresas.account;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.stockempresas.shared.BusinessException;
import com.stockempresas.shared.ErrorCode;
import com.stockempresas.shared.PageQuery;
import com.stockempresas.shared.PageRequestFactory;

/** The companies as the others see them. Other modules ask here, never for the Company. */
@Service
public class CompanyService {

	private static final PageRequestFactory PAGES = new PageRequestFactory(Sort.Order.asc("name"));

	private final CompanyRepository companies;

	private final AppUserRepository users;

	CompanyService(CompanyRepository companies, AppUserRepository users) {
		this.companies = companies;
		this.users = users;
	}

	/** The other companies. The own one is left out: nobody looks for it here. */
	@PreAuthorize("hasRole('OPERATOR')")
	@Transactional(readOnly = true)
	Page<CompanyResponse> search(SignedInUser user, CompanyFilter filter, PageQuery page) {
		return companies.search(user.companyId(), filter.q(), filter.sells(), PAGES.create(page))
			.map(CompanyResponse::of);
	}

	/** A company that is not visible answers the same as one that does not exist. */
	@PreAuthorize("hasRole('OPERATOR')")
	@Transactional(readOnly = true)
	public CompanyResponse findVisible(Long id) {
		return companies.findVisible(id)
			.map(CompanyResponse::of)
			.orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
	}

	/**
	 * The same, for whoever is about to depend on what it answers: the company does not change until the transaction of
	 * the caller ends. The company goes before any purchase, shipment or product: another order could leave two
	 * operations waiting for each other.
	 */
	@PreAuthorize("hasRole('OPERATOR')")
	@Transactional(propagation = Propagation.MANDATORY)
	public CompanyResponse lockVisible(Long id) {
		return companies.findVisibleForShare(id)
			.map(CompanyResponse::of)
			.orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
	}

	/**
	 * For what only a company that sells can do. The session says what was true when the request arrived, and an
	 * administrator may be changing it, or the platform suspending the company: this waits, and then the company goes
	 * on as it is until the transaction of the caller ends. It goes first, as lockVisible.
	 */
	@PreAuthorize("hasRole('OPERATOR')")
	@Transactional(propagation = Propagation.MANDATORY)
	public void requireSelling(SignedInUser user) {
		Company company = companies.findByIdForShare(user.companyId());
		if (company.suspended()) {
			throw new BusinessException(ErrorCode.COMPANY_SUSPENDED);
		}
		if (!company.sellsToCompanies()) {
			throw new BusinessException(ErrorCode.COMPANY_DOES_NOT_SELL);
		}
	}

	/**
	 * The same, for what only its administrators can do. Changing a role or deactivating someone locks the company, so
	 * whoever asks goes on being one too.
	 */
	@PreAuthorize("hasRole('ADMIN')")
	@Transactional(propagation = Propagation.MANDATORY)
	public void requireSellingAdministrator(SignedInUser user) {
		requireSelling(user);
		if (!users.isActiveAdministrator(user.id(), user.companyId())) {
			throw new BusinessException(ErrorCode.NOT_ALLOWED);
		}
	}

}
