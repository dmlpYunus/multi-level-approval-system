import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { OrderView } from '../../api/models';
import { TraderStore } from './trader.store';

const order = (id: string): OrderView => ({
  id, traderId: 't', symbol: 'ASELS', side: 'BUY', quantity: 1, price: 1, amount: 1,
  status: 'PENDING_APPROVAL', createdAt: '2026-11-04T09:00:00Z', level: 1
});

describe('TraderStore', () => {
  let backend: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting(), TraderStore] });
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => TestBed.resetTestingModule());

  const settle = () => new Promise(resolve => setTimeout(resolve));

  it('shows the newest answer when an older load answers last', async () => {
    const store = TestBed.inject(TraderStore);
    await settle();
    const newer = store.load();
    await settle();
    const [older, latest] = backend.match('/api/orders');

    latest.flush([order('new')]);
    await newer;
    older.flush([order('old')]);
    await settle();

    expect(store.orders().map(o => o.id)).toEqual(['new']);
    expect(store.failed()).toBe(false);
  });

  it('does not let a failed older load mark the list failed', async () => {
    const store = TestBed.inject(TraderStore);
    await settle();
    const newer = store.load();
    await settle();
    const [older, latest] = backend.match('/api/orders');

    latest.flush([order('new')]);
    await newer;
    older.flush(null, { status: 500, statusText: 'x' });
    await settle();

    expect(store.failed()).toBe(false);
    expect(store.ready()).toBe(true);
  });
});
