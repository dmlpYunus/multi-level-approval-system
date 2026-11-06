import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';

import { Role } from '../../api/models';
import { Auth, homeOf } from './auth.service';

/**
 * Lets in only {@code role}; anyone else goes to their own home, a visitor to the login page, and a person who still
 * has a step of the first login to take to that step, so that no other screen opens before it is taken. A visitor's
 * login page carries the page they asked for (a link from an e-mail, say), which the login goes on to.
 */
export function roleGuard(role: Role): CanActivateFn {
  return (_route, state) => {
    const auth = inject(Auth), router = inject(Router);
    const user = auth.user();
    if (!user || !auth.token()) return router.createUrlTree(['/login'], { queryParams: { next: state.url } });
    const setup = auth.setup();
    return user.role === role && !setup ? true : router.parseUrl(homeOf(user.role as Role, setup));
  };
}

/**
 * Lets in only a person who still has a step of the first login to take. A visitor goes to the login page, and everyone
 * else, who has nothing to set up, to their own home.
 */
export const setupGuard: CanActivateFn = () => {
  const auth = inject(Auth), router = inject(Router);
  const user = auth.user();
  if (!user || !auth.token()) return router.parseUrl('/login');
  return auth.setup() ? true : router.parseUrl(homeOf(user.role as Role));
};

/** The bare root sends a logged-in user home (to the steps of the first login, while any is left) and everyone else to the login page. */
export const homeRedirect: CanActivateFn = () => {
  const auth = inject(Auth), router = inject(Router);
  const user = auth.user();
  return router.parseUrl(user && auth.token() ? homeOf(user.role as Role, auth.setup()) : '/login');
};
