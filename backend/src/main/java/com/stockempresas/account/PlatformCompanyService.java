package com.stockempresas.account;

import java.time.Clock;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.stockempresas.shared.BusinessException;
import com.stockempresas.shared.ErrorCode;
import com.stockempresas.shared.PageQuery;
import com.stockempresas.shared.PageRequestFactory;

/**
 * What the platform does with the companies. Its role is out of the RoleHierarchy: it can do nothing of a company, and
 * nobody of a company can do this.
 */
@Service
class PlatformCompanyService {

	private static final Logger log = LoggerFactory.getLogger(PlatformCompanyService.class);

	private static final PageRequestFactory PAGES = new PageRequestFactory(Sort.Order.asc("name"));

	private final CompanyRepository companies;

	private final Clock clock;

	PlatformCompanyService(CompanyRepository companies, Clock clock) {
		this.companies = companies;
		this.clock = clock;
	}

	/** Every company, also the suspended ones and the ones that did not confirm the email. */
	@PreAuthorize("hasRole('PLATFORM_ADMIN')")
	@Transactional(readOnly = true)
	Page<PlatformCompanyResponse> list(PlatformCompanyFilter filter, PageQuery page) {
		return companies.findAll(CompanySpecifications.matching(filter), PAGES.create(page))
			.map(PlatformCompanyResponse::of);
	}

	/**
	 * LiveUserFilter closes the sessions of its people on their next request. Nothing in progress changes: it waits
	 * until the company comes back. An operation that had already started can still end. 409 INVALID_STATUS if it was
	 * already suspended.
	 */
	@PreAuthorize("hasRole('PLATFORM_ADMIN')")
	@Transactional
	PlatformCompanyResponse suspend(SignedInUser user, Long id, SuspendCompanyRequest request) {
		Company company = lock(id, false);
		company.suspend(clock.instant(), request.reason());
		log.info("Company suspended. companyId={} by={}", id, user.id());
		return PlatformCompanyResponse.of(company);
	}

	/** 409 INVALID_STATUS if it was not suspended. */
	@PreAuthorize("hasRole('PLATFORM_ADMIN')")
	@Transactional
	PlatformCompanyResponse reactivate(SignedInUser user, Long id) {
		Company company = lock(id, true);
		company.reactivate();
		log.info("Company reactivated. companyId={} by={}", id, user.id());
		return PlatformCompanyResponse.of(company);
	}

	/**
	 * Looks at the status after waiting: of two suspensions at once, the second one finds it done. A registration may
	 * also have replaced the company meanwhile, and then it is not there.
	 */
	private Company lock(Long id, boolean suspended) {
		Company company = companies.findByIdForUpdate(id);
		if (company == null) {
			throw new BusinessException(ErrorCode.NOT_FOUND);
		}
		if (company.suspended() != suspended) {
			throw new BusinessException(ErrorCode.INVALID_STATUS);
		}
		return company;
	}

}
