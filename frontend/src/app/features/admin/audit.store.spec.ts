import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { AuditEntryView, ChainCheck, OrderView } from '../../api/models';
import { AuditStore } from './audit.store';
import { Body } from '../../ui/page.testing';

function entry(seq: number, subject: AuditEntryView['subject'], title: string): AuditEntryView {
  return {
    seq, occurredAt: '2026-11-04T09:00:00Z', recordedAt: '2026-11-04T09:00:00Z', action: 'SUBMITTED', requestId: 'r' + seq,
    subject, actorId: 'u1', level: 3, requiredApprovals: 2, eligibleApprovers: 3, deadline: '2026-11-04T09:30:00Z',
    verdict: null, reason: null, bypass: false, previousHash: '0'.repeat(64), hash: String(seq).repeat(64).slice(0, 64),
    title, details: [{ label: 'Ürün', value: 'Kulaklık' }], changes: null
  };
}

const priceChange = entry(2, { type: 'price-change', id: 'shop-17' }, 'Kulaklık indirimi %20');
const orderEntry = entry(1, { type: 'trade-order', id: 'o1' }, 'ASELS BUY 2000 @ 142.30');
const order: OrderView = {
  id: 'o1', traderId: 't', symbol: 'ASELS', side: 'BUY', quantity: 2000, price: 142.3, amount: 284600,
  status: 'PENDING_APPROVAL', createdAt: '2026-11-04T09:00:00Z', level: 3
};
const check: ChainCheck = { intact: true, entries: 2, lastHash: '2'.repeat(64), brokenAt: null, checkedAt: '2026-11-04T09:01:00Z' };
const TYPES = [
  { type: 'announcement', nameTr: 'Toplu duyuru', nameEn: 'Mass announcement', system: 'Duyuru sistemi' },
  { type: 'price-change', nameTr: 'Fiyat değişikliği', nameEn: 'Price change', system: 'Online mağaza' }
];

