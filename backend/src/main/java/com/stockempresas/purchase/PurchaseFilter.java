package com.stockempresas.purchase;

import jakarta.validation.constraints.Size;

import com.stockempresas.shared.PlainText;

/** What the list is filtered by. A null or empty value does not filter. */
record PurchaseFilter(PurchaseSide side, PurchaseStatus status,
		@Size(max = 160, message = "Puede tener hasta 160 caracteres") @PlainText String q) {

	PurchaseFilter {
		q = q == null ? "" : q.strip();
	}

}
