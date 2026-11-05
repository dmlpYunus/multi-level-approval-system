import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { LoginResponse } from '../api/models';
import { AppConfig } from './app-config';
import { Auth } from './auth/auth.service';

const LOGIN: LoginResponse = {
  accessToken: 't0ken', tokenType: 'Bearer', expiresAt: '2026-11-05T10:00:00Z',
  user: { id: 'u1', username: 'trader', displayName: 'Deniz Yılmaz', role: 'TRADER', approvalLevel: null }
};
const FAILED = { status: 500, statusText: 'Internal Server Error' };

describe('AppConfig', () => {
  let backend: HttpTestingController;
  let config: AppConfig;

  beforeEach(() => {
    sessionStorage.clear();
    TestBed.configureTestingModule({ providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()] });
    backend = TestBed.inject(HttpTestingController);
    config = TestBed.inject(AppConfig);
  });

  afterEach(() => {
    TestBed.resetTestingModule();
    vi.useRealTimers();
    sessionStorage.clear();
  });

  it('does not know whether it is the demo until the server has said', () => {
    expect(config.demo()).toBeNull();
  });

  it('knows that the demo data is on once the server says so', async () => {
    const loaded = config.load();
    backend.expectOne('/api/config').flush({ demo: true });
    await loaded;

    expect(config.demo()).toBe(true);
  });

  it('knows that it is not the demo when the server says so', async () => {
    const loaded = config.load();
    backend.expectOne('/api/config').flush({ demo: false });
    await loaded;

    expect(config.demo()).toBe(false);
  });

  it('stays unknown, and fails nothing, when the server cannot say', async () => {
    const loaded = config.load();
    backend.expectOne('/api/config').flush(null, FAILED);

    await expect(loaded).resolves.toBeUndefined();
    expect(config.demo()).toBeNull();
  });

  it('gives up on a server that does not answer, so that the app still starts', async () => {
    vi.useFakeTimers();
    let started = false;
    void config.load().then(() => (started = true));
    const asked = backend.expectOne('/api/config');

    await vi.advanceTimersByTimeAsync(4_999);
    expect(started).toBe(false);
    await vi.advanceTimersByTimeAsync(1);

    expect(started).toBe(true);
    expect(asked.cancelled).toBe(true);
    expect(config.demo()).toBeNull();
  });

  describe('after a login', () => {
    let auth: Auth;

    beforeEach(() => {
      auth = TestBed.inject(Auth);
    });

    async function logIn(): Promise<void> {
      const done = auth.login('trader', 'demo');
      backend.expectOne('/api/auth/login').flush(LOGIN);
      await done;
    }

    it('asks once more when the start could not find out, so that the demo hints are not lost for the session', async () => {
      vi.useFakeTimers();
      void config.load();
      const first = backend.expectOne('/api/config');
      await vi.advanceTimersByTimeAsync(5_000);
      expect(first.cancelled).toBe(true);
      expect(config.demo()).toBeNull();

      await logIn();
      backend.expectOne('/api/config').flush({ demo: true });

      await vi.waitFor(() => expect(config.demo()).toBe(true));
    });

    it('does not ask again when the start found out', async () => {
      const loaded = config.load();
      backend.expectOne('/api/config').flush({ demo: false });
      await loaded;

      await logIn();

      backend.expectNone('/api/config');
    });

    it('asks once for each login, and not over and over when the server still cannot say', async () => {
      vi.useFakeTimers();
      vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
      const loaded = config.load();
      backend.expectOne('/api/config').flush(null, FAILED);
      await loaded;

      await logIn();
      backend.expectOne('/api/config').flush(null, FAILED);
      await vi.advanceTimersByTimeAsync(120_000);
      backend.expectNone('/api/config');

      auth.logout();
      await logIn();
      backend.expectOne('/api/config').flush({ demo: true });
      await vi.waitFor(() => expect(config.demo()).toBe(true));
    });
  });
});
