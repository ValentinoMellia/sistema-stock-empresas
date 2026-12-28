package com.stockempresas.account;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.stockempresas.shared.BusinessException;
import com.stockempresas.shared.ErrorCode;

/** The companies as the others see them. Other modules ask here, never for the Company. */
@Service
public class CompanyService {

	private final CompanyRepository companies;

	CompanyService(CompanyRepository companies) {
		this.companies = companies;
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
