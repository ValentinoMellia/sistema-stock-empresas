package com.stockempresas.account;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Sign in, who am I and sign out. Spring only does the session steps by itself with its own login form. */
@RestController
@RequestMapping("/api/v1/session")
class SessionController {

	private final AuthService auth;

	private final CsrfTokenRepository csrfTokens;

	private final SecurityContextRepository sessions = new HttpSessionSecurityContextRepository();

	SessionController(AuthService auth, CsrfTokenRepository csrfTokens) {
		this.auth = auth;
		this.csrfTokens = csrfTokens;
	}

	@PostMapping
	SessionResponse signIn(@Valid @RequestBody SignInRequest credentials, HttpServletRequest request,
			HttpServletResponse response) {
		SignedInUser user = auth.signIn(credentials.email(), credentials.password());
		// A session id known before signing in must not work afterwards (session fixation).
		if (request.getSession(false) != null) {
			request.changeSessionId();
		}
		sessions.saveContext(new SecurityContextImpl(user.authentication()), request, response);
		renewCsrfToken(request, response);
		return SessionResponse.of(user);
	}

	@GetMapping
	SessionResponse whoAmI(@AuthenticationPrincipal SignedInUser user) {
		return SessionResponse.of(user);
	}

	@DeleteMapping
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void signOut(HttpServletRequest request, HttpServletResponse response) {
		// Invalidates the session and clears the security context.
		new SecurityContextLogoutHandler().logout(request, response, SecurityContextHolder.getContext().getAuthentication());
		renewCsrfToken(request, response);
	}

	@PutMapping("/two-factor")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void changeTwoFactor(@AuthenticationPrincipal SignedInUser user, @RequestBody TwoFactorRequest request) {
		if (request.turnsOn()) {
			auth.turnOnTwoFactor(user);
		}
		else {
			auth.turnOffTwoFactor(user, request.requiredPassword());
		}
	}

	private void renewCsrfToken(HttpServletRequest request, HttpServletResponse response) {
		csrfTokens.saveToken(csrfTokens.generateToken(request), request, response);
	}

	/** Company is null only for the platform administrator. */
	record SessionResponse(String name, Role role, String company, boolean sellsToCompanies, boolean twoFactor) {

		static SessionResponse of(SignedInUser user) {
			return new SessionResponse(user.name(), user.role(), user.companyName(), user.sellsToCompanies(),
					user.twoFactor());
		}

	}

}
