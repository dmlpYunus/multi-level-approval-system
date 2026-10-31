import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';

import { Role } from '../../api/models';
import { Auth, homeOf } from './auth.service';

/** Lets in only {@code role}; anyone else goes to their own home, a visitor to the login page. */
export function roleGuard(role: Role): CanActivateFn {
  return () => {
    const auth = inject(Auth), router = inject(Router);
    const user = auth.user();
    if (!user || !auth.token()) return router.parseUrl('/login');
    return user.role === role ? true : router.parseUrl(homeOf(user.role as Role));
  };
}

/** The bare root sends a logged-in user home and everyone else to the login page. */
export const homeRedirect: CanActivateFn = () => {
  const auth = inject(Auth), router = inject(Router);
  const user = auth.user();
  return router.parseUrl(user && auth.token() ? homeOf(user.role as Role) : '/login');
};
