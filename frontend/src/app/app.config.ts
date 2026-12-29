import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { registerLocaleData } from '@angular/common';
import localeEsAr from '@angular/common/locales/es-AR';
import {
  ApplicationConfig,
  ErrorHandler,
  LOCALE_ID,
  provideBrowserGlobalErrorListeners,
} from '@angular/core';
import {
  provideRouter,
  withComponentInputBinding,
  withInMemoryScrolling,
  withViewTransitions,
} from '@angular/router';
import { routes } from './app.routes';
import { SafeErrorHandler, logApiErrors } from './core/error-log';
import { pendingApi } from './core/pending-api';
import { leaveWhenExpired } from './core/session-expired';
import { skipNeedlessTransition } from './core/view-transition';

// Writes the numbers as here: 1.260.
registerLocaleData(localeEsAr);

export const appConfig: ApplicationConfig = {
  providers: [
    provideBrowserGlobalErrorListeners(),
    { provide: LOCALE_ID, useValue: 'es-AR' },
    { provide: ErrorHandler, useClass: SafeErrorHandler },
    provideHttpClient(withInterceptors([logApiErrors, leaveWhenExpired, ...pendingApi])),
    provideRouter(
      routes,
      withComponentInputBinding(),
      withInMemoryScrolling({ anchorScrolling: 'enabled', scrollPositionRestoration: 'enabled' }),
      withViewTransitions({
        skipInitialTransition: true,
        onViewTransitionCreated: skipNeedlessTransition,
      }),
    ),
  ],
};
