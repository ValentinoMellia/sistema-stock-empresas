package com.stockempresas.account;

/** How a code reaches a person. Another way, such as SMS, is another implementation. */
interface CodeChannel {

	void send(String recipient, String code);

}
