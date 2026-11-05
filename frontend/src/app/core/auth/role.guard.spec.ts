import { provideHttpClient } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { ActivatedRouteSnapshot, CanActivateFn, RouterStateSnapshot, UrlTree, provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { Auth } from './auth.service';
import { homeRedirect, roleGuard } from './role.guard';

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
  function ruling(guard: CanActivateFn): boolean | string {
    const result = TestBed.runInInjectionContext(() => guard({} as ActivatedRouteSnapshot, {} as RouterStateSnapshot));
    return result instanceof UrlTree ? result.toString() : (result as boolean);
  }

  describe('roleGuard', () => {
    it('sends a visitor to the login page', () => {
      expect(ruling(roleGuard('ADMIN'))).toBe('/login');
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
