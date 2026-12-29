package com.stockempresas.account;

import org.springframework.stereotype.Component;

import com.stockempresas.mail.Mailer;

/** Fixed texts: with the name of the company or the person, anyone could use them to write to others. */
@Component
class MailCodeChannel implements CodeChannel {

	private final Mailer mailer;

	MailCodeChannel(Mailer mailer) {
		this.mailer = mailer;
	}

	@Override
	public void send(String recipient, String code) {
		mailer.send(recipient, "Tu código de verificación", """
				Tu código es: %s
				Vence en 5 minutos. Si no lo pediste, no hace falta que hagas nada.
				""".formatted(code));
	}

}
