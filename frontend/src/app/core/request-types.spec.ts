import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { I18n } from './i18n/i18n.service';
import { Live } from './live.service';
import { liveStub, quiet } from '../ui/page.testing';
import { RequestTypes, nameIn } from './request-types';

/** What the demo's two systems send. */
const TYPES = [
  { type: 'announcement', nameTr: 'Toplu duyuru', nameEn: 'Mass announcement', system: 'Duyuru sistemi' },
  { type: 'price-change', nameTr: 'Fiyat değişikliği', nameEn: 'Price change', system: 'Online mağaza' }
];

describe('RequestTypes', () => {
  let backend: HttpTestingController;
  let types: RequestTypes;
  let live: ReturnType<typeof liveStub>;

  beforeEach(() => {
    localStorage.setItem('mlas.lang', 'tr');
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), { provide: Live, useValue: live = liveStub() }] });
    backend = TestBed.inject(HttpTestingController);
    types = TestBed.inject(RequestTypes);
  });

  afterEach(() => TestBed.resetTestingModule());

  it('names an order itself and any other kind as its system does', async () => {
    expect(types.kind('trade-order')).toBe('Emir');

    const loaded = types.ensure(['price-change']);
    backend.expectOne('/api/request-types').flush(TYPES);
    await loaded;

    expect(types.kind('price-change')).toBe('Fiyat değişikliği');
    expect(types.system('price-change')).toBe('Online mağaza');
    expect(types.kind('expense-claim')).toBe('expense-claim');
    expect(types.system('expense-claim')).toBeNull();
  });

  it('asks for the list only when a type that is not an order is unknown', async () => {
    void types.ensure(['trade-order']);
    backend.expectNone('/api/request-types');

    const loaded = types.ensure(['trade-order', 'price-change']);
    backend.expectOne('/api/request-types').flush(TYPES);
    await loaded;

    void types.ensure(['price-change', 'trade-order']);
    backend.expectNone('/api/request-types');
  });

  it('asks once while calls overlap', async () => {
    const first = types.ensure(['price-change']);
    const second = types.ensure(['announcement']);

    backend.expectOne('/api/request-types').flush(TYPES);
    await Promise.all([first, second]);

    expect(types.kind('announcement')).toBe('Toplu duyuru');
  });

  it('leaves the names unknown when the list cannot be loaded, and asks again with the next call', async () => {
    const failed = types.ensure(['price-change']);
    backend.expectOne('/api/request-types').flush(null, { status: 500, statusText: 'Internal Server Error' });
    await failed;

    expect(types.kind('price-change')).toBe('price-change');

    const again = types.ensure(['price-change']);
    backend.expectOne('/api/request-types').flush(TYPES);
    await again;

    expect(types.kind('price-change')).toBe('Fiyat değişikliği');
  });

  it('names a type in the language of the screen, and renames it when the language changes, with no new fetch', async () => {
    const loaded = types.ensure(['announcement']);
    backend.expectOne('/api/request-types').flush(TYPES);
    await loaded;
    const i18n = TestBed.inject(I18n);

    i18n.setLang('en');
    expect(types.kind('announcement')).toBe('Mass announcement');
    i18n.setLang('tr');
    expect(types.kind('announcement')).toBe('Toplu duyuru');
    backend.expectNone('/api/request-types');
  });

  it('reloads the list on refresh, so that a name an admin changed shows at once, and keeps the names it has when that fails', async () => {
    const loaded = types.ensure(['price-change']);
    backend.expectOne('/api/request-types').flush(TYPES);
    await loaded;

    const refreshed = types.refresh();
    backend.expectOne('/api/request-types').flush([{ ...TYPES[1], nameTr: 'Fiyat güncellemesi' }]);
    await refreshed;
    expect(types.kind('price-change')).toBe('Fiyat güncellemesi');

    const failed = types.refresh();
    backend.expectOne('/api/request-types').flush(null, { status: 500, statusText: 'Internal Server Error' });
    await failed;
    expect(types.kind('price-change')).toBe('Fiyat güncellemesi');
  });

  it('reads the list again when the live stream says the names may have changed, and on no other message', async () => {
    const loaded = types.ensure(['price-change']);
    backend.expectOne('/api/request-types').flush(TYPES);
    await loaded;

    (['users', 'systems', 'policies'] as const).forEach(kind => live.send({ kind }));
    await quiet();
    backend.expectNone('/api/request-types');

    live.send({ kind: 'types' });
    await quiet();
    backend.expectOne('/api/request-types').flush([{ ...TYPES[1], nameTr: 'Fiyat güncellemesi' }]);
    await Promise.resolve();

    expect(types.kind('price-change')).toBe('Fiyat güncellemesi');
  });

  it('asks for nothing over time, whether the stream is up or down, as there is no timer of its own to keep asking after a sign-out', async () => {
    const loaded = types.ensure(['price-change']);
    backend.expectOne('/api/request-types').flush(TYPES);
    await loaded;
    live.connected.set(false);
    vi.useFakeTimers();
    try {
      await vi.advanceTimersByTimeAsync(60_000);
    } finally {
      vi.useRealTimers();
    }

    backend.expectNone('/api/request-types');
  });

  it('shows the answer of the latest fetch when an older one answers after it', async () => {
    const loaded = types.ensure(['price-change']);
    backend.expectOne('/api/request-types').flush(TYPES);
    await loaded;

    const older = types.refresh();
    const [olderCall] = backend.match('/api/request-types');
    const newer = types.refresh();
    const [newerCall] = backend.match('/api/request-types');
    newerCall.flush([{ ...TYPES[1], nameTr: 'Yeni ad' }]);
    await newer;
    olderCall.flush(TYPES);
    await older;

    expect(types.kind('price-change')).toBe('Yeni ad');
  });

  it('asks for nothing on a message while no screen has asked for a name yet', async () => {
    live.send({ kind: 'types' });
    await quiet();

    backend.expectNone('/api/request-types');
  });

  it('reads the list again when the stream reconnects, so a rename missed while it was down shows', async () => {
    const loaded = types.ensure(['price-change']);
    backend.expectOne('/api/request-types').flush(TYPES);
    await loaded;
    expect(types.kind('price-change')).toBe('Fiyat değişikliği');

    // renamed while the stream was down: no `types` message came; the reconnection says anything may have changed
    live.send({ kind: 'resync' });
    await quiet();
    backend.expectOne('/api/request-types').flush([{ ...TYPES[1], nameTr: 'Fiyat güncellemesi' }]);
    await Promise.resolve();

    expect(types.kind('price-change')).toBe('Fiyat güncellemesi');
  });

  it('asks for nothing on a reconnection while no screen has asked for a name, as when signed out', async () => {
    live.send({ kind: 'resync' });
    await quiet();

    backend.expectNone('/api/request-types');
  });

  it('shows the name a type has when it has one language only', async () => {
    const loaded = types.ensure(['only-tr', 'only-en']);
    backend.expectOne('/api/request-types').flush([
      { type: 'only-tr', nameTr: 'Yalnız Türkçe', nameEn: null, system: 'A' },
      { type: 'only-en', nameTr: null, nameEn: 'English only', system: 'B' }
    ]);
    await loaded;
    const i18n = TestBed.inject(I18n);

    i18n.setLang('en');
    expect(types.kind('only-tr')).toBe('Yalnız Türkçe');
    expect(types.kind('only-en')).toBe('English only');
    i18n.setLang('tr');
    expect(types.kind('only-tr')).toBe('Yalnız Türkçe');
    expect(types.kind('only-en')).toBe('English only');
  });
});

describe('nameIn', () => {
  it('takes the name of the language, else the other one', () => {
    expect(nameIn('tr', 'Fiyat değişikliği', 'Price change')).toBe('Fiyat değişikliği');
    expect(nameIn('en', 'Fiyat değişikliği', 'Price change')).toBe('Price change');
    expect(nameIn('tr', 'Fiyat değişikliği', null)).toBe('Fiyat değişikliği');
    expect(nameIn('en', 'Fiyat değişikliği', null)).toBe('Fiyat değişikliği');
    expect(nameIn('tr', null, 'Price change')).toBe('Price change');
    expect(nameIn('en', undefined, 'Price change')).toBe('Price change');
  });

  it('is null when neither name is there', () => {
    expect(nameIn('tr', null, null)).toBeNull();
    expect(nameIn('en', undefined, undefined)).toBeNull();
  });
});
