package com.stockempresas.account;

import org.springframework.stereotype.Component;

import com.stockempresas.account.VerificationCodes.Purpose;
import com.stockempresas.mail.Mailer;

/** Fixed texts: with the name of the company or the person, anyone could use them to write to others. */
@Component
class MailCodeChannel implements CodeChannel {

	private final Mailer mailer;

	MailCodeChannel(Mailer mailer) {
		this.mailer = mailer;
	}

	@Override
	public void send(String recipient, Purpose purpose, String code) {
		if (purpose == Purpose.RESET_PASSWORD) {
			mailer.send(recipient, "Elegí tu contraseña nueva", """
					Tu código para elegir una contraseña nueva es: %s
					Vence en 5 minutos. Si no lo pediste, no hagas nada: tu contraseña sigue siendo la misma.
					""".formatted(code));
			return;
		}
		mailer.send(recipient, "Tu código de verificación", """
				Tu código es: %s
				Vence en 5 minutos. Si no lo pediste, no se lo pases a nadie.
				""".formatted(code));
	}

}
