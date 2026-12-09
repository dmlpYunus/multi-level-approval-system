import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { ApprovalView, OrderView, RequesterContext } from '../../api/models';
import { Auth } from '../../core/auth/auth.service';
import { QueueCount } from '../../core/queue-count';
import { ApproverStore } from './approver.store';
import { Body } from '../../ui/page.testing';

function request(id: string, subject: ApprovalView['subject'], title: string): ApprovalView {
  return {
    id, subject, title, details: [{ label: 'Ürün', value: 'Kulaklık' }], level: 3, status: 'PENDING_APPROVAL', requesterId: 'u1',
    submittedAt: '2026-11-04T09:00:00Z', deadline: '2099-01-01T00:00:00Z', eligibleApprovers: 2, requiredApprovals: 2,
    approvals: 0, rejections: 0, quorumReduced: false, adminOnly: false, otpRequired: false, decidedByMe: false,
    eligibleApproverIds: null, votes: null
  };
}

const priceChange = request('r1', { type: 'price-change', id: 'shop-17' }, 'Kulaklık indirimi %20');
const orderRequest = (id: string, orderId: string) => request(id, { type: 'trade-order', id: orderId }, 'ASELS BUY 2000 @ 142.30');
const order = (id: string): OrderView => ({
  id, traderId: 't', symbol: 'ASELS', side: 'BUY', quantity: 2000, price: 142.3, amount: 284600,
  status: 'PENDING_APPROVAL', createdAt: '2026-11-04T09:00:00Z', level: 3
});
const context: RequesterContext = { requester: null, recent: [], averageAmount: null, ratio: null, otherPending: [], signals: [] };
const TYPES = [
  { type: 'announcement', nameTr: 'Toplu duyuru', nameEn: 'Mass announcement', system: 'Duyuru sistemi' },
  { type: 'price-change', nameTr: 'Fiyat değişikliği', nameEn: 'Price change', system: 'Online mağaza' }
];

