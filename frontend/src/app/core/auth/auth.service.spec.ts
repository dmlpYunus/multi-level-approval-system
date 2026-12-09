import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { LoginResponse, UserProfile } from '../../api/models';
import { QueueCount } from '../queue-count';
import { Auth, homeOf } from './auth.service';

const USER: UserProfile = { id: 'u1', username: 'ece', displayName: 'Ece Kara', role: 'APPROVER', approvalLevel: 3 };

/** What a login answers, and what each step of the first login does. */
function answer(fields: Partial<LoginResponse> = {}): LoginResponse {
  return { accessToken: 't0ken', tokenType: 'Bearer', expiresAt: '2026-11-05T10:00:00Z', user: USER, ...fields };
}

describe('homeOf', () => {
  it('sends each role to its own page', () => {
    expect(homeOf('TRADER')).toBe('/orders');
    expect(homeOf('REQUESTER')).toBe('/my-requests');
    expect(homeOf('APPROVER')).toBe('/approvals');
    expect(homeOf('ADMIN')).toBe('/admin');
  });

  it('sends anyone who has a step of the first login to take to the setup, whatever their role', () => {
    expect(homeOf('TRADER', 'PASSWORD')).toBe('/setup');
    expect(homeOf('ADMIN', 'CODE')).toBe('/setup');
    expect(homeOf('ADMIN', null)).toBe('/admin');
  });
});

describe('Auth', () => {
  let auth: Auth;
  let backend: HttpTestingController;

  beforeEach(() => {
    sessionStorage.clear();
    TestBed.configureTestingModule({ providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()] });
    auth = TestBed.inject(Auth);
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    TestBed.resetTestingModule();
    sessionStorage.clear();
  });

  /** The service as a reloaded page finds it: nothing but the session storage to go on. */
  function reloaded(): Auth {
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({ providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()] });
    return TestBed.inject(Auth);
  }

  it('has no step to take before anyone has logged in', () => {
    expect(auth.setup()).toBeNull();
  });

  it('takes in the token, the person and the step still to take from what a login answers', () => {
    auth.applyLogin(answer({ setup: 'PASSWORD' }));

    expect(auth.token()).toBe('t0ken');
    expect(auth.user()).toEqual(USER);
    expect(auth.setup()).toBe('PASSWORD');
    expect(auth.loggedIn()).toBe(true);
  });

  it('takes in who the server says the person is now, and keeps it for a reload', async () => {
    auth.applyLogin(answer());

    const done = auth.refresh();
    backend.expectOne('/api/auth/me').flush({ ...USER, displayName: 'Ece Karaca', approvalLevel: 5 });
    await done;

    expect(auth.user()).toMatchObject({ displayName: 'Ece Karaca', approvalLevel: 5 });
    expect(reloaded().user()).toMatchObject({ displayName: 'Ece Karaca', approvalLevel: 5 });
  });

  it('drops an answer about the person that came after they logged out', async () => {
    auth.applyLogin(answer());
    vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

    const done = auth.refresh();
    auth.logout();
    backend.expectOne('/api/auth/me').flush(USER);
    await done;

    expect(auth.user()).toBeNull();
    expect(sessionStorage.getItem('mlas.user')).toBeNull();
  });

  it('asks for nothing while nobody is logged in', async () => {
    await auth.refresh();
    backend.expectNone('/api/auth/me');
  });

  it('leaves what it knows as it is when the server cannot answer', async () => {
    auth.applyLogin(answer());
    const done = auth.refresh();
    backend.expectOne('/api/auth/me').flush(null, { status: 503, statusText: 'Unavailable' });
    await done;
    expect(auth.user()).toEqual(USER);
  });

  it('keeps the step in the session storage with the token, so that a reload goes on with it', () => {
    auth.applyLogin(answer({ setup: 'CODE' }));

    const after = reloaded();

    expect(after.setup()).toBe('CODE');
    expect(after.token()).toBe('t0ken');
  });

  it('has no step to take once an answer names none', () => {
    auth.applyLogin(answer({ setup: 'CODE' }));
    auth.applyLogin(answer({ accessToken: 'full' }));

    expect(auth.setup()).toBeNull();
    expect(auth.token()).toBe('full');
    expect(reloaded().setup()).toBeNull();
  });

  it('logs in with what the server answers, the step to take included', async () => {
    const done = auth.login('ece', 'one-time-password');
    backend.expectOne('/api/auth/login').flush(answer({ setup: 'PASSWORD' }));

    expect(await done).toEqual(USER);
    expect(auth.setup()).toBe('PASSWORD');
    expect(auth.token()).toBe('t0ken');
  });

  it('forgets the step with the rest when logging out', () => {
    vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    auth.applyLogin(answer({ setup: 'CODE' }));

    auth.logout();

    expect(auth.setup()).toBeNull();
    expect(auth.token()).toBeNull();
    expect(reloaded().setup()).toBeNull();
  });

  it('clears the queue count when logging out, so the next approver on the tab does not see it', () => {
    vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    const queue = TestBed.inject(QueueCount);
    queue.count.set(7);

    auth.logout();

    expect(queue.count()).toBeNull();
  });
});
