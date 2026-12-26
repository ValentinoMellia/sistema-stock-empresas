package com.stockempresas.mail;

import java.util.regex.Pattern;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;

import org.springframework.mail.MailParseException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;

/** A wrong address ends in {@link MailParseException}; a failure of the server, in any other MailException. */
class SmtpMailer implements Mailer {

	/**
	 * Visible ASCII without , : ; < > ( ) " \ so that one recipient is one person. Angus keeps a single
	 * byte of each other character, and the address parser takes lists, groups, names and comments.
	 */
	private static final Pattern PLAIN_ADDRESS = Pattern.compile("[\\x21-\\x7E&&[^,:;<>()\"\\\\]]{1,254}");

	private final JavaMailSender sender;
	private final String from;

	SmtpMailer(JavaMailSender sender, String from) {
		this.sender = sender;
		this.from = validSender(from);
	}

	// At startup: a wrong MAIL_FROM would otherwise fail every mail. The value stays out of the error.
	private static String validSender(String from) {
		String problem = "MAIL_FROM is not a valid mail address";
		if (!PLAIN_ADDRESS.matcher(from).matches()) {
			throw new IllegalStateException(problem);
		}
		try {
			new InternetAddress(from).validate();
			return from;
		}
		catch (AddressException ex) {
			throw new IllegalStateException(problem);
		}
	}

	@Override
	public void send(String recipient, String subject, String text) {
		if (recipient == null || !PLAIN_ADDRESS.matcher(recipient).matches()) {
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
