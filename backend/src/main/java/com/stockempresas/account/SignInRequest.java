package com.stockempresas.account;

import java.util.Locale;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

record SignInRequest(
		@NotBlank(message = "Falta el mail") @Email(message = "El mail no es válido") String email,
		@NotBlank(message = "Falta la contraseña") String password) {

	/** The table only stores emails in lowercase. */
	SignInRequest {
		email = email == null ? null : email.strip().toLowerCase(Locale.ROOT);
	}

	/** Spring MVC writes the request in its debug log. */
	@Override
	public String toString() {
		return "SignInRequest[hidden]";
	}

}
