package com.stockempresas.account;

import com.stockempresas.account.VerificationCodes.Purpose;

/** How a code reaches a person. Another way, such as SMS, is another implementation. */
interface CodeChannel {

	/** The purpose decides the text: each one says what its code is for. */
	void send(String recipient, Purpose purpose, String code);

}
