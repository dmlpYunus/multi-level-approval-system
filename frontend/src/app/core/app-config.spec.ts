import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { AppConfig } from './app-config';

describe('AppConfig', () => {
  let backend: HttpTestingController;
  let config: AppConfig;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    backend = TestBed.inject(HttpTestingController);
    config = TestBed.inject(AppConfig);
  });

  afterEach(() => TestBed.resetTestingModule());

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
    backend.expectOne('/api/config').flush(null, { status: 500, statusText: 'Internal Server Error' });

    await expect(loaded).resolves.toBeUndefined();
    expect(config.demo()).toBeNull();
  });
});
