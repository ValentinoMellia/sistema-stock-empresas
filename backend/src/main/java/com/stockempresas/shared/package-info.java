/**
 * What every module uses: the only error format, permissions and CSRF, limits of requests, pages, the
 * idempotency key, checks of texts and the documentation of the API.
 *
 * <p>It depends on no module.
 *
 * <p>It cannot depend on any of them, so that all of them can depend on it. ArchitectureTest checks it.
 */
package com.stockempresas.shared;
