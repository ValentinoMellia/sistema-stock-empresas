package com.stockempresas.account;

import java.io.IOException;
import java.util.Optional;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.web.authentication.logout.SecurityContextLogoutHandler;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;

/**
 * Reads the user again on every request, so a new role, a deactivation, a suspension
 * or another password applies at once. It costs one query per request.
 */
class LiveUserFilter extends OncePerRequestFilter {

	private static final Logger log = LoggerFactory.getLogger(LiveUserFilter.class);

	private final AuthService auth;

	private final HandlerExceptionResolver resolver;

	LiveUserFilter(AuthService auth, HandlerExceptionResolver resolver) {
		this.auth = auth;
		this.resolver = resolver;
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		Authentication saved = SecurityContextHolder.getContext().getAuthentication();
		if (saved != null && saved.getPrincipal() instanceof SignedInUser user) {
			Optional<SignedInUser> current;
			try {
				current = auth.reread(user);
			}
			catch (RuntimeException ex) {
				// No controller has run yet, so ApiExceptionHandler would not see this failure by itself.
				resolver.resolveException(request, response, null, ex);
				return;
			}
			if (current.isPresent()) {
				// A new context: changing the saved one would also change the session.
				SecurityContextHolder.setContext(new SecurityContextImpl(current.get().authentication()));
			}
			else {
				// The request goes on as anonymous, and the rules of SecurityConfig answer the 401.
				log.info("Session closed: user deactivated, company suspended or password changed. userId={}", user.id());
				new SecurityContextLogoutHandler().logout(request, response, saved);
			}
		}
		chain.doFilter(request, response);
	}

}
