package com.stockempresas.product;

import jakarta.validation.Valid;

import org.springframework.data.web.PagedModel;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import com.stockempresas.shared.PageQuery;

/** The address is of a company, but the products live in this module. */
@Tag(name = "Catálogo", description = "Lo que otra empresa ofrece.")
@RestController
@RequestMapping("/api/v1/companies/{id}/catalog")
class CatalogController {

	private final ProductService products;

	CatalogController(ProductService products) {
		this.products = products;
	}

	@Operation(summary = "Ver el catálogo de una empresa",
			description = "Solo lo publicado, sin stock. Vacío si la empresa no vende. Quién puede: operador, "
				+ "supervisor o administrador.")
	@GetMapping
	PagedModel<CatalogResponse> list(@PathVariable Long id, @Valid CatalogFilter filter, @Valid PageQuery page) {
		return new PagedModel<>(products.catalog(id, filter, page).map(CatalogResponse::of));
	}

}
