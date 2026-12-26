import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { ApplicationConfig, ErrorHandler, provideBrowserGlobalErrorListeners } from '@angular/core';
import { provideRouter, withComponentInputBinding } from '@angular/router';
import { routes } from './app.routes';
import { SafeErrorHandler, logApiErrors } from './core/error-log';

export const appConfig: ApplicationConfig = {
  providers: [
    provideBrowserGlobalErrorListeners(),
    { provide: ErrorHandler, useClass: SafeErrorHandler },
    provideHttpClient(withInterceptors([logApiErrors])),
    provideRouter(routes, withComponentInputBinding()),
  ],
};
