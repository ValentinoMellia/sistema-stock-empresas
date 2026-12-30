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

/** Open to anyone. The answers do not tell if an email already has an account. */
@Tag(name = "Registro", description = "Alta de una empresa con su primer administrador, y confirmación del mail.")
@RestController
@RequestMapping("/api/v1")
class RegistrationController {

	private final RegistrationService registrations;

	RegistrationController(RegistrationService registrations) {
		this.registrations = registrations;
	}

	/**
	 * A CUIT that another company has: 409 CUIT_TAKEN. If the mail fails it is a 503 and the account is already
	 * created, so the person asks for another code.
	 */
	@Operation(summary = "Registrar una empresa",
			description = "Crea la empresa y su administrador, y manda un código por mail. Contesta lo mismo si el "
				+ "mail ya tiene cuenta. Quién puede: cualquiera, sin ingresar.")
	@PostMapping("/registrations")
	@ResponseStatus(HttpStatus.ACCEPTED)
	void register(@Valid @RequestBody RegistrationRequest request) {
		registrations.register(request);
	}

	/** Any reason to refuse is the same 401 INVALID_CODE. */
	@Operation(summary = "Confirmar el mail",
			description = "Activa la cuenta con el código recibido y la contraseña elegida al registrarse. Quién "
				+ "puede: cualquiera, sin ingresar.")
	@PostMapping("/email-confirmations")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void confirm(@Valid @RequestBody EmailConfirmationRequest request) {
		registrations.confirm(request);
	}

	/**
	 * Once per minute and five times per hour for each address, counted together with registering: after that, 429.
	 */
	@Operation(summary = "Pedir otro código",
			description = "Manda un código nuevo. Contesta lo mismo haya o no una cuenta esperando. Quién puede: "
				+ "cualquiera, sin ingresar.")
	@PostMapping("/email-confirmations/resend")
	@ResponseStatus(HttpStatus.ACCEPTED)
	void resend(@Valid @RequestBody ResendCodeRequest request) {
		registrations.resend(request);
	}

}
