package com.stockempresas.mail;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.mail.javamail.JavaMailSenderImpl;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(MailerProperties.class)
class MailConfig {

	@Bean
	Mailer mailer(JavaMailSenderImpl sender, MailerProperties properties) {
		// From a boolean: Angus reads anything but "true" as off, without a word. Only when it is on:
		// the standard spring.mail properties must not be turned off behind your back.
		if (properties.startTls()) {
			sender.getJavaMailProperties().setProperty("mail.smtp.starttls.enable", "true");
			sender.getJavaMailProperties().setProperty("mail.smtp.starttls.required", "true");
		}
		return new ResilientMailer(new SmtpMailer(sender, properties.from()), properties);
	}

}
