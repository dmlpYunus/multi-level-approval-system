import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { RequestTypes } from './request-types';

/** What the demo's two systems send. */
const TYPES = [
  { type: 'announcement', name: 'Toplu duyuru', system: 'Duyuru sistemi' },
  { type: 'price-change', name: 'Fiyat değişikliği', system: 'Online mağaza' }
];

describe('RequestTypes', () => {
  let backend: HttpTestingController;
  let types: RequestTypes;

  beforeEach(() => {
    localStorage.setItem('mlas.lang', 'tr');
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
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
});
