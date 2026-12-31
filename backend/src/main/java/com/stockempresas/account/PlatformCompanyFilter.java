package com.stockempresas.account;

import jakarta.validation.constraints.Size;

import com.stockempresas.shared.PlainText;

/** What the list of the platform is filtered by. A null or empty value does not filter. */
record PlatformCompanyFilter(@Size(max = 160, message = "Puede tener hasta 160 caracteres") @PlainText String q,
		Boolean suspended) {

	PlatformCompanyFilter {
		q = q == null ? "" : q.strip();
	}

}
