/**
 * Products, their stock, price and publication, the movements that explain each change of stock, and the
 * catalog that other companies see.
 *
 * <p>Depends on "account" and "shared". "shipment" takes stock through it and "network" reads its changes.
 *
 * <p>It cannot depend on "shipment" or "network": they depend on it.
 */
package com.stockempresas.product;
