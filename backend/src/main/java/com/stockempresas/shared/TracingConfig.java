package com.stockempresas.shared;

import io.micrometer.common.KeyValue;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.server.observation.DefaultServerRequestObservationConvention;
import org.springframework.http.server.observation.ServerRequestObservationContext;
import org.springframework.http.server.observation.ServerRequestObservationConvention;

/** What the traces keep. Where they are sent is in application-observability.properties. */
@Configuration(proxyBeanMethods = false)
class TracingConfig {

	/**
	 * The address of each trace is the one of the operation, such as /api/v1/shipments/{id}. Spring would keep
	 * the one that was asked, and whoever asks writes it: it could carry the name or the CUIT of somebody.
	 */
	@Bean
	ServerRequestObservationConvention templateAddresses() {
		return new DefaultServerRequestObservationConvention() {
			@Override
			protected KeyValue httpUrl(ServerRequestObservationContext context) {
				return KeyValue.of("http.url", uri(context).getValue());
			}
		};
	}

}
