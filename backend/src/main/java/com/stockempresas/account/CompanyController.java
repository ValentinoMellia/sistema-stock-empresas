package com.stockempresas.account;

import jakarta.validation.Valid;

import org.springframework.data.web.PagedModel;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import com.stockempresas.shared.PageQuery;

/** Only public data of other companies: never their stock, people or contact. */
@Tag(name = "Empresas", description = "Buscar otras empresas.")
@RestController
@RequestMapping("/api/v1/companies")
class CompanyController {

	private final CompanyService companies;

	CompanyController(CompanyService companies) {
		this.companies = companies;
	}

	@Operation(summary = "Buscar empresas",
			description = "Por nombre o CUIT exacto. No incluye la propia ni las suspendidas. Quién puede: "
				+ "operador, supervisor o administrador.")
	@GetMapping
	PagedModel<CompanyResponse> search(@AuthenticationPrincipal SignedInUser user, @Valid CompanyFilter filter,
			@Valid PageQuery page) {
		return new PagedModel<>(companies.search(user, filter, page));
	}

	@Operation(summary = "Ver una empresa",
			description = "Sus datos públicos. Quién puede: operador, supervisor o administrador.")
	@GetMapping("/{id}")
	CompanyResponse find(@PathVariable Long id) {
		return companies.findVisible(id);
	}

}
