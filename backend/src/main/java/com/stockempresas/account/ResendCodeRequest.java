package com.stockempresas.account;

import java.util.Locale;

import jakarta.validation.constraints.NotBlank;

import com.stockempresas.shared.PlainEmail;

record ResendCodeRequest(@NotBlank(message = "Falta el mail") @PlainEmail String email) {

	/** The table only stores emails in lowercase. */
	ResendCodeRequest {
		email = email == null ? null : email.strip().toLowerCase(Locale.ROOT);
	}

	/** Spring MVC writes the request in its debug log. */
	@Override
	public String toString() {
		return "ResendCodeRequest[hidden]";
	}

}
