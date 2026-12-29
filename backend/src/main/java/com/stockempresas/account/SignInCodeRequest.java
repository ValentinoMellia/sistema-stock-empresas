package com.stockempresas.account;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

record SignInCodeRequest(@NotNull(message = "Falta el código") @Pattern(regexp = "[0-9]{6}",
		message = "Tiene que tener 6 números") String code) {

	SignInCodeRequest {
		code = code == null || code.isBlank() ? null : code.strip();
	}

	/** Spring MVC writes the request in its debug log. */
	@Override
	public String toString() {
		return "SignInCodeRequest[hidden]";
	}

}
