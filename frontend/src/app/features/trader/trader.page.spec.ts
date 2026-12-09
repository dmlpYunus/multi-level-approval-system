import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { providePrimeNG } from 'primeng/config';
import { Subject } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { NO_GUARD, guardDelay } from '../../ui/page.testing';
import { OrderView } from '../../api/models';
import { Live, LiveMessage } from '../../core/live.service';
import { TraderPage } from './trader.page';
import { Body } from '../../ui/page.testing';

const pending: OrderView = {
  id: 'p1', traderId: 't', symbol: 'ASELS', side: 'BUY', quantity: 2000, price: 142.3, amount: 284600,
  status: 'PENDING_APPROVAL', createdAt: '2026-10-31T10:56:00Z', decideBy: '2026-10-31T11:11:00Z'
};
const rejected: OrderView = {
  id: 'h1', traderId: 't', symbol: 'KCHOL', side: 'SELL', quantity: 250, price: 256, amount: 64000,
  status: 'REJECTED', createdAt: '2026-10-17T08:42:00Z', closedAt: '2026-10-17T08:51:00Z'
};

describe('TraderPage', () => {
  let backend: HttpTestingController;
  let live: Subject<LiveMessage>;

  beforeEach(() => {
    localStorage.setItem('mlas.lang', 'tr');
    live = new Subject<LiveMessage>();
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting(), providePrimeNG({ theme: 'none' }), NO_GUARD,
        { provide: Live, useValue: { changes: live.asObservable(), connected: signal(true) } }]
    });
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => TestBed.resetTestingModule());

  async function render(orders: OrderView[] = [pending, rejected]) {
    const fixture = TestBed.createComponent(TraderPage);
    fixture.detectChanges();
    backend.expectOne('/api/orders').flush(orders);
    await fixture.whenStable();
    fixture.detectChanges();
    return fixture;
  }

  it('shows status and estimated result time, never counts, level or reasons', async () => {
    const text: string = (await render()).nativeElement.textContent;

    expect(text).toContain('Onay aşamasında');
    expect(text).toContain('Tahmini sonuç saati');
    expect(text).toContain('Reddedildi');
    expect(text).not.toMatch(/Seviye|onay,|ret\b|Gerekçe|onaycı/i);
  });

  it('marks no order as reduced or as one that has no eligible approver, whatever the answer carries', async () => {
    // the trader's orders never carry the two flags; were they to, they would still show nowhere
    const flagged = [pending, rejected].map(o => ({ ...o, quorumReduced: true, adminOnly: true }) as OrderView);
    const fixture = await render(flagged);

    expect(fixture.nativeElement.querySelector('.g-flag')).toBeNull();
    expect(fixture.nativeElement.textContent).not.toMatch(/düşürüldü|yetkili onaycı yok|yönetici/i);
  });

  it('counts one order awaiting approval as one order', async () => {
    localStorage.setItem('mlas.lang', 'en');
    const text: string = (await render()).nativeElement.textContent;

    expect(text).toContain('1 order');
    expect(text).not.toContain('1 orders');
  });

  it('sends an order without a level', async () => {
    const fixture = await render();
    (fixture.nativeElement.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    const sent = backend.expectOne(r => r.method === 'POST' && r.url === '/api/orders');

    expect(sent.request.body).toEqual({ symbol: 'EREGL', side: 'BUY', quantity: 1500, price: 48.2 });
    sent.flush({ ...pending, id: 'n1', symbol: 'EREGL' });
    await new Promise(resolve => setTimeout(resolve));
    backend.expectOne('/api/orders').flush([pending, rejected]);
    await new Promise(resolve => setTimeout(resolve));
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('Emriniz işleme alındı, onay aşamasında.');
  });

  it('shows what the exchange did, and offers to send again what it did not execute', async () => {
    const executed: OrderView = { ...rejected, id: 'h2', symbol: 'THYAO', status: 'EXECUTED' };
    const failed: OrderView = { ...rejected, id: 'h3', symbol: 'ASELS', status: 'FAILED' };
    const fixture = TestBed.createComponent(TraderPage);
    fixture.detectChanges();
    backend.expectOne('/api/orders').flush([executed, failed]);
    await fixture.whenStable();
    fixture.detectChanges();
    const text: string = fixture.nativeElement.textContent;

    expect(text).toContain('Gerçekleşti');
    expect(text).toContain('Gerçekleşmedi');
    const resend = [...fixture.nativeElement.querySelectorAll('button')].filter((b: HTMLButtonElement) => b.textContent?.includes('Yeniden gönder'));
    expect(resend.map((b: HTMLButtonElement) => b.textContent)).toEqual(['Yeniden gönder ASELS']);
  });

  async function cancelRefused(problem: { status: number; body: Body }) {
    const fixture = await render();
    const click = (selector: string) => { (fixture.nativeElement.querySelector(selector) as HTMLButtonElement).click(); fixture.detectChanges(); };
    click('.js-cancel-p1');
    click('.js-confirm');
    backend.expectOne(r => r.method === 'POST' && r.url === '/api/orders/p1/cancel').flush(problem.body, { status: problem.status, statusText: 'Refused' });
    await new Promise(resolve => setTimeout(resolve));
    backend.expectOne('/api/orders').flush([pending, rejected]);
    await fixture.whenStable();
    fixture.detectChanges();
    return (fixture.nativeElement.querySelector('[role="alert"]') as HTMLElement | null)?.textContent?.replace(/\s+/g, ' ').trim();
  }

  it('sends one cancellation when the confirm button is pressed twice, and says nothing of a refusal', async () => {
    const fixture = await render();
    const click = (selector: string) => { (fixture.nativeElement.querySelector(selector) as HTMLButtonElement).click(); fixture.detectChanges(); };
    click('.js-cancel-p1');
    const confirm = fixture.nativeElement.querySelector('.js-confirm') as HTMLButtonElement;

    confirm.click();
    confirm.click();

    const sent = backend.match(r => r.method === 'POST' && r.url === '/api/orders/p1/cancel');
    expect(sent).toHaveLength(1);
    sent[0].flush(null);
    await new Promise(resolve => setTimeout(resolve));
    backend.expectOne('/api/orders').flush([rejected]);
    await fixture.whenStable();
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('[role="alert"]')).toBeNull();
  });

  describe('the confirm button, within 400 ms of appearing', () => {
    afterEach(() => {
      guardDelay.ms = 0;
      vi.useRealTimers();
    });

    it('does nothing then, and cancels from 400 ms on', async () => {
      guardDelay.ms = 400;
      const fixture = await render();
      vi.useFakeTimers({ toFake: ['Date'] });
      (fixture.nativeElement.querySelector('.js-cancel-p1') as HTMLButtonElement).click();
      fixture.detectChanges();
      const confirm = () => fixture.nativeElement.querySelector('.js-confirm') as HTMLButtonElement;

      vi.advanceTimersByTime(399);
      confirm().click();
      backend.expectNone(r => r.method === 'POST' && r.url === '/api/orders/p1/cancel');

      vi.advanceTimersByTime(1);
      confirm().click();
      backend.expectOne(r => r.method === 'POST' && r.url === '/api/orders/p1/cancel').flush(null);
      await new Promise(resolve => setTimeout(resolve));
      backend.expectOne('/api/orders').flush([rejected]);
    });
  });

  it('says the order has expired when its cancellation comes after the deadline, and reloads the orders', async () => {
    expect(await cancelRefused({ status: 409, body: { violation: 'DEADLINE_PASSED' } })).toBe('Durum: Süresi doldu');
  });

  it('says the order could not be cancelled when the cancellation fails otherwise', async () => {
    expect(await cancelRefused({ status: 500, body: {} })).toBe('Emir iptal edilemedi.');
  });

  it('reloads the orders when one of them settles, and only then', async () => {
    await render();

    live.next({ kind: 'request', requestId: 'r1', change: 'SUBMITTED' });
    await new Promise(resolve => setTimeout(resolve, 200));
    backend.expectNone('/api/orders');

    live.next({ kind: 'order', orderId: 'p1' });
    await new Promise(resolve => setTimeout(resolve, 200));
    backend.expectOne('/api/orders').flush([{ ...pending, status: 'APPROVED', closedAt: '2026-10-31T10:58:00Z' }, rejected]);
  });

  describe('when the orders could not be loaded', () => {
    it('shows the banner and neither empty sentence', async () => {
      const fixture = TestBed.createComponent(TraderPage);
      fixture.detectChanges();
      backend.expectOne('/api/orders').flush(null, { status: 500, statusText: 'Server Error' });
      await fixture.whenStable();
      fixture.detectChanges();
      const text: string = fixture.nativeElement.textContent;

      expect(fixture.nativeElement.querySelector('.g-error')?.textContent).toContain('Bilgiler alınamadı.');
      expect(text).not.toContain('Onay bekleyen emriniz yok.');
      expect(text).not.toContain('Henüz emriniz yok.');
    });

    it('says the empty sentences once the orders have loaded', async () => {
      const text: string = (await render([])).nativeElement.textContent;

      expect(text).toContain('Onay bekleyen emriniz yok.');
      expect(text).toContain('Henüz emriniz yok.');
    });
  });

  it('says on the row that an order could not be sent again, and lets it be tried again', async () => {
    const failed: OrderView = { ...rejected, id: 'h3', symbol: 'ASELS', status: 'FAILED' };
    const fixture = await render([failed]);
    const resend = () => [...fixture.nativeElement.querySelectorAll('button')]
      .find((b: HTMLButtonElement) => b.textContent?.includes('Yeniden gönder')) as HTMLButtonElement;

    resend().click();
    backend.expectOne(r => r.method === 'POST' && r.url === '/api/orders').flush(null, { status: 500, statusText: 'Server Error' });
    await new Promise(resolve => setTimeout(resolve));
    fixture.detectChanges();

    const alert = fixture.nativeElement.querySelector('table [role="alert"], .rows [role="alert"]') as HTMLElement;
    expect(alert.textContent).toContain('Emir gönderilemedi.');
    expect(resend().disabled).toBe(false);
  });
});
