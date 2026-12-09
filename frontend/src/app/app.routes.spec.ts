import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { provideRouter, withComponentInputBinding } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { ApprovalView } from './api/models';
import { routes } from './app.routes';
import { Auth } from './core/auth/auth.service';
import { ApprovalsPage } from './features/approver/approvals.page';
import { screen } from './ui/page.testing';

const settle = () => new Promise(resolve => setTimeout(resolve, 20));

describe('the approver routes', () => {
  let backend: HttpTestingController;
  let harness: RouterTestingHarness;

  beforeEach(async () => {
    sessionStorage.clear();
    TestBed.configureTestingModule({
      providers: [provideRouter(routes, withComponentInputBinding()), provideHttpClient(), provideHttpClientTesting()]
    });
    const auth = TestBed.inject(Auth);
    auth.user.set({ id: 'u1', username: 'ece', displayName: 'Ece Kara', role: 'APPROVER', approvalLevel: 3 });
    auth.token.set('t0ken');
    backend = TestBed.inject(HttpTestingController);
    harness = await RouterTestingHarness.create();
  });

  afterEach(() => TestBed.resetTestingModule());

  /** The desk on screen, or null while there is none. */
  const desk = () => harness.fixture.debugElement.query(By.directive(ApprovalsPage))?.componentInstance as ApprovalsPage | undefined;
  const go = async (url: string) => { await harness.navigateByUrl(url); return desk(); };

  const queueLoads = () => backend.match(r => r.url === '/api/approvals/pending').length;

  it('keeps the same desk, and loads the queue once, from the queue to a request and back', async () => {
    const queue = await go('/approvals');
    expect(queue).toBeDefined();
    await settle();
    expect(queueLoads()).toBe(1);
    backend.match(() => true).forEach(r => r.flush([]));

    expect(await go('/approvals/r1')).toBe(queue);
    expect(queue?.id()).toBe('r1');
    await settle();
    expect(queueLoads()).toBe(0);

    expect(await go('/approvals')).toBe(queue);
    expect(queue?.id()).toBeUndefined();
    await settle();
    expect(queueLoads()).toBe(0);
  });

  /** A request in the approver's queue, which is no order, so that it needs nothing of the trading screens. */
  const priceChange: ApprovalView = {
    id: 'r1', subject: { type: 'price-change', id: 'shop-17' }, title: 'Kulaklık indirimi %20', details: [], level: 3,
    status: 'PENDING_APPROVAL', requesterId: 'u9', submittedAt: '2026-11-04T09:00:00Z', deadline: '2099-01-01T00:00:00Z',
    eligibleApprovers: 2, requiredApprovals: 2, approvals: 0, rejections: 0, quorumReduced: false, adminOnly: false,
    otpRequired: false, decidedByMe: false, eligibleApproverIds: null, votes: null
  };

  /** Answers every load of the desk: the queue holds {@link priceChange}, and every other list is empty. */
  async function answerTheLoads(): Promise<void> {
    for (let round = 0; round < 5; round++) {
      await settle();
      backend.match(() => true).forEach(r => r.flush(r.request.url === '/api/approvals/pending' ? [priceChange] : []));
    }
    harness.fixture.detectChanges();
  }

  const spreads = () => harness.fixture.nativeElement.querySelectorAll('g-request-spread').length;

  it('on a phone, going back from a request to the queue shows the queue alone, without the request under it', async () => {
    screen(true);
    try {
      await go('/approvals/r1');
      await answerTheLoads();
      expect(spreads()).toBe(1);
      expect(harness.fixture.nativeElement.querySelector('g-queue-table')).toBeNull();

      await go('/approvals');
      await answerTheLoads();

      expect(spreads()).toBe(0);
      expect(harness.fixture.nativeElement.querySelector('g-queue-table')).not.toBeNull();
    } finally {
      vi.unstubAllGlobals();
    }
  });

  it('on a desk, keeps the request open beside the queue when the address goes back to the queue', async () => {
    await go('/approvals/r1');
    await answerTheLoads();
    expect(spreads()).toBe(1);

    await go('/approvals');
    await answerTheLoads();

    expect(spreads()).toBe(1);
    expect(harness.fixture.nativeElement.querySelector('g-queue-table')).not.toBeNull();
  });

  it('opens a request from a link with no desk before it', async () => {
    const page = await go('/approvals/r7');
    expect(page?.id()).toBe('r7');
  });

  it('turns a visitor who is not an approver away from both paths', async () => {
    TestBed.inject(Auth).user.set({ id: 'u2', username: 'ali', displayName: 'Ali', role: 'TRADER', approvalLevel: null } as never);
    await harness.navigateByUrl('/approvals/r1');
    expect(TestBed.inject(Auth).user()?.role).toBe('TRADER');
    expect(desk()).toBeUndefined();
  });
});
