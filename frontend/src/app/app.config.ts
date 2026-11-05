import { ApplicationConfig, inject, provideAppInitializer, provideBrowserGlobalErrorListeners } from '@angular/core';
import { provideHttpClient, withFetch, withInterceptors } from '@angular/common/http';
import { provideRouter, withComponentInputBinding } from '@angular/router';
import { providePrimeNG } from 'primeng/config';

import { routes } from './app.routes';
import { AppConfig } from './core/app-config';
import { authInterceptor } from './core/auth/auth.interceptor';
import { GPreset } from './theme/g-preset';

export const appConfig: ApplicationConfig = {
  providers: [
    provideBrowserGlobalErrorListeners(),
    provideRouter(routes, withComponentInputBinding()),
    provideHttpClient(withFetch(), withInterceptors([authInterceptor])),
    // how the installation runs is known before the first screen; a server that cannot say, or does not within a few
    // seconds, leaves it unknown, and the app starts
    provideAppInitializer(() => inject(AppConfig).load()),
    providePrimeNG({
      theme: { preset: GPreset, options: { darkModeSelector: false, cssLayer: { name: 'primeng' } } }
    })
  ]
};
