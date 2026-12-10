import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { authInterceptor } from './auth.interceptor';
import { Auth } from './auth.service';

describe('authInterceptor', () => {
  let http: HttpClient;
  let backend: HttpTestingController;
  let auth: Auth;

  beforeEach(() => {
    sessionStorage.clear();
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(withInterceptors([authInterceptor])), provideHttpClientTesting()]
    });
    http = TestBed.inject(HttpClient);
    backend = TestBed.inject(HttpTestingController);
    auth = TestBed.inject(Auth);
    auth.token.set('t0ken');
    auth.user.set({ id: '1', username: 'trader', displayName: 'Deniz Yılmaz', role: 'TRADER', approvalLevel: null });
  });

  it('sends the bearer token', () => {
    http.get('/api/orders').subscribe();
    expect(backend.expectOne('/api/orders').request.headers.get('Authorization')).toBe('Bearer t0ken');
  });

  it('ends the session and goes to the login page on a 401', () => {
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    http.get('/api/orders').subscribe({ error: () => undefined });
    backend.expectOne('/api/orders').flush(null, { status: 401, statusText: 'Unauthorized' });

    expect(auth.user()).toBeNull();
    expect(navigate).toHaveBeenCalledWith(['/login'], { queryParams: { reason: 'expired' } });
  });

  it('remembers the page the session ended on, so that the login returns to it', () => {
    const router = TestBed.inject(Router);
    vi.spyOn(router, 'url', 'get').mockReturnValue('/approvals/r1?tab=votes');
    const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);
    http.get('/api/orders').subscribe({ error: () => undefined });
    backend.expectOne('/api/orders').flush(null, { status: 401, statusText: 'Unauthorized' });

    expect(navigate).toHaveBeenCalledWith(['/login'], { queryParams: { reason: 'expired', next: '/approvals/r1?tab=votes' } });
  });

  it('ends the session with its own reason when the one-time password has expired, and remembers no page to return to', () => {
    const router = TestBed.inject(Router);
    vi.spyOn(router, 'url', 'get').mockReturnValue('/setup');
    const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);
    http.post('/api/auth/password', {}).subscribe({ error: () => undefined });
    backend.expectOne('/api/auth/password').flush({ reason: 'ONE_TIME_PASSWORD_EXPIRED' }, { status: 401, statusText: 'Unauthorized' });

    expect(auth.token()).toBeNull();
    expect(navigate).toHaveBeenCalledWith(['/login'], { queryParams: { reason: 'oneTimePasswordExpired' } });
  });

  describe('a 401 for a call that was sent with an earlier token', () => {
    /** The password step answered: the new token is the person's, and the server has ended the one used before. */
    const stepTaken = () => auth.applyLogin({
      accessToken: 'n3w', tokenType: 'Bearer', expiresAt: '2026-11-05T10:00:00Z',
      user: { id: '1', username: 'trader', displayName: 'Deniz Yılmaz', role: 'TRADER', approvalLevel: null }
    });

    it('leaves the new session alone', () => {
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
      http.get('/api/orders').subscribe({ error: () => undefined });
      const late = backend.expectOne('/api/orders');
      expect(late.request.headers.get('Authorization')).toBe('Bearer t0ken');

      stepTaken();
      late.flush(null, { status: 401, statusText: 'Unauthorized' });

      expect(auth.token()).toBe('n3w');
      expect(auth.user()).not.toBeNull();
      expect(navigate).not.toHaveBeenCalled();
    });

    it('still ends the session when it is the new token that is refused', () => {
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
      stepTaken();

      http.get('/api/orders').subscribe({ error: () => undefined });
      const refused = backend.expectOne('/api/orders');
      expect(refused.request.headers.get('Authorization')).toBe('Bearer n3w');
      refused.flush(null, { status: 401, statusText: 'Unauthorized' });

      expect(auth.token()).toBeNull();
      expect(navigate).toHaveBeenCalledWith(['/login'], { queryParams: { reason: 'expired' } });
    });

    it('does not send someone who has logged out to the login page again', () => {
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
      http.get('/api/orders').subscribe({ error: () => undefined });
      const late = backend.expectOne('/api/orders');

      auth.logout();
      late.flush(null, { status: 401, statusText: 'Unauthorized' });

      expect(navigate).toHaveBeenCalledTimes(1);
      expect(navigate).toHaveBeenCalledWith(['/login'], {});
    });

    it('has no session to end when the call carried no token', () => {
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
      auth.token.set(null);
      http.get('/api/orders').subscribe({ error: () => undefined });
      const bare = backend.expectOne('/api/orders');
      expect(bare.request.headers.has('Authorization')).toBe(false);

      bare.flush(null, { status: 401, statusText: 'Unauthorized' });

      expect(navigate).not.toHaveBeenCalled();
    });

    it('ends the session once when several calls are refused together', () => {
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
      http.get('/api/orders').subscribe({ error: () => undefined });
      http.get('/api/approvals/pending').subscribe({ error: () => undefined });
      const [first, second] = backend.match(() => true);

      first.flush(null, { status: 401, statusText: 'Unauthorized' });
      second.flush(null, { status: 401, statusText: 'Unauthorized' });

      expect(navigate).toHaveBeenCalledTimes(1);
    });
  });

  it('sends no token to the calls that anyone may make, which refuse one that has ended', () => {
    http.post('/api/auth/login', {}).subscribe();
    http.get('/api/config').subscribe();

    expect(backend.expectOne('/api/auth/login').request.headers.has('Authorization')).toBe(false);
    expect(backend.expectOne('/api/config').request.headers.has('Authorization')).toBe(false);
  });

  it('leaves a failed login alone', () => {
    http.post('/api/auth/login', {}).subscribe({ error: () => undefined });
    backend.expectOne('/api/auth/login').flush(null, { status: 401, statusText: 'Unauthorized' });

    expect(auth.user()).not.toBeNull();
  });

  it('leaves a failed configuration alone', () => {
    http.get('/api/config').subscribe({ error: () => undefined });
    backend.expectOne('/api/config').flush(null, { status: 401, statusText: 'Unauthorized' });

    expect(auth.user()).not.toBeNull();
  });
});
