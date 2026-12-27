import { HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import { Router } from '@angular/router';
import { tap } from 'rxjs';
import { apiErrorOf } from './api-error.model';
import { Session } from './session';

/** When the session ends in the middle of something, asks to sign in and then comes back. */
export const leaveWhenExpired: HttpInterceptorFn = (request, next) => {
  const session = inject(Session);
  const router = inject(Router);
  return next(request).pipe(
    tap({
      error: (error: unknown) => {
        // Without a user it is only the first question. It also ignores the second of two failures.
        if (apiErrorOf(error)?.code === 'SESSION_REQUIRED' && session.user()) {
          session.expire();
          router.navigate(['/sign-in'], { queryParams: { returnTo: router.url } });
        }
      },
    }),
  );
};
