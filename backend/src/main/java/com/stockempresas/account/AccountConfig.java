package com.stockempresas.account;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;

@Configuration
@EnableConfigurationProperties({ LockoutProperties.class, PlatformAdminProperties.class })
class AccountConfig {

	/**
	 * Spring Security applies every Customizer of HttpSecurity before SecurityConfig, so the
	 * filter joins the chain without "shared" knowing this module. The filter is not a bean:
	 * Spring Boot would also register it outside the chain.
	 */
	@Bean
	Customizer<HttpSecurity> liveUser(AuthService auth,
			@Qualifier("handlerExceptionResolver") HandlerExceptionResolver resolver) {
		return http -> http.addFilterBefore(new LiveUserFilter(auth, resolver), AnonymousAuthenticationFilter.class);
	}

}
