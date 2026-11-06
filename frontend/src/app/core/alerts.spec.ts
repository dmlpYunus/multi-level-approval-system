import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Subject, of, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { ApprovalView, Role } from '../api/models';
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
  const user = signal<{ role: Role } | null>(null);
  const approval = vi.fn();
  const toast = vi.fn();
  const notice = vi.fn();

  /** A request whose deadline is 14:08 on the clock of whoever reads it. */
  const view = (title = 'Alış emri, GARAN') =>
    ({ id: 'r1', title, deadline: new Date(2026, 10, 7, 14, 8).toISOString() }) as ApprovalView;

  beforeEach(() => {
    localStorage.setItem('mlas.lang', 'tr');
    approval.mockReturnValue(of(view()));
    TestBed.configureTestingModule({
      providers: [
        { provide: Live, useValue: { changes } },
        { provide: Auth, useValue: { user } },
        { provide: Api, useValue: { approval } },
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
    toast.mockReset();
    notice.mockReset();
  });

  /** Starts the alerts of someone with {@code role}, and lets the live stream say {@code message}. */
  async function hear(role: Role, message: LiveMessage): Promise<void> {
    user.set({ role });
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

  it('says it in English when the interface does', async () => {
    localStorage.setItem('mlas.lang', 'en');

    await hear('APPROVER', submitted);

    expect(toast).toHaveBeenCalledWith({ title: 'New request: Alış emri, GARAN', detail: 'Deadline 14:08', open: '/approvals/r1' });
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
    user.set({ role: 'APPROVER' });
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
    user.set({ role });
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
    user.set({ role: 'APPROVER' });
    TestBed.inject(Alerts).start();
    changes.next(submitted);
    user.set({ role: 'ADMIN' });
    changes.next(alert('NO_APPROVER'));
    await settle();

    expect(approval).toHaveBeenCalledTimes(2);
    expect(toast).not.toHaveBeenCalled();
    expect(notice).not.toHaveBeenCalled();
  });

  it('shows nothing once the person has gone, for a request that was still being loaded', async () => {
    const loading = new Subject<ApprovalView>();
    approval.mockReturnValue(loading);
    user.set({ role: 'APPROVER' });
    const alerts = TestBed.inject(Alerts);
    alerts.start();
    changes.next(submitted);

    alerts.stop();
    loading.next(view());
    loading.complete();
    await settle();

    expect(toast).not.toHaveBeenCalled();
  });

  it('listens once, however often it is started, and no more once it has stopped', async () => {
    user.set({ role: 'APPROVER' });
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
    user.set({ role: 'ADMIN' });
    TestBed.inject(Alerts).start();
    TestBed.inject(I18n).setLang('en');

    changes.next(alert('BYPASS'));
    await settle();

    expect(toast).toHaveBeenCalledWith(expect.objectContaining({ title: 'Approved by bypass: Alış emri, GARAN' }));
  });
});
