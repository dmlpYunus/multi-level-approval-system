import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { Role } from '../../api/models';
import { I18n } from '../../core/i18n/i18n.service';
import { InboxStore } from './inbox.store';
import { email, inboxApp, sms } from './inbox.testing';
import { Body } from '../../ui/page.testing';

const ZONE = Intl.DateTimeFormat().resolvedOptions().timeZone;
const FAILED = { status: 500, statusText: 'Internal Server Error' };

describe('InboxStore', () => {
  const app = inboxApp();
  let backend: HttpTestingController;

  beforeEach(() => {
    vi.useFakeTimers();
    localStorage.setItem('mlas.lang', 'tr');
    app.user.set({ role: 'APPROVER' });
    app.setup.set(null);
    app.demo.set(true);
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), InboxStore, ...app.providers] });
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    try {
      backend.verify();
    } finally {
      TestBed.resetTestingModule();
      vi.useRealTimers();
    }
  });

  /** Lets what the answers started run to its end, and the time pass. */
  const pass = (ms = 0) => vi.advanceTimersByTimeAsync(ms);

  /** The store of a person, started: its effects have run. */
  function started(): InboxStore {
    const store = TestBed.inject(InboxStore);
    TestBed.tick();
    return store;
  }

  const call = (method: string, url: string): TestRequest => backend.expectOne(r => r.method === method && r.url === url);
  const none = (url: string) => expect(backend.match(r => r.url === url)).toHaveLength(0);

  async function answer(request: TestRequest, body: Body, status?: { status: number; statusText: string }): Promise<void> {
    request.flush(body, status);
    await pass();
  }

  /** The store with its counts loaded, and the box {@code box} open and loaded with {@code messages}. */
  async function opened(box: 'email' | 'sms', messages: ReturnType<typeof email>[], unread = { email: 2, sms: 1 }): Promise<InboxStore> {
    const store = started();
    await answer(call('GET', '/api/inbox/unread'), unread);
    store.show(box);
    await answer(call('GET', `/api/inbox/${box}`), messages);
    return store;
  }

  describe('the counts', () => {
    it('are loaded at the start and again on inbox and resync', async () => {
      const store = started();
      await answer(call('GET', '/api/inbox/unread'), { email: 2, sms: 1 });
      expect(store.unread()).toEqual({ email: 2, sms: 1 });

      app.changes.next({ kind: 'inbox' });
      await pass(150);
      await answer(call('GET', '/api/inbox/unread'), { email: 3, sms: 1 });
      expect(store.unread()).toEqual({ email: 3, sms: 1 });

      app.changes.next({ kind: 'resync' });
      await pass(150);
      await answer(call('GET', '/api/inbox/unread'), { email: 3, sms: 4 });
      expect(store.unread()).toEqual({ email: 3, sms: 4 });
    });

    it('start at none, and stay as they were when the server cannot be reached', async () => {
      const store = started();
      expect(store.unread()).toEqual({ email: 0, sms: 0 });
      await answer(call('GET', '/api/inbox/unread'), { email: 2, sms: 1 });

      app.changes.next({ kind: 'inbox' });
      await pass(150);
      await answer(call('GET', '/api/inbox/unread'), null, FAILED);

      expect(store.unread()).toEqual({ email: 2, sms: 1 });
    });

    it.each(['ADMIN', 'APPROVER'] as const)('are loaded for an %s', async role => {
      app.user.set({ role });

      expect(started().available()).toBe(true);
      await answer(call('GET', '/api/inbox/unread'), { email: 0, sms: 0 });
    });

    it.each<[string, () => void]>([
      ['a trader', () => app.user.set({ role: 'TRADER' as Role })],
      ['a requester', () => app.user.set({ role: 'REQUESTER' as Role })],
      ['nobody', () => app.user.set(null)],
      ['an installation without the demo data', () => app.demo.set(false)],
      ['an installation that has not said', () => app.demo.set(null)],
      ['a person with a step of the first login left', () => app.setup.set('PASSWORD')]
    ])('are not asked for, nor anything else of the box, for %s', async (_, change) => {
      change();

      const store = started();
      app.changes.next({ kind: 'inbox' });
      await pass(150);
      store.show('email');
      await pass();

      expect(store.available()).toBe(false);
      none('/api/inbox/unread');
    });

    it('are loaded once the first login is through', async () => {
      app.setup.set('CODE');
      const store = started();
      none('/api/inbox/unread');

      app.setup.set(null);
      TestBed.tick();
      await answer(call('GET', '/api/inbox/unread'), { email: 1, sms: 0 });

      expect(store.unread()).toEqual({ email: 1, sms: 0 });
    });
  });

  describe('a box', () => {
    it('is loaded when its drawer opens, newest first as the server gives it', async () => {
      const store = started();
      await answer(call('GET', '/api/inbox/unread'), { email: 2, sms: 0 });
      expect(store.list('email')()).toBeNull();

      store.show('email');
      await answer(call('GET', '/api/inbox/email'), [email('m2'), email('m1')]);

      expect(store.isOpen('email')).toBe(true);
      expect(store.list('email')()?.map(m => m.id)).toEqual(['m2', 'm1']);
      expect(store.list('sms')()).toBeNull();
    });

    it("is asked for in the screen's language and zone", async () => {
      const store = started();
      await answer(call('GET', '/api/inbox/unread'), { email: 0, sms: 0 });

      store.show('email');
      const request = call('GET', '/api/inbox/email');

      expect(request.request.params.get('lang')).toBe('tr');
      expect(request.request.params.get('zone')).toBe(ZONE);
      await answer(request, []);
    });

    it('is asked for again in the other language when the screen is switched, but only while it is open', async () => {
      const store = await opened('email', [email('m1')]);

      TestBed.inject(I18n).setLang('en');
      TestBed.tick();
      const again = call('GET', '/api/inbox/email');
      expect(again.request.params.get('lang')).toBe('en');
      await answer(again, [email('m1', { subject: 'Awaiting your approval: Order' })]);
      expect(store.list('email')()?.[0].subject).toBe('Awaiting your approval: Order');

      store.hide('email');
      TestBed.inject(I18n).setLang('tr');
      TestBed.tick();
      await pass();
      none('/api/inbox/email');
    });

    it('is loaded again on inbox while it is open, and the other box is not', async () => {
      const store = await opened('email', [email('m1')]);

      app.changes.next({ kind: 'inbox' });
      await pass(150);
      await answer(call('GET', '/api/inbox/unread'), { email: 3, sms: 0 });
      await answer(call('GET', '/api/inbox/email'), [email('m2'), email('m1')]);

      expect(store.list('email')()?.map(m => m.id)).toEqual(['m2', 'm1']);
      none('/api/inbox/sms');
    });

    it('is loaded again on resync while it is open', async () => {
      await opened('email', [email('m1')]);

      app.changes.next({ kind: 'resync' });
      await pass(150);
      await answer(call('GET', '/api/inbox/unread'), { email: 2, sms: 1 });
      await answer(call('GET', '/api/inbox/email'), [email('m1')]);
    });

    it('is forgotten when its drawer closes, and not loaded again on inbox', async () => {
      const store = await opened('email', [email('m1')]);

      store.hide('email');
      expect(store.isOpen('email')).toBe(false);
      expect(store.list('email')()).toBeNull();

      app.changes.next({ kind: 'inbox' });
      await pass(150);
      await answer(call('GET', '/api/inbox/unread'), { email: 3, sms: 0 });
      none('/api/inbox/email');
    });

    it('takes no answer that comes after its drawer closed', async () => {
      const store = started();
      await answer(call('GET', '/api/inbox/unread'), { email: 2, sms: 0 });
      store.show('email');
      const late = call('GET', '/api/inbox/email');

      store.hide('email');
      await answer(late, [email('m1')]);

      expect(store.list('email')()).toBeNull();
    });

    it('takes no answer in the language that was left, whatever order the answers come in', async () => {
      const store = started();
      await answer(call('GET', '/api/inbox/unread'), { email: 1, sms: 0 });
      store.show('email');
      const turkish = call('GET', '/api/inbox/email');

      TestBed.inject(I18n).setLang('en');
      TestBed.tick();
      const english = call('GET', '/api/inbox/email');
      await answer(english, [email('m1', { subject: 'Awaiting your approval: Order' })]);
      await answer(turkish, [email('m1', { subject: 'Onayınızı bekleyen talep: Emir' })]);

      expect(store.list('email')()?.[0].subject).toBe('Awaiting your approval: Order');
    });

    it('says it could not be loaded, and is loaded again when asked', async () => {
      const store = started();
      await answer(call('GET', '/api/inbox/unread'), { email: 1, sms: 0 });

      store.show('email');
      await answer(call('GET', '/api/inbox/email'), null, FAILED);
      expect(store.failed('email')()).toBe(true);
      expect(store.list('email')()).toBeNull();

      void store.load('email');
      await answer(call('GET', '/api/inbox/email'), [email('m1')]);
      expect(store.failed('email')()).toBe(false);
      expect(store.list('email')()).toHaveLength(1);
    });

    it('keeps what it shows when a later load fails', async () => {
      const store = await opened('email', [email('m1')]);

      app.changes.next({ kind: 'inbox' });
      await pass(150);
      await answer(call('GET', '/api/inbox/unread'), { email: 1, sms: 0 });
      await answer(call('GET', '/api/inbox/email'), null, FAILED);

      expect(store.list('email')()).toHaveLength(1);
    });
  });

  describe('reading', () => {
    it('an e-mail tells the server, marks it read in the list and counts again', async () => {
      const store = await opened('email', [email('m2'), email('m1', { read: true })]);

      const reading = store.readEmail('m2');
      await answer(call('POST', '/api/inbox/email/m2/read'), null);
      await answer(call('GET', '/api/inbox/unread'), { email: 1, sms: 1 });
      await reading;

      expect(store.list('email')()?.map(m => m.read)).toEqual([true, true]);
      expect(store.unread()).toEqual({ email: 1, sms: 1 });
    });

    it('an e-mail that is read already is not sent again', async () => {
      const store = await opened('email', [email('m1', { read: true })]);

      await store.readEmail('m1');

      none('/api/inbox/email/m1/read');
    });

    it('an e-mail the server cannot mark stays unread', async () => {
      const store = await opened('email', [email('m1')]);

      void store.readEmail('m1');
      await answer(call('POST', '/api/inbox/email/m1/read'), null, FAILED);

      expect(store.list('email')()?.[0].read).toBe(false);
    });

    it('every SMS is marked read once the phone shows them, and counted again', async () => {
      const store = started();
      await answer(call('GET', '/api/inbox/unread'), { email: 0, sms: 2 });

      store.show('sms');
      await answer(call('GET', '/api/inbox/sms'), [sms('s2'), sms('s1')]);
      await answer(call('POST', '/api/inbox/sms/read'), null);
      await answer(call('GET', '/api/inbox/unread'), { email: 0, sms: 0 });

      expect(store.list('sms')()?.map(m => m.read)).toEqual([true, true]);
      expect(store.unread().sms).toBe(0);
    });

    it('an SMS that comes while the phone is open is marked read too', async () => {
      const store = started();
      await answer(call('GET', '/api/inbox/unread'), { email: 0, sms: 1 });
      store.show('sms');
      await answer(call('GET', '/api/inbox/sms'), [sms('s1')]);
      await answer(call('POST', '/api/inbox/sms/read'), null);
      await answer(call('GET', '/api/inbox/unread'), { email: 0, sms: 0 });

      app.changes.next({ kind: 'inbox' });
      await pass(150);
      await answer(call('GET', '/api/inbox/unread'), { email: 0, sms: 1 });
      await answer(call('GET', '/api/inbox/sms'), [sms('s2'), sms('s1', { read: true })]);
      await answer(call('POST', '/api/inbox/sms/read'), null);
      await answer(call('GET', '/api/inbox/unread'), { email: 0, sms: 0 });

      expect(store.list('sms')()?.map(m => m.read)).toEqual([true, true]);
    });

    it('no SMS is marked read when there is none that is not', async () => {
      const store = started();
      await answer(call('GET', '/api/inbox/unread'), { email: 0, sms: 0 });

      store.show('sms');
      await answer(call('GET', '/api/inbox/sms'), [sms('s1', { read: true })]);

      none('/api/inbox/sms/read');
    });
  });
});
