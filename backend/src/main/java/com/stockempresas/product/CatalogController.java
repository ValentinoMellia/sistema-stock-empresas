package com.stockempresas.product;

import jakarta.validation.Valid;

import org.springframework.data.web.PagedModel;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.stockempresas.shared.PageQuery;

/** The address is of a company, but the products live in this module. */
@RestController
@RequestMapping("/api/v1/companies/{id}/catalog")
class CatalogController {

	private final ProductService products;

	CatalogController(ProductService products) {
		this.products = products;
	}

	@GetMapping
	PagedModel<CatalogResponse> list(@PathVariable Long id, @Valid CatalogFilter filter, @Valid PageQuery page) {
		return new PagedModel<>(products.catalog(id, filter, page).map(CatalogResponse::of));
	}

}
