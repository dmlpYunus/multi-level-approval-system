import { HttpErrorResponse, HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import { catchError, throwError } from 'rxjs';

import { Auth } from './auth.service';

/**
 * The calls that anyone may make. The server authenticates a token it is sent even there, and answers 401 to one that
 * has ended, so they are sent none: a stale token must not fail the login, or the configuration the app starts with.
 */
const OPEN_TO_ALL = ['/api/auth/login', '/api/config'];

/** Sends the bearer token; a 401 ends the session, except on the calls that are open to everyone. */
export const authInterceptor: HttpInterceptorFn = (request, next) => {
  const auth = inject(Auth);
  const token = auth.token();
  const open = OPEN_TO_ALL.some(path => request.url.endsWith(path));
  const sent = token && !open ? request.clone({ setHeaders: { Authorization: `Bearer ${token}` } }) : request;
  return next(sent).pipe(
    catchError((error: unknown) => {
      if (error instanceof HttpErrorResponse && error.status === 401 && !open) {
        auth.logout('expired');
      }
      return throwError(() => error);
    })
  );
};
