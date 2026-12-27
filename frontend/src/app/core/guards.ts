import { inject } from '@angular/core';
import { CanActivateFn, RedirectCommand, Router } from '@angular/router';
import { Role, Session } from './session';

/** Where a person starts after signing in. */
export const HOME = '/home';

/** The guards only avoid showing a useless screen. Who protects the data is always the server. */
export const signedInOnly: CanActivateFn = async (_route, state) => {
  const session = inject(Session);
  const router = inject(Router);
  await session.whenKnown();
  return (
    session.user() !== null ||
    router.createUrlTree(['/sign-in'], { queryParams: { returnTo: state.url } })
  );
};

export const guestOnly: CanActivateFn = async () => {
  const session = inject(Session);
  const router = inject(Router);
  await session.whenKnown();
  return session.user() === null || router.parseUrl(HOME);
};

/** Goes under a route that already has signedInOnly. The address stays as the person wrote it. */
export const allowOnly =
  (...roles: Role[]): CanActivateFn =>
  () => {
    const user = inject(Session).user();
    return (
      (user !== null && roles.includes(user.role)) ||
      new RedirectCommand(inject(Router).parseUrl('/not-allowed'), { skipLocationChange: true })
    );
  };
