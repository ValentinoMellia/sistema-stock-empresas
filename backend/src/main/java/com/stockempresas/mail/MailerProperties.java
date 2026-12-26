package com.stockempresas.mail;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** The server, the credentials and the time limits are in spring.mail. */
@ConfigurationProperties("app.mail")
record MailerProperties(String from) {
}
