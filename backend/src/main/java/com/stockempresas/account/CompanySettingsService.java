package com.stockempresas.account;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.stockempresas.shared.BusinessException;
import com.stockempresas.shared.ErrorCode;

/** What an administrator decides about the own company, which always comes from the session. */
@Service
class CompanySettingsService {

	private static final Logger log = LoggerFactory.getLogger(CompanySettingsService.class);

	private final CompanyRepository companies;

	private final AppUserRepository users;

	private final SellingGuard sales;

	CompanySettingsService(CompanyRepository companies, AppUserRepository users, SellingGuard sales) {
		this.companies = companies;
		this.users = users;
		this.sales = sales;
	}

	@PreAuthorize("hasRole('ADMIN')")
	@Transactional(readOnly = true)
	CompanySettingsResponse find(SignedInUser user) {
		return CompanySettingsResponse.of(companies.findById(user.companyId()));
	}

	/**
	 * Locks the company first, as UserService does: while waiting, whoever asks may have lost the role, or the company
	 * may have been suspended. With sales in progress it cannot stop selling: 409 OPEN_PURCHASES. The published products
	 * keep their mark, so they come back if it sells again.
	 */
	@PreAuthorize("hasRole('ADMIN')")
	@Transactional
	CompanySettingsResponse change(SignedInUser user, CompanySettingsRequest request) {
		Company company = companies.findByIdForUpdate(user.companyId());
		if (!users.isActiveAdministrator(user.id(), user.companyId())) {
			throw new BusinessException(ErrorCode.NOT_ALLOWED);
		}
		boolean stopsSelling = company.sellsToCompanies() && !request.sellsToCompanies();
		if (stopsSelling && sales.hasOpenSales(company.id())) {
			throw new BusinessException(ErrorCode.OPEN_PURCHASES);
		}
		company.changeSettings(request.type(), request.sellsToCompanies(), request.delivers());
		log.info("Company settings changed. companyId={} by={}", company.id(), user.id());
		return CompanySettingsResponse.of(company);
	}

}
