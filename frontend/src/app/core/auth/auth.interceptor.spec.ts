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
