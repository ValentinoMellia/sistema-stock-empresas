/**
 * Who did what: one list with the history of the shipments, the purchases, the stock movements and the price
 * changes of a company. It only reads.
 *
 * <p>Depends on "account" for who asks, and on "shared". Its query reads the tables of other modules: it is the
 * only way to sort and page the four histories together. If one of them changes, its test fails.
 *
 * <p>No module can depend on it, and ArchitectureTest checks it.
 */
package com.stockempresas.activity;
