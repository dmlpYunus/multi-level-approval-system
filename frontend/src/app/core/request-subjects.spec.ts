import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { ApprovalView, OrderView } from '../api/models';
import { Api } from './api.service';
import { RequestSubjects, peopleOf } from './request-subjects';
import { RequestTypes } from './request-types';

function request(id: string, subject: ApprovalView['subject'], status: ApprovalView['status'] = 'PENDING_APPROVAL'): ApprovalView {
  return {
    id, subject, title: id, details: [], level: 3, status, requesterId: 'u1',
    submittedAt: '2026-11-04T09:00:00Z', deadline: '2099-01-01T00:00:00Z', eligibleApprovers: 2, requiredApprovals: 2,
    approvals: 0, rejections: 0, quorumReduced: false, adminOnly: false, otpRequired: false, decidedByMe: false,
    eligibleApproverIds: null, votes: null
  };
}

const order: OrderView = {
  id: 'o1', traderId: 't', symbol: 'ASELS', side: 'BUY', quantity: 1, price: 1, amount: 1,
  status: 'PENDING_APPROVAL', createdAt: '2026-11-04T09:00:00Z', level: 3
};
const orderRequest = request('r1', { type: 'trade-order', id: 'o1' });
const priceChange = request('r2', { type: 'price-change', id: 'shop-17' });

describe('RequestSubjects', () => {
  let backend: HttpTestingController;
  let subjects: RequestSubjects;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()] });
    backend = TestBed.inject(HttpTestingController);
    subjects = new RequestSubjects(TestBed.inject(Api), TestBed.inject(RequestTypes));
  });

  afterEach(() => TestBed.resetTestingModule());

  const settle = () => new Promise(resolve => setTimeout(resolve));

  it('names everyone a request mentions', () => {
    const voted = { ...priceChange, eligibleApproverIds: ['a1', 'a2'], votes: [{ approverId: 'a1', verdict: 'APPROVE' as const, decidedAt: 'x', reason: null }] };

    expect(peopleOf([voted])).toEqual(['u1', 'a1', 'a2', 'a1']);
  });

  it('finds a request in the lists, or else the one kept on screen', () => {
    const kept = request('r3', { type: 'price-change', id: 'shop-1' }, 'APPROVED');

    expect(subjects.find('r2', [[orderRequest], [priceChange]], null)?.approval).toBe(priceChange);
    expect(subjects.find('r3', [[orderRequest]], kept)?.approval).toBe(kept);
    expect(subjects.find('r3', [[orderRequest]], null)).toBeNull();
    expect(subjects.find(null, [[orderRequest]], kept)).toBeNull();
  });

  it('gives only an order an order and a context', async () => {
    const loaded = subjects.load([orderRequest, priceChange]);
    await settle();
    backend.expectOne('/api/orders/o1').flush(order);
    backend.expectOne('/api/orders/o1/requester-context').flush({ requester: null, recent: [], averageAmount: null, ratio: null, otherPending: [], signals: [] });
    backend.expectOne('/api/request-types').flush([]);
    await loaded;

    backend.expectNone('/api/orders/shop-17');
    expect(subjects.row(orderRequest).order).toEqual(order);
    expect(subjects.row(orderRequest).context).not.toBeNull();
    expect(subjects.row(priceChange)).toEqual({ approval: priceChange, order: null, context: null });
  });

  it('keeps nothing for a request that is listed, and what it knows of one that has closed', async () => {
    const closed = request('r1', { type: 'trade-order', id: 'o1' }, 'APPROVED');

    expect(await subjects.kept('r1', [orderRequest], null)).toBeNull();
    expect(await subjects.kept(null, [], closed)).toBeNull();
    expect(await subjects.kept('r1', [], closed)).toBe(closed);
    backend.expectNone(() => true);
  });

  it('loads a kept request that is not known, with what stands behind it', async () => {
    const kept = subjects.kept('r1', [], null);
    await settle();
    backend.expectOne('/api/approvals/r1').flush({ ...orderRequest, status: 'APPROVED' });
    await settle();
    backend.expectOne('/api/orders/o1').flush(order);
    await kept;

    expect((await kept)?.status).toBe('APPROVED');
    expect(subjects.row(orderRequest).order).toEqual(order);
  });

  it('falls back to what it knows when the request cannot be loaded', async () => {
    const pending = request('r1', { type: 'trade-order', id: 'o1' });
    const kept = subjects.kept('r1', [], pending);
    await settle();
    backend.expectOne('/api/approvals/r1').flush(null, { status: 500, statusText: 'x' });

    expect(await kept).toBe(pending);
  });
});
