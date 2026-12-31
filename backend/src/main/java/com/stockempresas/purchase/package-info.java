/**
 * Purchases between two companies: sending them, modifying them, answering them, putting them on hold, cancelling
 * them, dispatching them and seeing them from each side.
 *
 * <p>Depends on "account" for the companies and people, on "product" for what is sold and its stock, on
 * "shipment" for the goods once they leave, and on "shared".
 *
 * <p>No other module depends on it. "account" asks it for the open sales through its own interface, SellingGuard.
 */
package com.stockempresas.purchase;
