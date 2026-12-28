package com.stockempresas.account;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Sort;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.stockempresas.account.CompanyController.CompanyFilter;
import com.stockempresas.shared.BusinessException;
import com.stockempresas.shared.ErrorCode;
import com.stockempresas.shared.PageQuery;
import com.stockempresas.shared.PageRequestFactory;

/** The companies as the others see them. Other modules ask here, never for the Company. */
@Service
public class CompanyService {

	private static final PageRequestFactory PAGES = new PageRequestFactory(Sort.Order.asc("name"));

	private final CompanyRepository companies;

	CompanyService(CompanyRepository companies) {
		this.companies = companies;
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

}
