package com.stockempresas.account;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import com.stockempresas.account.RegistrationRequest.NewPassword;
import com.stockempresas.shared.PlainEmail;

/** The new password has the rules of the registration. */
record PasswordResetRequest(
		@NotBlank(message = "Falta el mail") @PlainEmail String email,
		@NotNull(message = "Falta el código") @Pattern(regexp = "[0-9]{6}", message = "Tiene que tener 6 números") String code,
		@NewPassword String password) {

	PasswordResetRequest {
		email = RegistrationRequest.cleanEmail(email);
		code = code == null || code.isBlank() ? null : code.strip();
	}

	/** Spring MVC writes the request in its debug log. */
	@Override
	public String toString() {
		return "PasswordResetRequest[hidden]";
	}

}
