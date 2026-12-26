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
		// Set from a boolean: Angus reads anything but "true" as off, without a word.
		String startTls = String.valueOf(properties.startTls());
		sender.getJavaMailProperties().setProperty("mail.smtp.starttls.enable", startTls);
		sender.getJavaMailProperties().setProperty("mail.smtp.starttls.required", startTls);
		return new ResilientMailer(new SmtpMailer(sender, properties.from()), properties);
	}

}
