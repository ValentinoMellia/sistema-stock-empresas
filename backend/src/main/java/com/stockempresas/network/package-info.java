/**
 * The network of a company that sells: whom it invites, who accepted, and the notices of price and catalog
 * changes that its members see.
 *
 * <p>Depends on "account" for the companies, on "product" for the changes of the catalog, and on "shared".
 *
 * <p>No module can depend on it: it is the end of the chain, and ArchitectureTest checks it.
 */
package com.stockempresas.network;
