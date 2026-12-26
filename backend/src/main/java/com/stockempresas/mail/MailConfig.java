package com.stockempresas.mail;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mail.javamail.JavaMailSender;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(MailerProperties.class)
class MailConfig {

	@Bean
	Mailer mailer(JavaMailSender sender, MailerProperties properties) {
		return new ResilientMailer(new SmtpMailer(sender, properties.from()), properties);
	}

}
