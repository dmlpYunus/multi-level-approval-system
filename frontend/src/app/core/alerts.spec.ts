import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Subject, of, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { ApprovalView, OrderView, Role } from '../api/models';
import { settle } from '../ui/page.testing';
import { Toasts } from '../ui/toasts';
import { Alerts } from './alerts';
import { Api } from './api.service';
import { Auth } from './auth/auth.service';
import { BrowserNotices } from './browser-notices';
import { I18n } from './i18n/i18n.service';
import { Live, LiveMessage } from './live.service';

describe('Alerts', () => {
  const changes = new Subject<LiveMessage>();
  const user = signal<{ id: string; role: Role } | null>(null);
  const approval = vi.fn();
  const order = vi.fn();
  const toast = vi.fn();
  const notice = vi.fn();

  /** A request whose deadline is 14:08 today, 7 November 2026, on the clock of whoever reads it, unless {@code deadline} says otherwise. */
  const view = (title = 'Alış emri, GARAN', deadline = new Date(2026, 10, 7, 14, 8)) =>
    ({ id: 'r1', title, deadline: deadline.toISOString(), subject: { type: 'price-change', id: 's1' } }) as ApprovalView;

  /** An order of 500 ASELS shares at 120.00, the title the trading module gives it in English words and digits. */
  const orderView = { id: 'o1', symbol: 'ASELS', side: 'BUY', amount: 60000 } as OrderView;
  const orderRequest = () =>
    of({ ...view('ASELS BUY 500 @ 120.00'), subject: { type: 'trade-order', id: 'o1' } } as ApprovalView);

  beforeEach(() => {
    // the morning of 7 November 2026, on the same clock: only the date is faked, the timers run as they do
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date(2026, 10, 7, 9, 30));
    localStorage.setItem('mlas.lang', 'tr');
    approval.mockReturnValue(of(view()));
    TestBed.configureTestingModule({
      providers: [
        { provide: Live, useValue: { changes } },
        { provide: Auth, useValue: { user } },
        { provide: Api, useValue: { approval, order } },
        { provide: Toasts, useValue: { show: toast } },
        { provide: BrowserNotices, useValue: { show: notice } }
      ]
    });
  });

  afterEach(() => {
    TestBed.inject(Alerts).stop();
    TestBed.resetTestingModule();
    user.set(null);
    approval.mockReset();
    order.mockReset();
    toast.mockReset();
    notice.mockReset();
    vi.useRealTimers();
  });

  /** Starts the alerts of someone with {@code role}, and lets the live stream say {@code message}. */
  async function hear(role: Role, message: LiveMessage): Promise<void> {
    user.set({ id: 'u1', role });
    TestBed.inject(Alerts).start();
    changes.next(message);
    await settle();
  }

  const submitted: LiveMessage = { kind: 'request', requestId: 'r1', change: 'SUBMITTED' };
  const alert = (which: 'BYPASS' | 'QUORUM_REDUCED' | 'NO_APPROVER'): LiveMessage => ({ kind: 'alert', requestId: 'r1', alert: which });

  it('shows an approver a new request with its deadline, and lets them open it', async () => {
    await hear('APPROVER', submitted);

    expect(approval).toHaveBeenCalledWith('r1');
    expect(toast).toHaveBeenCalledTimes(1);
    expect(toast).toHaveBeenCalledWith({ title: 'Yeni talep: Alış emri, GARAN', detail: 'Son tarih 14:08', open: '/approvals/r1' });
  });

  it('tells an order as the screens do, in the language of the interface and not by the title it was sent with', async () => {
    approval.mockReturnValue(orderRequest());
    order.mockReturnValue(of(orderView));

    await hear('APPROVER', submitted);

    expect(order).toHaveBeenCalledWith('o1');
    expect(toast).toHaveBeenCalledWith({ title: 'Yeni talep: ASELS Al ₺60.000,00', detail: 'Son tarih 14:08', open: '/approvals/r1' });
    expect(notice).toHaveBeenCalledWith('Yeni talep: ASELS Al ₺60.000,00', 'Son tarih 14:08', '/approvals/r1');
  });

  it('tells an order in English when the interface is English', async () => {
    localStorage.setItem('mlas.lang', 'en');
    approval.mockReturnValue(orderRequest());
    order.mockReturnValue(of(orderView));

    await hear('APPROVER', submitted);

    expect(toast).toHaveBeenCalledWith(expect.objectContaining({ title: 'New request: ASELS Buy ₺60,000.00' }));
  });

  it('tells an admin an alert about an order the same way', async () => {
    approval.mockReturnValue(orderRequest());
    order.mockReturnValue(of(orderView));

    await hear('ADMIN', alert('NO_APPROVER'));

    expect(toast).toHaveBeenCalledWith({ title: 'Yetkili onaycı yok: ASELS Al ₺60.000,00', open: '/admin' });
  });

  it('shows nothing when the person logs out while the order loads', async () => {
    const loading = new Subject<OrderView>();
    approval.mockReturnValue(orderRequest());
    order.mockReturnValue(loading);
    user.set({ id: 'u1', role: 'APPROVER' });
    TestBed.inject(Alerts).start();
    changes.next(submitted);
    await settle();

    TestBed.inject(Alerts).stop();
    loading.next(orderView);
    loading.complete();
    await settle();

    expect(toast).not.toHaveBeenCalled();
    expect(notice).not.toHaveBeenCalled();
  });

  it('keeps the title an order was sent with when the order cannot be loaded', async () => {
    approval.mockReturnValue(orderRequest());
    order.mockReturnValue(throwError(() => new Error('offline')));

    await hear('APPROVER', submitted);

    expect(toast).toHaveBeenCalledWith(expect.objectContaining({ title: 'Yeni talep: ASELS BUY 500 @ 120.00' }));
  });

  it('says it in English when the interface does', async () => {
    localStorage.setItem('mlas.lang', 'en');

    await hear('APPROVER', submitted);

    expect(toast).toHaveBeenCalledWith({ title: 'New request: Alış emri, GARAN', detail: 'Deadline 14:08', open: '/approvals/r1' });
  });

  it('gives the day of a deadline that is not today, as a time limit can reach into tomorrow', async () => {
    approval.mockReturnValue(of(view('Alış emri, GARAN', new Date(2026, 10, 10, 14, 11))));

    await hear('APPROVER', submitted);

    expect(toast).toHaveBeenCalledWith({ title: 'Yeni talep: Alış emri, GARAN', detail: 'Son tarih 10 Kas 14:11', open: '/approvals/r1' });
    expect(notice).toHaveBeenCalledWith('Yeni talep: Alış emri, GARAN', 'Son tarih 10 Kas 14:11', '/approvals/r1');
  });

  it('gives the day in English too', async () => {
    localStorage.setItem('mlas.lang', 'en');
    approval.mockReturnValue(of(view('Alış emri, GARAN', new Date(2026, 10, 10, 14, 11))));

    await hear('APPROVER', submitted);

    expect(toast).toHaveBeenCalledWith(expect.objectContaining({ detail: 'Deadline 10 Nov 14:11' }));
  });

  it('gives only the time of a deadline later today, however late', async () => {
    approval.mockReturnValue(of(view('Alış emri, GARAN', new Date(2026, 10, 7, 23, 59))));

    await hear('APPROVER', submitted);

    expect(toast).toHaveBeenCalledWith(expect.objectContaining({ detail: 'Son tarih 23:59' }));
  });

  it('asks the browser to say the same, which it does only to a tab that is hidden', async () => {
    await hear('APPROVER', submitted);

    expect(notice).toHaveBeenCalledWith('Yeni talep: Alış emri, GARAN', 'Son tarih 14:08', '/approvals/r1');
  });

  it('does not read what a title holds as the rest of the text', async () => {
    approval.mockReturnValue(of(view('Satış {time} emri')));

    await hear('APPROVER', submitted);

    expect(toast).toHaveBeenCalledWith(expect.objectContaining({ title: 'Yeni talep: Satış {time} emri', detail: 'Son tarih 14:08' }));
  });

  it('shows an approver nothing for the settling of a request, or for an alert', async () => {
    user.set({ id: 'u1', role: 'APPROVER' });
    TestBed.inject(Alerts).start();

    changes.next({ kind: 'request', requestId: 'r1', change: 'DECIDED' });
    changes.next({ kind: 'request', requestId: 'r1', change: 'CLOSED' });
    changes.next(alert('BYPASS'));
    changes.next({ kind: 'resync' });
    await settle();

    expect(approval).not.toHaveBeenCalled();
    expect(toast).not.toHaveBeenCalled();
  });

  it('shows an admin no toast for a new request, and does not even load it', async () => {
    await hear('ADMIN', submitted);

    expect(approval).not.toHaveBeenCalled();
    expect(toast).not.toHaveBeenCalled();
    expect(notice).not.toHaveBeenCalled();
  });

  it.each([
    ['BYPASS', 'Bypass ile onaylandı: Alış emri, GARAN', '/admin/audit'],
    ['QUORUM_REDUCED', 'Onay sayısı düşürüldü: Alış emri, GARAN', '/admin'],
    ['NO_APPROVER', 'Yetkili onaycı yok: Alış emri, GARAN', '/admin']
  ] as const)('shows an admin the alert %s, and where it opens', async (which, title, open) => {
    await hear('ADMIN', alert(which));

    expect(approval).toHaveBeenCalledWith('r1');
    expect(toast).toHaveBeenCalledTimes(1);
    expect(toast).toHaveBeenCalledWith({ title, open });
    // an alert is for the app: the browser is never asked
    expect(notice).not.toHaveBeenCalled();
  });

  it.each([
    ['BYPASS', 'Approved by bypass: Alış emri, GARAN'],
    ['QUORUM_REDUCED', 'Approvals needed reduced: Alış emri, GARAN'],
    ['NO_APPROVER', 'No eligible approver: Alış emri, GARAN']
  ] as const)('says the alert %s in English when the interface does', async (which, title) => {
    localStorage.setItem('mlas.lang', 'en');

    await hear('ADMIN', alert(which));

    expect(toast).toHaveBeenCalledWith(expect.objectContaining({ title }));
  });

  it('shows an admin nothing for an alert it does not know', async () => {
    await hear('ADMIN', { kind: 'alert', requestId: 'r1', alert: 'SOMETHING_NEW' } as unknown as LiveMessage);

    expect(toast).not.toHaveBeenCalled();
  });

  it.each(['TRADER', 'REQUESTER'] as const)('shows a %s nothing, for a new request or an alert', async role => {
    user.set({ id: 'u1', role });
    TestBed.inject(Alerts).start();

    changes.next(submitted);
    changes.next(alert('BYPASS'));
    await settle();

    expect(approval).not.toHaveBeenCalled();
    expect(toast).not.toHaveBeenCalled();
    expect(notice).not.toHaveBeenCalled();
  });

  it('shows nothing for a request that cannot be loaded, to an approver or an admin', async () => {
    approval.mockReturnValue(throwError(() => new Error('403')));
    user.set({ id: 'u1', role: 'APPROVER' });
    TestBed.inject(Alerts).start();
    changes.next(submitted);
    user.set({ id: 'u1', role: 'ADMIN' });
    changes.next(alert('NO_APPROVER'));
    await settle();

    expect(approval).toHaveBeenCalledTimes(2);
    expect(toast).not.toHaveBeenCalled();
    expect(notice).not.toHaveBeenCalled();
  });

  it('shows nothing once the person has gone, for a request that was still being loaded', async () => {
    const loading = new Subject<ApprovalView>();
    approval.mockReturnValue(loading);
    user.set({ id: 'u1', role: 'APPROVER' });
    const alerts = TestBed.inject(Alerts);
    alerts.start();
    changes.next(submitted);

    alerts.stop();
    loading.next(view());
    loading.complete();
    await settle();

    expect(toast).not.toHaveBeenCalled();
  });

  it.each<[Role, LiveMessage]>([
    ['APPROVER', submitted],
    ['ADMIN', alert('NO_APPROVER')]
  ])('shows nothing to the next person, when the %s who heard of it logged out and another logged in while the request was being loaded', async (role, message) => {
    const loading = new Subject<ApprovalView>();
    approval.mockReturnValue(loading);
    user.set({ id: 'u1', role });
    const alerts = TestBed.inject(Alerts);
    alerts.start();
    changes.next(message);

    // the logout stops the alerts, and the next login, of someone with the same role, starts them again
    alerts.stop();
    user.set(null);
    user.set({ id: 'u2', role });
    alerts.start();
    loading.next(view());
    loading.complete();
    await settle();

    expect(toast).not.toHaveBeenCalled();
    expect(notice).not.toHaveBeenCalled();
  });

  it('listens once, however often it is started, and no more once it has stopped', async () => {
    user.set({ id: 'u1', role: 'APPROVER' });
    const alerts = TestBed.inject(Alerts);
    alerts.start();
    alerts.start();
    changes.next(submitted);
    await settle();
    expect(toast).toHaveBeenCalledTimes(1);

    alerts.stop();
    changes.next(submitted);
    await settle();
    expect(toast).toHaveBeenCalledTimes(1);

    alerts.start();
    changes.next(submitted);
    await settle();
    expect(toast).toHaveBeenCalledTimes(2);
  });

  it('writes in the language the interface has now, not the one it had when it started', async () => {
    user.set({ id: 'u1', role: 'ADMIN' });
    TestBed.inject(Alerts).start();
    TestBed.inject(I18n).setLang('en');

    changes.next(alert('BYPASS'));
    await settle();

    expect(toast).toHaveBeenCalledWith(expect.objectContaining({ title: 'Approved by bypass: Alış emri, GARAN' }));
  });
});
