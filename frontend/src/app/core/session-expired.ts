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
  const asker = session.user();
  return next(request).pipe(
    tap({
      error: (error: unknown) => {
        // Without a person it is only the first question. A late answer to who left does not count.
        const stillHere = asker !== null && asker === session.user();
        if (apiErrorOf(error)?.code === 'SESSION_REQUIRED' && stillHere) {
          session.expire();
          // Without what follows the #: the router still remembers the token of an invitation.
          const returnTo = router.url.split('#')[0];
          router.navigate(['/sign-in'], { queryParams: { returnTo } });
        }
      },
    }),
  );
};
