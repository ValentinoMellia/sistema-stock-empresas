/**
 * Sends plain text mails, with time limits, retries and a circuit breaker in front of the server.
 *
 * <p>Depends only on "shared". {@link com.stockempresas.mail.Mailer} is all that the other modules see; today
 * "account" is the one that uses it.
 *
 * <p>It does not know who sends or why, so it cannot depend on a module of the business.
 */
package com.stockempresas.mail;
