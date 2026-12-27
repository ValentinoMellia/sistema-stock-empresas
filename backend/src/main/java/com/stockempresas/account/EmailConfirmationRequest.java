package com.stockempresas.account;

import java.util.Locale;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import com.stockempresas.shared.PlainEmail;

record EmailConfirmationRequest(
		@NotBlank(message = "Falta el mail") @PlainEmail String email,
		@NotNull(message = "Falta el código") @Pattern(regexp = "[0-9]{6}", message = "Tiene que tener 6 números") String code,
		@NotBlank(message = "Falta la contraseña") String password) {

	/** The table only stores emails in lowercase. */
	EmailConfirmationRequest {
		email = email == null ? null : email.strip().toLowerCase(Locale.ROOT);
		code = code == null || code.isBlank() ? null : code.strip();
	}

	/** Spring MVC writes the request in its debug log. */
	@Override
	public String toString() {
		return "EmailConfirmationRequest[hidden]";
	}

}
