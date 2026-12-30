/**
 * Companies, people and their sessions: registration, sign in with its optional second step, a forgotten
 * password, invitations, roles, what the own company does, how one company sees another, and what the platform does with all of them.
 *
 * <p>Depends on "mail" to send codes and invitations, and on "shared". The other modules ask here through
 * {@link com.stockempresas.account.CompanyDirectory}, {@link com.stockempresas.account.CompanyService},
 * {@link com.stockempresas.account.UserDirectory} and {@link com.stockempresas.account.SignedInUser}.
 *
 * <p>It cannot depend on "product", "shipment", "purchase" or "network": they depend on it, and modules have no
 * cycles. What it needs to know of the purchases it asks through {@link com.stockempresas.account.SellingGuard}, which
 * "purchase" implements.
 */
package com.stockempresas.account;
