package com.stockempresas.account;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/** Open to anyone. The answers, and how long they take, do not tell if an email has an account. */
@Tag(name = "Contraseña", description = "Elegir una contraseña nueva cuando se olvidó la anterior.")
@RestController
@RequestMapping("/api/v1/password-resets")
class PasswordResetController {

	private final PasswordResetService resets;

	PasswordResetController(PasswordResetService resets) {
		this.resets = resets;
	}

	/**
	 * Asking again replaces the previous code. Once per minute and five times per hour for each address, apart from
	 * the mails of the registration: after that, 429.
	 */
	@Operation(summary = "Pedir un código para cambiar la contraseña",
			description = "Manda un código por mail, que vence a los 5 minutos y reemplaza al anterior. Contesta lo "
				+ "mismo haya o no una cuenta con ese mail. Quién puede: cualquiera, sin ingresar.")
	@PostMapping
	@ResponseStatus(HttpStatus.ACCEPTED)
	void request(@Valid @RequestBody ResendCodeRequest request) {
		resets.request(request.email());
	}

	/** Any reason to refuse is the same 401 INVALID_CODE. A password that breaks the rules is a 400 and spends nothing. */
	@Operation(summary = "Elegir la contraseña nueva",
			description = "Con el código recibido. Cierra todas las sesiones de la persona, no inicia otra y le avisa "
				+ "por mail. Un código equivocado, uno vencido y un mail sin cuenta dan el mismo 401 INVALID_CODE. "
				+ "Quién puede: cualquiera, sin ingresar.")
	@PostMapping("/confirmations")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void confirm(@Valid @RequestBody PasswordResetRequest request) {
		resets.confirm(request);
	}

}
