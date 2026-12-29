package com.stockempresas.mail;

/**
 * Sends plain text mails. It is the only thing other modules see of this one.
 *
 * <p>Call it outside of a transaction, after the commit: a slow mail server must not keep
 * rows locked, and a mail about something that was rolled back cannot be taken back.
 *
 * <p>If the mail cannot be sent it throws a BusinessException with MAIL_UNAVAILABLE, so whoever calls
 * must leave things in a state where the person can ask again.
 */
public interface Mailer {

	void send(String recipient, String subject, String text);

}
