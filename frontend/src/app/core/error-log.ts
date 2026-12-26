import { HttpErrorResponse, HttpInterceptorFn } from '@angular/common/http';
import { ErrorHandler } from '@angular/core';
import { tap } from 'rxjs';
import { apiErrorOf } from './api-error.model';

/**
 * Writes what is needed to look for a failure in the server, and nothing else: anyone can open the
 * console. What follows the "?" is left out because a search may carry an email or a CUIT.
 */
export const logApiErrors: HttpInterceptorFn = (request, next) =>
  next(request).pipe(
    tap({
      error: (error: unknown) => {
        const apiError = apiErrorOf(error);
        console.error('API error', {
          operation: `${request.method} ${request.url.split('?')[0]}`,
          code: apiError?.code,
          traceId: apiError?.traceId,
        });
      },
    }),
  );

/** httpResource hides the answer inside another error, as its cause. */
function carriesAnAnswer(error: unknown): boolean {
  return (
    error instanceof HttpErrorResponse || (error instanceof Error && carriesAnAnswer(error.cause))
  );
}

/** Angular would print the whole answer of a request that no screen handled. It was already logged. */
export class SafeErrorHandler extends ErrorHandler {
  override handleError(error: unknown): void {
    if (!carriesAnAnswer(error)) {
      super.handleError(error);
    }
  }
}
