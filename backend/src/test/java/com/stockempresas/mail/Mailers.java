package com.stockempresas.mail;

import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.mail.autoconfigure.MailSenderAutoConfiguration;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/** The mail module alone, with the values of application.properties and a server on this machine. */
final class Mailers {

	private Mailers() {
	}

	static ApplicationContextRunner against(int port) {
		return new ApplicationContextRunner().withInitializer(new ConfigDataApplicationContextInitializer())
			.withConfiguration(AutoConfigurations.of(MailSenderAutoConfiguration.class))
			.withUserConfiguration(MailConfig.class)
			.withPropertyValues("spring.mail.host=127.0.0.1", "spring.mail.port=" + port);
	}

}
