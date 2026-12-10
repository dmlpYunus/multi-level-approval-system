import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { ApprovalView, OrderView, RequesterContext } from '../../api/models';
import { AdminStore } from './admin.store';
import { Body } from '../../ui/page.testing';

function request(id: string, subject: ApprovalView['subject'], title: string): ApprovalView {
  return {
    id, subject, title, details: [{ label: 'Ürün', value: 'Kulaklık' }], level: 3, status: 'PENDING_APPROVAL', requesterId: 'u1',
    submittedAt: '2026-11-04T09:00:00Z', deadline: '2099-01-01T00:00:00Z', eligibleApprovers: 2, requiredApprovals: 2,
    approvals: 0, rejections: 0, quorumReduced: false, adminOnly: false, otpRequired: false, decidedByMe: false,
    eligibleApproverIds: [], votes: []
  };
}

const orderRequest = request('r1', { type: 'trade-order', id: 'o1' }, 'ASELS BUY 2000 @ 142.30');
const priceChange = request('r2', { type: 'price-change', id: 'shop-17' }, 'Kulaklık indirimi %20');
const order: OrderView = {
  id: 'o1', traderId: 't', symbol: 'ASELS', side: 'BUY', quantity: 2000, price: 142.3, amount: 284600,
  status: 'PENDING_APPROVAL', createdAt: '2026-11-04T09:00:00Z', level: 3
};
const context: RequesterContext = { requester: null, recent: [], averageAmount: null, ratio: null, otherPending: [], signals: [] };
const TYPES = [
  { type: 'announcement', nameTr: 'Toplu duyuru', nameEn: 'Mass announcement', system: 'Duyuru sistemi' },
  { type: 'price-change', nameTr: 'Fiyat değişikliği', nameEn: 'Price change', system: 'Online mağaza' }
];

describe('AdminStore', () => {
  let backend: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting(), AdminStore]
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

  it('loads no order for a request that is not an order', async () => {
    const store = TestBed.inject(AdminStore);

    await answer('/api/approvals', [priceChange]);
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
    const store = TestBed.inject(AdminStore);
    // one id is an order's, the other is a name every object has
    const sameId = request('r3', { type: 'price-change', id: 'o1' }, 'Kulaklık indirimi %20');
    const inherited = request('r4', { type: 'price-change', id: 'constructor' }, 'Kulaklık indirimi %30');

    await answer('/api/approvals', [orderRequest, sameId, inherited]);
    await answer('/api/users', []);
    await answer('/api/orders/o1', order);
    await answer('/api/orders/o1/requester-context', context);
    await answer('/api/request-types', TYPES);
    await settle();

    const [own, ...others] = store.rows();
    expect(own.order).toEqual(order);
    expect(own.context).toEqual(context);
    expect(others.map(row => [row.approval.id, row.order, row.context])).toEqual([['r3', null, null], ['r4', null, null]]);
  });

  it('an order that fails leaves the other pending requests', async () => {
    const store = TestBed.inject(AdminStore);

    await answer('/api/approvals', [orderRequest, priceChange]);
    await answer('/api/users', []);
    await answer('/api/request-types', TYPES);
    await fail('/api/orders/o1');
    await fail('/api/orders/o1/requester-context');
    await settle();

    expect(store.rows().map(r => r.approval.id)).toEqual(['r1', 'r2']);
    expect(store.rows()[0].order).toBeNull();
    expect(store.rows()[0].context).toBeNull();
    expect(store.failed()).toBe(false);
  });

  it('shows an order with its requester context', async () => {
    const store = TestBed.inject(AdminStore);

    await answer('/api/approvals', [orderRequest]);
    await answer('/api/users', []);
    await answer('/api/orders/o1', order);
    await answer('/api/orders/o1/requester-context', context);
    await settle();

    expect(store.rows()[0].order).toEqual(order);
    expect(store.rows()[0].context).toEqual(context);
    backend.expectNone('/api/request-types');
  });

  it('loads the order of a request kept on screen that left the list, to show how it ended', async () => {
    const store = TestBed.inject(AdminStore);
    await answer('/api/approvals', [priceChange]);
    await answer('/api/users', []);
    await answer('/api/request-types', TYPES);
    await settle();

    store.focus.set('r1');
    const reloaded = store.load();
    await answer('/api/approvals', [priceChange]);
    await answer('/api/approvals/r1', { ...orderRequest, status: 'APPROVED' });
    await answer('/api/orders/o1', order);
    await reloaded;

    expect(store.find('r1')?.approval.status).toBe('APPROVED');
    expect(store.find('r1')?.order).toEqual(order);
  });
});