describe('ApproverStore', () => {
  let backend: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting(), ApproverStore]
    });
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => TestBed.resetTestingModule());

  const settle = () => new Promise(resolve => setTimeout(resolve));

  /** The requests the store has made to {@code url}, whatever their query. */
  const sent = (url: string) => backend.match(r => r.url === url);

  /** Answers the request the store has made to {@code url}. */
  async function answer(url: string, body: Body): Promise<void> {
    await settle();
    backend.expectOne(r => r.url === url).flush(body);
  }

  async function fail(url: string): Promise<void> {
    await settle();
    backend.expectOne(r => r.url === url).flush(null, { status: 500, statusText: 'Internal Server Error' });
  }

  it('loads no order for a request that is not an order', async () => {
    const store = TestBed.inject(ApproverStore);

    await answer('/api/approvals/pending', [priceChange]);
    await answer('/api/approvals/decided', []);
    await answer('/api/users', []);
    await answer('/api/request-types', TYPES);
    await settle();

    backend.expectNone(r => r.url.startsWith('/api/orders'), 'a request for an order');
    expect(store.rows()).toHaveLength(1);
    expect(store.rows()[0].order).toBeNull();
    expect(store.rows()[0].context).toBeNull();
    expect(store.failed()).toBe(false);
  });

  it('gives a request that is not an order neither an order nor a context, whatever its id', async () => {
    const store = TestBed.inject(ApproverStore);
    // one id is an order's, the other is a name every object has
    const sameId = request('r2', { type: 'price-change', id: 'o1' }, 'Kulaklık indirimi %20');
    const inherited = request('r3', { type: 'price-change', id: 'constructor' }, 'Kulaklık indirimi %30');

    await answer('/api/approvals/pending', [orderRequest('r1', 'o1'), sameId, inherited]);
    await answer('/api/approvals/decided', []);
    await answer('/api/users', []);
    await answer('/api/orders/o1', order('o1'));
    await answer('/api/orders/o1/requester-context', context);
    await answer('/api/request-types', TYPES);
    await settle();

    const [own, ...others] = store.rows();
    expect(own.order).toEqual(order('o1'));
    expect(own.context).toEqual(context);
    expect(others.map(row => [row.approval.id, row.order, row.context])).toEqual([['r2', null, null], ['r3', null, null]]);
  });

  it('one order that fails leaves the rest of the queue', async () => {
    const store = TestBed.inject(ApproverStore);

    await answer('/api/approvals/pending', [orderRequest('r1', 'o1'), orderRequest('r2', 'o2')]);
    await answer('/api/approvals/decided', []);
    await answer('/api/users', []);
    await fail('/api/orders/o1');
    await answer('/api/orders/o2', order('o2'));
    await answer('/api/orders/o1/requester-context', context);
    await answer('/api/orders/o2/requester-context', context);
    await settle();

    expect(store.rows().map(r => r.approval.id)).toEqual(['r1', 'r2']);
    expect(store.rows()[0].order).toBeNull();
    expect(store.rows()[1].order).toEqual(order('o2'));
    expect(store.failed()).toBe(false);
  });

  it('a context that fails leaves just its row without it', async () => {
    const store = TestBed.inject(ApproverStore);

    await answer('/api/approvals/pending', [orderRequest('r1', 'o1'), orderRequest('r2', 'o2')]);
    await answer('/api/approvals/decided', []);
    await answer('/api/users', []);
    await answer('/api/orders/o1', order('o1'));
    await answer('/api/orders/o2', order('o2'));
    await fail('/api/orders/o1/requester-context');
    await answer('/api/orders/o2/requester-context', context);
    await settle();

    expect(store.rows().map(r => r.approval.id)).toEqual(['r1', 'r2']);
    expect(store.rows()[0].order).toEqual(order('o1'));
    expect(store.rows()[0].context).toBeNull();
    expect(store.rows()[1].context).toEqual(context);
    expect(store.failed()).toBe(false);
  });

  it('opens a request that is not an order from a link without asking for an order', async () => {
    const store = TestBed.inject(ApproverStore);
    await answer('/api/approvals/pending', []);
    await answer('/api/approvals/decided', []);
    await answer('/api/users', []);
    await settle();

    const opened = store.open('r1');
    await answer('/api/approvals/r1', priceChange);
    // its requester is not in the list yet
    await answer('/api/users', []);
    await answer('/api/request-types', TYPES);
    await settle();
    backend.expectNone(r => r.url.startsWith('/api/orders'), 'a request for an order');
    await opened;

    // the desk asks for the counterfoil of whatever is on screen
    void store.context('shop-17');
    await settle();
    backend.expectNone(r => r.url.startsWith('/api/orders'), 'a request for an order');
    expect(store.extra()).toEqual(priceChange);
    expect(store.notFound()).toBe(false);
  });

  it('shows the newest load when an older one answers last', async () => {
    const store = TestBed.inject(ApproverStore);
    await settle();
    const older = sent('/api/approvals/pending');
    sent('/api/approvals/decided')[0].flush([]);
    const newer = store.load();
    await settle();
    sent('/api/approvals/pending')[0].flush([priceChange]);
    sent('/api/approvals/decided')[0].flush([]);
    await settle();
    backend.expectOne('/api/users').flush([]);
    await settle();
    backend.expectOne('/api/request-types').flush(TYPES);
    await newer;

    older[0].flush([]);
    await settle();

    expect(store.queue().map(a => a.id)).toEqual(['r1']);
    expect(TestBed.inject(QueueCount).count()).toBe(1);
  });

  it('applies nothing to a load that finishes after the person logged out', async () => {
    const auth = TestBed.inject(Auth);
    TestBed.inject(Router).resetConfig([{ path: 'login', children: [] }]);
    auth.token.set('t');
    const store = TestBed.inject(ApproverStore);
    await settle();

    auth.logout();
    sent('/api/approvals/pending')[0].flush([priceChange]);
    sent('/api/approvals/decided')[0].flush([]);
    await settle();
    await settle();

    // a load that is no longer live asks for nothing more
    backend.expectNone(r => r.url !== '/api/approvals/pending' && r.url !== '/api/approvals/decided');
    expect(store.queue()).toEqual([]);
    expect(TestBed.inject(QueueCount).count()).toBeNull();
    expect(store.loaded()).toBe(false);
  });

  it('fetches the users again for one it does not know, then shows the name', async () => {
    const store = TestBed.inject(ApproverStore);
    await answer('/api/approvals/pending', [{ ...priceChange, requesterId: 'u1' }]);
    await answer('/api/approvals/decided', []);
    await answer('/api/users', [{ id: 'u1', displayName: 'Ayşe' }]);
    await answer('/api/request-types', TYPES);
    await settle();

    const second = store.load();
    await answer('/api/approvals/pending', [{ ...priceChange, requesterId: 'u2' }]);
    await answer('/api/approvals/decided', []);
    await answer('/api/users', [{ id: 'u1', displayName: 'Ayşe' }, { id: 'u2', displayName: 'Burak' }]);
    await second;

    expect(store.users()['u2']?.displayName).toBe('Burak');
  });

  it('fetches the users again for the people of a request opened from a link', async () => {
    const store = TestBed.inject(ApproverStore);
    await answer('/api/approvals/pending', []);
    await answer('/api/approvals/decided', []);
    await answer('/api/users', [{ id: 'u1', displayName: 'Ayşe' }]);
    await settle();

    const opened = store.open('r9');
    await answer('/api/approvals/r9', { ...priceChange, id: 'r9', requesterId: 'u9' });
    await answer('/api/users', [{ id: 'u1', displayName: 'Ayşe' }, { id: 'u9', displayName: 'Cem' }]);
    await answer('/api/request-types', TYPES);
    await opened;

    expect(store.users()['u9']?.displayName).toBe('Cem');
    expect(store.extra()?.id).toBe('r9');
  });
});