describe('AuditStore', () => {
  let backend: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting(), AuditStore]
    });
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => TestBed.resetTestingModule());

  const settle = () => new Promise(resolve => setTimeout(resolve));

  /** Answers the request the store has made to {@code url}. */
  async function answer(url: string, body: Body): Promise<void> {
    await settle();
    backend.expectOne(r => r.url === url).flush(body);
  }

  async function fail(url: string): Promise<void> {
    await settle();
    backend.expectOne(r => r.url === url).flush(null, { status: 500, statusText: 'Internal Server Error' });
  }

  it('loads an order for the entries of an order only, and asks for the names of the other kinds', async () => {
    const store = TestBed.inject(AuditStore);
    await answer('/api/audit/check', check);

    const loaded = store.load();
    await answer('/api/audit', [priceChange, orderEntry]);
    await answer('/api/users', []);
    await answer('/api/orders/o1', order);
    await answer('/api/request-types', TYPES);
    await loaded;

    backend.expectNone('/api/orders/shop-17');
    expect(store.entries().map(e => e.seq)).toEqual([2, 1]);
    expect(store.orders()).toEqual({ o1: order });
    expect(store.failed()).toBe(false);
  });

  it('asks for no name of a kind of request for an admin change, whose subject is a user, a system or a level', async () => {
    const store = TestBed.inject(AuditStore);
    await answer('/api/audit/check', check);
    const ruleChange: AuditEntryView = {
      ...entry(3, { type: 'level', id: '3' }, 'Medium'), action: 'RULE_CHANGED', requestId: null, details: null,
      changes: [{ field: 'quorum', before: 'COUNT 2', after: 'COUNT 3' }]
    };

    const loaded = store.load();
    await answer('/api/audit', [ruleChange]);
    await answer('/api/users', []);
    await loaded;

    // `level` is no type of request, so the list of request types would be asked for in vain, again at every refresh
    backend.expectNone('/api/request-types');
    backend.expectNone(r => r.url.startsWith('/api/orders'));
    expect(store.entries().map(e => e.seq)).toEqual([3]);
    expect(store.failed()).toBe(false);
  });

  it('still asks for the names of the kinds of request that stand beside an admin change', async () => {
    const store = TestBed.inject(AuditStore);
    await answer('/api/audit/check', check);
    const ruleChange: AuditEntryView = {
      ...entry(3, { type: 'level', id: '3' }, 'Medium'), action: 'RULE_CHANGED', requestId: null, details: null, changes: []
    };

    const loaded = store.load();
    await answer('/api/audit', [ruleChange, priceChange]);
    await answer('/api/users', []);
    await answer('/api/request-types', TYPES);
    await loaded;

    expect(store.entries().map(e => e.seq)).toEqual([3, 2]);
  });

  it('an order that fails leaves its entries without it and the rest of the trail', async () => {
    const store = TestBed.inject(AuditStore);
    await answer('/api/audit/check', check);

    const loaded = store.load();
    await answer('/api/audit', [priceChange, orderEntry]);
    await answer('/api/users', []);
    await fail('/api/orders/o1');
    await answer('/api/request-types', TYPES);
    await loaded;

    expect(store.entries().map(e => e.seq)).toEqual([2, 1]);
    expect(store.orders()).toEqual({ o1: null });
    expect(store.failed()).toBe(false);
  });

  const sentTo = (url: string) => backend.match(r => r.url === url);
  const unknownKind = (seq: number) => entry(seq, { type: 'unknown-kind', id: 'x' }, 'Başka');

  async function firstPage(store: AuditStore): Promise<void> {
    await answer('/api/audit/check', check);
    const loaded = store.load();
    await answer('/api/audit', [entry(12, { type: 'price-change', id: 'a' }, 'A'), entry(11, { type: 'price-change', id: 'b' }, 'B')]);
    await answer('/api/users', []);
    await answer('/api/request-types', TYPES);
    await loaded;
  }

  it('drops an older page that answers after the admin chose one request', async () => {
    const store = TestBed.inject(AuditStore);
    await firstPage(store);

    const older = store.older();
    await settle();
    const olderRequest = sentTo('/api/audit')[0];
    const shown = store.show('r5');
    await settle();
    olderRequest.flush([entry(10, { type: 'price-change', id: 'c' }, 'C')]);
    await older;
    sentTo('/api/audit')[0].flush([entry(5, { type: 'price-change', id: 'd' }, 'D')]);
    await shown;

    expect(store.entries().map(e => e.seq)).toEqual([5]);
    expect(store.more()).toBe(false);
  });

  it('keeps an older page that lands while the latest page is loading', async () => {
    const store = TestBed.inject(AuditStore);
    await firstPage(store);

    const second = store.load();
    await settle();
    sentTo('/api/audit')[0].flush([unknownKind(13), entry(12, { type: 'price-change', id: 'a' }, 'A'), entry(11, { type: 'price-change', id: 'b' }, 'B')]);
    await settle();
    const older = store.older();
    await settle();
    sentTo('/api/audit')[0].flush([entry(10, { type: 'price-change', id: 'c' }, 'C')]);
    await older;
    backend.expectOne('/api/request-types').flush(TYPES);
    await second;

    expect(store.entries().map(e => e.seq)).toEqual([13, 12, 11, 10]);
  });

  it('shows nothing while the page of a chosen request loads, whatever the old load answers', async () => {
    for (const oldAnswers of ['succeeds', 'fails']) {
      TestBed.resetTestingModule();
      TestBed.configureTestingModule({ providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting(), AuditStore] });
      backend = TestBed.inject(HttpTestingController);
      const store = TestBed.inject(AuditStore);
      await answer('/api/audit/check', check);

      const general = store.load();
      await settle();
      const old = sentTo('/api/audit')[0];
      const shown = store.show('r5');
      await settle();
      if (oldAnswers === 'succeeds') old.flush([entry(12, { type: 'price-change', id: 'a' }, 'A')]);
      else old.flush(null, { status: 500, statusText: 'x' });
      await settle();

      expect(store.loaded(), oldAnswers).toBe(false);
      expect(store.failed(), oldAnswers).toBe(false);
      expect(store.entries(), oldAnswers).toEqual([]);

      sentTo('/api/audit')[0].flush([entry(5, { type: 'price-change', id: 'd' }, 'D')]);
      for (let round = 0; round < 3; round++) {
        await settle();
        backend.match(() => true).forEach(r => r.flush(r.request.url === '/api/users' ? [] : TYPES));
      }
      await Promise.all([general, shown]);
      expect(store.entries().map(e => e.seq), oldAnswers).toEqual([5]);
      expect(store.loaded(), oldAnswers).toBe(true);
    }
  });
});
