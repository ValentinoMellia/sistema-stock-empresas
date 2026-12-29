package com.stockempresas.product;

import jakarta.validation.constraints.Size;

import com.stockempresas.shared.PlainText;

/** A null or empty text does not filter. */
record CatalogFilter(@Size(max = 160, message = "Puede tener hasta 160 caracteres") @PlainText String q) {

	CatalogFilter {
		q = q == null ? "" : q.strip();
	}

}
