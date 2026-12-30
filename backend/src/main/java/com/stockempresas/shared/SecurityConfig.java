package com.stockempresas.shared;

import java.time.Clock;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.access.hierarchicalroles.RoleHierarchy;
import org.springframework.security.access.hierarchicalroles.RoleHierarchyImpl;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.security.web.firewall.RequestRejectedHandler;
import org.springframework.web.servlet.HandlerExceptionResolver;

/**
 * Closed by default. The filters run before any controller, so they hand their errors to
 * the resolver of Spring MVC, which ends in ApiExceptionHandler.
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
@EnableConfigurationProperties(RateLimitProperties.class)
class SecurityConfig {

	@Bean
	SecurityFilterChain securityFilterChain(HttpSecurity http, CsrfTokenRepository csrfTokens,
			@Qualifier("handlerExceptionResolver") HandlerExceptionResolver resolver, Clock clock,
			RateLimitProperties rateLimits, @Value("${springdoc.api-docs.enabled}") boolean apiDocs) throws Exception {
		return http
			.authorizeHttpRequests(requests -> {
				// Off, these addresses are as closed as any other.
				if (apiDocs) {
					requests.requestMatchers(HttpMethod.GET, "/v3/api-docs", "/v3/api-docs/swagger-config",
							"/swagger-ui.html", "/swagger-ui/**").permitAll();
				}
				requests
					// A new public operation also goes in RateLimitFilter, to limit it by address.
					.requestMatchers(HttpMethod.POST, "/api/v1/session", "/api/v1/session/code",
							"/api/v1/session/code/resend", "/api/v1/registrations",
							"/api/v1/email-confirmations", "/api/v1/email-confirmations/resend",
							"/api/v1/invitations/check", "/api/v1/invitations/accept",
							"/api/v1/password-resets", "/api/v1/password-resets/confirmations").permitAll()
					.anyRequest().authenticated();
			})
			.csrf(csrf -> csrf.spa().csrfTokenRepository(csrfTokens))
			.exceptionHandling(errors -> errors
				.authenticationEntryPoint((request, response, ex) -> resolver.resolveException(request, response, null, ex))
				.accessDeniedHandler((request, response, ex) -> resolver.resolveException(request, response, null, ex)))
			// Saving the rejected request to replay it after sign in would create a session.
			.requestCache(AbstractHttpConfigurer::disable)
			.logout(AbstractHttpConfigurer::disable)
			// Here it is already known who asks. Not a bean: Spring Boot would also register it outside the chain.
			.addFilterAfter(new RateLimitFilter(clock, rateLimits, resolver, apiDocs), AnonymousAuthenticationFilter.class)
			.build();
	}

	/** Each role includes the next one. The platform administrator is left out on purpose. */
	@Bean
	static RoleHierarchy roleHierarchy() {
		return RoleHierarchyImpl.withDefaultRolePrefix()
			.role("ADMIN").implies("SUPERVISOR")
			.role("SUPERVISOR").implies("OPERATOR")
			.build();
	}

	/** The same repository spa() uses, as a bean so that signing in and out can renew the token. */
	@Bean
	CsrfTokenRepository csrfTokenRepository() {
		return CookieCsrfTokenRepository.withHttpOnlyFalse();
	}

	/** Writes the algorithm next to each hash, so it can change later without breaking the old ones. */
	@Bean
	PasswordEncoder passwordEncoder() {
		return PasswordEncoderFactories.createDelegatingPasswordEncoder();
	}

	/** Requests that the firewall of Spring Security refuses, such as a URL with ";". */
	@Bean
	RequestRejectedHandler requestRejectedHandler(
			@Qualifier("handlerExceptionResolver") HandlerExceptionResolver resolver) {
		return (request, response, ex) -> resolver.resolveException(request, response, null, ex);
	}

}
