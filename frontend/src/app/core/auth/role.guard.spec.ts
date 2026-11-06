import { provideHttpClient } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { ActivatedRouteSnapshot, CanActivateFn, RouterStateSnapshot, UrlTree, provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { Auth } from './auth.service';
import { homeRedirect, roleGuard, setupGuard } from './role.guard';

describe('the guards', () => {
  let auth: Auth;

  beforeEach(() => {
    sessionStorage.clear();
    TestBed.configureTestingModule({ providers: [provideRouter([]), provideHttpClient()] });
    auth = TestBed.inject(Auth);
  });

  afterEach(() => {
    TestBed.resetTestingModule();
    sessionStorage.clear();
  });

  function logIn(role: 'TRADER' | 'ADMIN', setup: 'PASSWORD' | 'CODE' | null = null): void {
    auth.token.set('t0ken');
    auth.user.set({ id: 'u1', username: 'ece', displayName: 'Ece Kara', role, approvalLevel: null });
    auth.setup.set(setup);
  }

  /** Where the guard sends the caller, or true when it lets them in. */
  function ruling(guard: CanActivateFn, url = '/some/page'): boolean | string {
    const result = TestBed.runInInjectionContext(() => guard({} as ActivatedRouteSnapshot, { url } as RouterStateSnapshot));
    return result instanceof UrlTree ? result.toString() : (result as boolean);
  }

  describe('roleGuard', () => {
    it('sends someone logged out to the login with the page they asked for, so that a link from an e-mail opens its request after the login', () => {
      expect(ruling(roleGuard('APPROVER'), '/approvals/3f2a?from=mail')).toBe('/login?next=%2Fapprovals%2F3f2a%3Ffrom%3Dmail');
      expect(ruling(roleGuard('ADMIN'), '/admin/audit')).toBe('/login?next=%2Fadmin%2Faudit');
    });

    it('sends a session without its token to the login with the page asked for, whoever it was', () => {
      logIn('ADMIN');
      auth.token.set(null);

      expect(ruling(roleGuard('ADMIN'), '/admin/users')).toBe('/login?next=%2Fadmin%2Fusers');
    });

    it('lets in the role it is for', () => {
      logIn('ADMIN');

      expect(ruling(roleGuard('ADMIN'))).toBe(true);
    });

    it('sends any other role to its own home', () => {
      logIn('TRADER');

      expect(ruling(roleGuard('ADMIN'))).toBe('/orders');
    });

    it('sends someone with a step of the first login to take to the setup, so that no other screen opens', () => {
      logIn('ADMIN', 'CODE');

      expect(ruling(roleGuard('ADMIN'))).toBe('/setup');
      expect(ruling(roleGuard('TRADER'))).toBe('/setup');
    });
  });

  describe('setupGuard', () => {
    it('sends a visitor to the login page', () => {
      expect(ruling(setupGuard)).toBe('/login');
    });

    it('lets in someone who has a step of the first login to take, whichever it is', () => {
      logIn('TRADER', 'PASSWORD');
      expect(ruling(setupGuard)).toBe(true);

      logIn('ADMIN', 'CODE');
      expect(ruling(setupGuard)).toBe(true);
    });

    it('sends everyone else to their own home', () => {
      logIn('TRADER');
      expect(ruling(setupGuard)).toBe('/orders');

      logIn('ADMIN');
      expect(ruling(setupGuard)).toBe('/admin');
    });

    it('sends a session without its token to the login page, whatever step it still holds', () => {
      logIn('ADMIN', 'CODE');
      auth.token.set(null);

      expect(ruling(setupGuard)).toBe('/login');
    });
  });

  describe('homeRedirect', () => {
    it('sends a visitor to the login page', () => {
      expect(ruling(homeRedirect)).toBe('/login');
    });

    it('sends a person home', () => {
      logIn('ADMIN');

      expect(ruling(homeRedirect)).toBe('/admin');
    });

    it('sends someone with a step of the first login to take to the setup', () => {
      logIn('TRADER', 'PASSWORD');

      expect(ruling(homeRedirect)).toBe('/setup');
    });
  });
});
