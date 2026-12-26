package com.stockempresas.mail;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;

import org.springframework.mail.MailParseException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;

/** A wrong address ends in {@link MailParseException}; a failure of the server, in any other MailException. */
class SmtpMailer implements Mailer {

	private final JavaMailSender sender;
	private final String from;

	SmtpMailer(JavaMailSender sender, String from) {
		this.sender = sender;
		this.from = from;
	}

	@Override
	public void send(String recipient, String subject, String text) {
		// The address parser accepts some line breaks, and a header ends at a line break.
		if (recipient.contains("\r") || recipient.contains("\n")) {
			throw new MailParseException("The recipient has a line break");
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
