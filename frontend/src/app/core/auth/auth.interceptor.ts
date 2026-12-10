import { HttpErrorResponse, HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import { catchError, throwError } from 'rxjs';

import { Auth } from './auth.service';

/**
 * The calls that anyone may make. The server authenticates a token it is sent even there, and answers 401 to one that
 * has ended, so they are sent none: a stale token must not fail the login, or the configuration the app starts with.
 */
const OPEN_TO_ALL = ['/api/auth/login', '/api/config'];

/**
 * Sends the bearer token. A 401 ends the session if it answers a call that carried the token the person has now,
 * except on the calls that are open to everyone. A call that carried an earlier token is refused for that reason alone,
 * as when the server ended it once the password step succeeded, and says nothing of the session that came after. A 401
 * that says the one-time password has expired (ONE_TIME_PASSWORD_EXPIRED, at the password step) ends the session with
 * that reason, which the login page tells instead of a session that ended.
 */
export const authInterceptor: HttpInterceptorFn = (request, next) => {
  const auth = inject(Auth);
  const token = auth.token();
  const open = OPEN_TO_ALL.some(path => request.url.endsWith(path));
  const sent = token && !open ? request.clone({ setHeaders: { Authorization: `Bearer ${token}` } }) : request;
  return next(sent).pipe(
    catchError((error: unknown) => {
      if (error instanceof HttpErrorResponse && error.status === 401 && !open && token && auth.token() === token) {
        auth.logout(error.error?.reason === 'ONE_TIME_PASSWORD_EXPIRED' ? 'oneTimePasswordExpired' : 'expired');
      }
      return throwError(() => error);
    })
  );
};
