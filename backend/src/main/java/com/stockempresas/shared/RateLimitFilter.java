package com.stockempresas.shared;

import java.io.IOException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpMethod;
import org.springframework.security.core.AuthenticatedPrincipal;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;

import com.stockempresas.shared.RateLimitCounter.Refusal;
import com.stockempresas.shared.RateLimitProperties.Limit;

/**
 * Refuses with a 429 whoever sends too many requests, before the operation runs. Whoever signed in is counted
 * as a person, whatever they ask; the operations open to anyone are also counted by address.
 */
class RateLimitFilter extends OncePerRequestFilter {

	private static final Logger log = LoggerFactory.getLogger(RateLimitFilter.class);

	private final RateLimitCounter counter;

	private final Limit perPerson;

	private final List<AddressLimit> addressLimits;

	private final HandlerExceptionResolver resolver;

	RateLimitFilter(Clock clock, RateLimitProperties limits, HandlerExceptionResolver resolver, boolean apiDocs) {
		this.counter = new RateLimitCounter(clock);
		this.perPerson = limits.perPerson();
		// The same matcher as the permissions, so writing the address another way does not avoid the limit.
		var path = PathPatternRequestMatcher.withDefaults();
		var limited = new ArrayList<>(List.of(
				new AddressLimit("sign-in", path.matcher(HttpMethod.POST, "/api/v1/session"), limits.signIn()),
				new AddressLimit("registration", path.matcher(HttpMethod.POST, "/api/v1/registrations"),
						limits.registration()),
				codes(path, "/api/v1/email-confirmations", limits),
				codes(path, "/api/v1/email-confirmations/resend", limits),
				codes(path, "/api/v1/invitations/check", limits),
				codes(path, "/api/v1/invitations/accept", limits),
				codes(path, "/api/v1/session/code", limits),
				codes(path, "/api/v1/session/code/resend", limits),
				codes(path, "/api/v1/password-resets", limits),
				codes(path, "/api/v1/password-resets/confirmations", limits)));
		if (apiDocs) {
			// The specification is what costs: the files of the page are not counted, or opening it would
			// use up the limit. It has the numbers of the sign in and its own count. Off, it is one more
			// address that nobody can see.
			limited.add(new AddressLimit("api-docs", path.matcher(HttpMethod.GET, "/v3/api-docs/**"), limits.signIn()));
		}
		this.addressLimits = List.copyOf(limited);
		this.resolver = resolver;
	}

	/** All of them share the name, so they share the count. */
	private static AddressLimit codes(PathPatternRequestMatcher.Builder path, String address,
			RateLimitProperties limits) {
		return new AddressLimit("codes", path.matcher(HttpMethod.POST, address), limits.codes());
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		Optional<Refusal> refusal = countPerson().or(() -> countAddress(request));
		if (refusal.isPresent()) {
			resolver.resolveException(request, response, null, new TooManyRequestsException(refusal.get().retryIn()));
			return;
		}
		chain.doFilter(request, response);
	}

	/** Without a session there is nobody to count: the permissions answer the 401. */
	private Optional<Refusal> countPerson() {
		Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
		if (authentication == null || !(authentication.getPrincipal() instanceof AuthenticatedPrincipal person)) {
			return Optional.empty();
		}
		Optional<Refusal> refusal = counter.take("person:" + person.getName(), perPerson);
		refusal.filter(Refusal::first).ifPresent(first -> log.warn("Too many requests. userId={}", person.getName()));
		return refusal;
	}

	// The address is not written in the log. Behind nginx it is the one nginx saw (see compose.yaml).
	private Optional<Refusal> countAddress(HttpServletRequest request) {
		for (AddressLimit limit : addressLimits) {
			if (limit.requests().matches(request)) {
				Optional<Refusal> refusal = counter.take(limit.name() + ":" + request.getRemoteAddr(), limit.limit());
				refusal.filter(Refusal::first)
					.ifPresent(first -> log.warn("Too many requests. limit={}", limit.name()));
				return refusal;
			}
		}
		return Optional.empty();
	}

	private record AddressLimit(String name, RequestMatcher requests, Limit limit) {
	}

}
