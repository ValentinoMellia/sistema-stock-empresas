/**
 * Companies, people and their sessions: registration, sign in with its optional second step, invitations,
 * roles, and how one company sees another.
 *
 * <p>Depends on "mail" to send codes and invitations, and on "shared". The other modules ask here through
 * {@link com.stockempresas.account.CompanyDirectory}, {@link com.stockempresas.account.CompanyService},
 * {@link com.stockempresas.account.UserDirectory} and {@link com.stockempresas.account.SignedInUser}.
 *
 * <p>It cannot depend on "product", "shipment" or "network": they depend on it, and modules have no cycles.
 */
package com.stockempresas.account;
