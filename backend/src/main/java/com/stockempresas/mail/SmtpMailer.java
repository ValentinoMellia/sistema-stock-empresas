package com.stockempresas.mail;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;

import org.springframework.mail.MailParseException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;

import com.stockempresas.shared.PlainEmail;

/** A wrong address ends in {@link MailParseException}; a failure of the server, in any other MailException. */
class SmtpMailer implements Mailer {

	private final JavaMailSender sender;
	private final String from;

	SmtpMailer(JavaMailSender sender, String from) {
		this.sender = sender;
		this.from = validSender(from);
	}

	// At startup: a wrong MAIL_FROM would otherwise fail every mail. The value stays out of the error.
	private static String validSender(String from) {
		if (!PlainEmail.Rule.accepts(from)) {
			throw new IllegalStateException("MAIL_FROM is not a valid mail address");
		}
		return from;
	}

	@Override
	public void send(String recipient, String subject, String text) {
		if (!PlainEmail.Rule.isPlain(recipient)) {
			throw new MailParseException("The recipient is not a plain address");
		}
		MimeMessage message = sender.createMimeMessage();
		try {
			MimeMessageHelper helper = new MimeMessageHelper(message, false, "UTF-8");
			// Rejects an address without a domain before talking to the server.
			helper.setValidateAddresses(true);
			helper.setFrom(from);
			helper.setTo(recipient);
			helper.setSubject(subject);
			helper.setText(text, false);
		}
		catch (MessagingException ex) {
			throw new MailParseException(ex);
		}
		sender.send(message);
	}

}
