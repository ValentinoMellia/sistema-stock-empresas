package com.stockempresas.shared;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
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
class SecurityConfig {

	@Bean
	SecurityFilterChain securityFilterChain(HttpSecurity http, CsrfTokenRepository csrfTokens,
			@Qualifier("handlerExceptionResolver") HandlerExceptionResolver resolver) throws Exception {
		return http
			.authorizeHttpRequests(requests -> requests
				.requestMatchers(HttpMethod.POST, "/api/v1/session").permitAll()
				.anyRequest().authenticated())
			.csrf(csrf -> csrf.spa().csrfTokenRepository(csrfTokens))
			.exceptionHandling(errors -> errors
				.authenticationEntryPoint((request, response, ex) -> resolver.resolveException(request, response, null, ex))
				.accessDeniedHandler((request, response, ex) -> resolver.resolveException(request, response, null, ex)))
			// Saving the rejected request to replay it after sign in would create a session.
			.requestCache(AbstractHttpConfigurer::disable)
			.logout(AbstractHttpConfigurer::disable)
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
