package com.stockempresas.account;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import com.stockempresas.shared.PlainText;

/** The people of the company read the reason when they try to sign in. */
record SuspendCompanyRequest(@NotBlank(message = "Falta el motivo") @Size(max = 500,
		message = "Puede tener hasta 500 caracteres") @PlainText String reason) {

	SuspendCompanyRequest {
		reason = reason == null ? null : reason.strip();
	}

	/** Spring MVC writes the request in its debug log. */
	@Override
	public String toString() {
		return "SuspendCompanyRequest[hidden]";
	}

}
