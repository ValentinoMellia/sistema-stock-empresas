package com.stockempresas.product;

import jakarta.validation.constraints.Size;

import com.stockempresas.shared.PlainText;

/** What the list is filtered by. A null or empty value does not filter. */
record ProductFilter(@Size(max = 160, message = "Puede tener hasta 160 caracteres") @PlainText String q,
		Boolean published, Boolean withoutStock) {

	ProductFilter {
		q = q == null ? "" : q.strip();
	}

}
