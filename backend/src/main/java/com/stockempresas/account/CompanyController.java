package com.stockempresas.account;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;

import org.springframework.data.web.PagedModel;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.stockempresas.shared.PageQuery;
import com.stockempresas.shared.PlainText;

@RestController
@RequestMapping("/api/v1/companies")
class CompanyController {

	private final CompanyService companies;

	CompanyController(CompanyService companies) {
		this.companies = companies;
	}

	@GetMapping
	PagedModel<CompanyResponse> search(@AuthenticationPrincipal SignedInUser user, @Valid CompanyFilter filter,
			@Valid PageQuery page) {
		return new PagedModel<>(companies.search(user, filter, page));
	}

	@GetMapping("/{id}")
	CompanyResponse find(@PathVariable Long id) {
		return companies.findVisible(id);
	}

	/** What the list is filtered by. A null or empty value does not filter. */
	record CompanyFilter(@Size(max = 160, message = "Puede tener hasta 160 caracteres") @PlainText String q,
			Boolean sells) {

		CompanyFilter {
			q = q == null ? "" : q.strip();
		}

	}

}
