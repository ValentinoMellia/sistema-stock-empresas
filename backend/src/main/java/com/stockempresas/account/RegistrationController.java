package com.stockempresas.account;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Open to anyone. The answers do not tell if an email already has an account. */
@RestController
@RequestMapping("/api/v1")
class RegistrationController {

	private final RegistrationService registrations;

	RegistrationController(RegistrationService registrations) {
		this.registrations = registrations;
	}

	@PostMapping("/registrations")
	@ResponseStatus(HttpStatus.ACCEPTED)
	void register(@Valid @RequestBody RegistrationRequest request) {
		registrations.register(request);
	}

	@PostMapping("/email-confirmations")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void confirm(@Valid @RequestBody EmailConfirmationRequest request) {
		registrations.confirm(request);
	}

	@PostMapping("/email-confirmations/resend")
	@ResponseStatus(HttpStatus.ACCEPTED)
	void resend(@Valid @RequestBody ResendCodeRequest request) {
		registrations.resend(request);
	}

}
