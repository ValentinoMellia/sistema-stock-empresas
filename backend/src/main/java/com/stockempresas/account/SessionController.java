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
import org.springframework.web.bind.annotation.SessionAttribute;

import com.stockempresas.account.AuthService.SignInResult;

/** Sign in, who am I and sign out. Spring only does the session steps by itself with its own login form. */
@RestController
@RequestMapping("/api/v1/session")
class SessionController {

	/** Where the session keeps who still has to write the code. */
	private static final String PENDING = "pendingSignIn";

	private final AuthService auth;

	private final CsrfTokenRepository csrfTokens;

	private final SecurityContextRepository sessions = new HttpSessionSecurityContextRepository();

	SessionController(AuthService auth, CsrfTokenRepository csrfTokens) {
		this.auth = auth;
		this.csrfTokens = csrfTokens;
	}

	@PostMapping
	SignInResponse signIn(@Valid @RequestBody SignInRequest credentials, HttpServletRequest request,
			HttpServletResponse response) {
		SignInResult result = auth.signIn(credentials.email(), credentials.password());
		if (result.pending() != null) {
			// Whoever was signed in here before is not any more.
			closeSession(request, response);
			request.getSession().setAttribute(PENDING, result.pending());
			return new CodeRequiredResponse(true);
		}
		return openSession(result.user(), request, response);
	}

	@PostMapping("/code")
	SessionResponse finishSignIn(@Valid @RequestBody SignInCodeRequest answer,
			@SessionAttribute(name = PENDING, required = false) PendingSignIn pending, HttpServletRequest request,
			HttpServletResponse response) {
		return openSession(auth.finishSignIn(pending, answer.code()), request, response);
	}

	@PostMapping("/code/resend")
	@ResponseStatus(HttpStatus.ACCEPTED)
	void resendCode(@SessionAttribute(name = PENDING, required = false) PendingSignIn pending,
			HttpServletRequest request) {
		PendingSignIn renewed = auth.resendCode(pending);
		request.getSession().setAttribute(PENDING, renewed);
	}

	@GetMapping
	SessionResponse whoAmI(@AuthenticationPrincipal SignedInUser user) {
		return SessionResponse.of(user);
	}

	@DeleteMapping
	@ResponseStatus(HttpStatus.NO_CONTENT)
	void signOut(HttpServletRequest request, HttpServletResponse response) {
		closeSession(request, response);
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

	private SessionResponse openSession(SignedInUser user, HttpServletRequest request, HttpServletResponse response) {
		// A session id known before signing in must not work afterwards (session fixation).
		if (request.getSession(false) != null) {
			request.changeSessionId();
			request.getSession().removeAttribute(PENDING);
		}
		sessions.saveContext(new SecurityContextImpl(user.authentication()), request, response);
		renewCsrfToken(request, response);
		return SessionResponse.of(user);
	}

	private void closeSession(HttpServletRequest request, HttpServletResponse response) {
		// Invalidates the session and clears the security context.
		new SecurityContextLogoutHandler().logout(request, response, SecurityContextHolder.getContext().getAuthentication());
		renewCsrfToken(request, response);
	}

	private void renewCsrfToken(HttpServletRequest request, HttpServletResponse response) {
		csrfTokens.saveToken(csrfTokens.generateToken(request), request, response);
	}

	/** The first step answers one of the two. The screen tells them apart by "codeRequired". */
	sealed interface SignInResponse {
	}

	/** Nothing about the person: they only wrote the password. */
	record CodeRequiredResponse(boolean codeRequired) implements SignInResponse {
	}

	/** Company is null only for the platform administrator. */
	record SessionResponse(String name, Role role, String company, boolean sellsToCompanies, boolean twoFactor)
			implements SignInResponse {

		static SessionResponse of(SignedInUser user) {
			return new SessionResponse(user.name(), user.role(), user.companyName(), user.sellsToCompanies(),
					user.twoFactor());
		}

	}

}
