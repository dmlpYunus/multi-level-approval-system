import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { providePrimeNG } from 'primeng/config';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { AdminSystem } from '../../api/models';
import { I18n } from '../../core/i18n/i18n.service';
import { Live } from '../../core/live.service';
import { RequestTypes } from '../../core/request-types';
import { Body, NO_GUARD, guardDelay, ROW_CODE, alerts, announced, answer, askAndFinish, buttonIn, buttonsIn, cellsOf, click, el, factsIn, field, finishers, headers, labelsIn, messagesIn, liveStub, onBackend, panel, quiet, rowOf, rows, screen, settle, show, submit, text, type } from '../../ui/page.testing';
import { SystemsPage } from './systems.page';
import { SystemsStore } from './systems.store';

const SYSTEMS = '/api/admin/systems';
const CREATED = { status: 201, statusText: 'Created' };
const CONFLICT = { status: 409, statusText: 'Conflict' };
const FAILED = { status: 500, statusText: 'Internal Server Error' };
const FORBIDDEN = { status: 403, statusText: 'Forbidden' };
/** The admin's code, as it is typed. */
const CODE = '482913';
const KEY = 'mlas_7Hk2VnQx9TzLp4RwB1cEa8YdUo3JfGm6SiXe0NtAqPw';
const SECRET = 'whsec_Zk3mV8qT1xRwN5pLc7YbHd2JfUe4SaGo9iXt6AuQnBE=';
const NEW_KEY = 'mlas_Qd4Wn8Lx2KzTp7VrB5cYa1HdUo9JfGm3SiXe6NtAeRb';
const NEW_SECRET = 'whsec_Ym9pD2xK5tRwN8vLc3QbHf7JgUe1SaZo4iXt0AuMnCE=';

const system = (fields: Partial<AdminSystem> = {}): AdminSystem => ({
  id: 's1', name: 'Müşteri sistemi', requestTypeTr: 'Kredi limiti', requestTypeEn: 'Credit limit', code: 'credit-limit', webhookUrl: null, active: true,
  createdAt: '2026-11-05T09:00:00Z', demo: false, ...fields
});

/** The demo's own systems. */
const duyuru = system({ id: 's-duyuru', name: 'Duyuru sistemi', requestTypeTr: 'Toplu duyuru', requestTypeEn: 'Mass announcement', code: 'announcement', demo: true });
const magaza = system({ id: 's-magaza', name: 'Online mağaza', requestTypeTr: 'Fiyat değişikliği', requestTypeEn: 'Price change', code: 'price-change', demo: true });
/** Systems an admin connected: one with a webhook, one without, one that is closed. */
const musteri = system({ id: 's-musteri', name: 'Müşteri sistemi', requestTypeTr: 'Kredi limiti', requestTypeEn: 'Credit limit', code: 'credit-limit', webhookUrl: 'https://crm.sirket.com/hooks/approval' });
const portal = system({ id: 's-portal', name: 'Portal', requestTypeTr: 'Erişim talebi', requestTypeEn: 'Access request', code: 'access-request' });
const eski = system({ id: 's-eski', name: 'Eski sistem', requestTypeTr: 'Sipariş iptali', requestTypeEn: 'Order cancellation', code: 'order-cancel', active: false });
/** The demo's list, in the order of the Turkish alphabet, which is the order the server sends it in. */
const IN_DEMO = [duyuru, musteri, magaza];
/** Real use: nothing is the demo's. */
const IN_REAL_USE = [eski, musteri, portal];

/** What the server answers to connecting a system. */
const ADDED = { system: musteri, key: KEY, webhookSecret: SECRET };

describe('SystemsPage', () => {
  let backend: HttpTestingController;
  let live: ReturnType<typeof liveStub>;

  beforeEach(() => {
    localStorage.setItem('mlas.lang', 'tr');
    // a browser that gives a clipboard, as every address that is secure does; the tests of one that does not take it away
    Object.defineProperty(navigator, 'clipboard', { configurable: true, value: { writeText: vi.fn().mockResolvedValue(undefined) } });
    TestBed.configureTestingModule({
      // the store's reload of the request types has its own spec: here it must not add a call to the ones a test expects
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting(), providePrimeNG({ theme: 'none' }), NO_GUARD,
        { provide: RequestTypes, useValue: { refresh: () => Promise.resolve() } }, { provide: Live, useValue: live = liveStub() }]
    });
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    try {
      backend.verify();
    } finally {
      // a test that left a call open fails once, and does not leave the module to fail the tests after it
      TestBed.resetTestingModule();
      vi.unstubAllGlobals();
      delete (navigator as { clipboard?: unknown }).clipboard;
      window.getSelection()?.removeAllRanges();
      sessionStorage.clear();
    }
  });

  const { call, reload: reloadFrom } = onBackend(() => backend);

  /** The screen, with the systems the server sends. */
  async function render(systems: AdminSystem[] = IN_DEMO): Promise<ComponentFixture<SystemsPage>> {
    const fixture = TestBed.createComponent(SystemsPage);
    fixture.detectChanges();
    backend.expectOne(SYSTEMS).flush(systems);
    await show(fixture);
    return fixture;
  }

  /** The one-time values a panel shows, each with its label. */
  const secretsIn = (scope: Element | null) => Array.from(scope?.querySelectorAll('g-secret-once .pair') ?? []).map(pair => text(pair));
  const addButton = (fixture: ComponentFixture<unknown>) => el(fixture).querySelector('button[data-focus="add"]') as HTMLButtonElement;

  const NEW_SYSTEM = {
    name: 'Müşteri sistemi', requestTypeTr: 'Kredi limiti', requestTypeEn: 'Credit limit', code: 'credit-limit', webhook: 'https://crm.sirket.com/hooks/approval', adminCode: CODE
  };

  /** Opens the form to connect a system, unless it is open, and fills it as an admin would, the admin's code last. */
  function fillAdd(fixture: ComponentFixture<unknown>, values: Partial<typeof NEW_SYSTEM> = {}): void {
    if (!panel(fixture)) click(fixture, addButton(fixture));
    const v = { ...NEW_SYSTEM, ...values };
    type(fixture, 'sf-name', v.name);
    type(fixture, 'sf-type-tr', v.requestTypeTr);
    type(fixture, 'sf-type-en', v.requestTypeEn);
    type(fixture, 'sf-code', v.code);
    type(fixture, 'sf-webhook', v.webhook);
    type(fixture, 'sf-admin-code', v.adminCode);
  }

  /** The list the screen loads again after a change, which the server answers with {@code systems}. */
  const reload = (fixture: ComponentFixture<unknown>, systems: AdminSystem[]) => reloadFrom(fixture, SYSTEMS, systems);

  /** Answers the add that is on its way as the server does, and the list that is loaded after it. */
  async function finishAdd(fixture: ComponentFixture<unknown>, added: Body = ADDED, list: AdminSystem[] = IN_DEMO): Promise<void> {
    await answer(call('POST', SYSTEMS), added, CREATED);
    await reload(fixture, list);
  }

  /** Renews the key of the row of {@code name}, with the buttons it has in the language of the screen, and answers as the server does, with the list after it. */
  async function renew(fixture: ComponentFixture<unknown>, name: string, id: string, list: AdminSystem[], words = ['Anahtarı yenile', 'Yenilemeyi tamamla']): Promise<void> {
    askAndFinish(fixture, () => rowOf(fixture, name), words[0], words[1], CODE);
    await answer(call('POST', `${SYSTEMS}/${id}/renew-key`), { key: NEW_KEY, webhookSecret: NEW_SECRET });
    await reload(fixture, list);
  }

  describe('the list', () => {
    it('is headed Bağlı sistemler, and lists every system with its details, in the order the server sends', async () => {
      const fixture = await render();

      expect(text(el(fixture).querySelector('h1'))).toBe('Bağlı sistemler');
      expect(headers(fixture)).toEqual(['Ad', 'Talep türü', 'Kod', 'Webhook', 'Durum', 'İşlem']);
      expect(rows(fixture).map(row => row.slice(0, 5))).toEqual([
        ['Duyuru sistemi', 'Toplu duyuru', 'announcement', '–', 'Etkin'],
        ['Müşteri sistemi', 'Kredi limiti', 'credit-limit', 'https://crm.sirket.com/hooks/approval', 'Etkin'],
        ['Online mağaza', 'Fiyat değişikliği', 'price-change', '–', 'Etkin']
      ]);
    });

    it('shows the request type as it was recorded, and what a column cuts short in full on hover', async () => {
      const longCode = 'customer-credit-limit-increase-approval';
      const long = 'https://crm.sirket.com/hooks/approval/with/a/path/that/is/long/enough/to/be/cut/short/by/the/column';
      const fixture = await render([system({ requestTypeTr: 'Fiyat DEĞİŞİKLİĞİ', code: longCode, webhookUrl: long })]);

      expect(rows(fixture)[0].slice(1, 4)).toEqual(['Fiyat DEĞİŞİKLİĞİ', longCode, long]);
      const titles = Array.from(rowOf(fixture, 'Müşteri sistemi').querySelectorAll('td')).map(td => td.getAttribute('title'));
      expect(titles.slice(0, 4)).toEqual(['Müşteri sistemi', 'Fiyat DEĞİŞİKLİĞİ', longCode, long]);
    });

    it('shows the name in the language of the screen, and the other one when that one is missing', async () => {
      const fixture = await render([
        system({ id: 'a', name: 'A', requestTypeTr: 'Yalnız Türkçe', requestTypeEn: null, code: 'aa' }),
        system({ id: 'b', name: 'B', requestTypeTr: null, requestTypeEn: 'English only', code: 'bb' }),
        system({ id: 'c', name: 'C', requestTypeTr: 'Fiyat değişikliği', requestTypeEn: 'Price change', code: 'cc' })
      ]);

      expect(rows(fixture).map(row => row[1])).toEqual(['Yalnız Türkçe', 'English only', 'Fiyat değişikliği']);

      TestBed.inject(I18n).setLang('en');
      fixture.detectChanges();
      expect(rows(fixture).map(row => row[1])).toEqual(['Yalnız Türkçe', 'English only', 'Price change']);
    });

    it('says Kapalı for a closed system', async () => {
      const fixture = await render(IN_REAL_USE);

      expect(rows(fixture).map(row => row[4])).toEqual(['Kapalı', 'Etkin', 'Etkin']);
    });

    it('keeps the order of the server, not an order of its own', async () => {
      const fixture = await render([system({ id: 'z', name: 'Zeta' }), system({ id: 'a', name: 'Ayşe' }), system({ id: 'c', name: 'Çağla' })]);

      expect(rows(fixture).map(row => row[0])).toEqual(['Zeta', 'Ayşe', 'Çağla']);
    });

    it('shows the list that was asked for last, whichever answer comes last', async () => {
      const fixture = await render();
      const store = fixture.debugElement.injector.get(SystemsStore);

      void store.load();
      void store.load();
      await settle();
      const [older, newer] = backend.match(r => r.method === 'GET' && r.url === SYSTEMS);
      newer.flush([portal]);
      older.flush(IN_DEMO);
      await show(fixture);

      expect(rows(fixture).map(row => row[0])).toEqual(['Portal']);
    });

    it('says when the systems cannot be loaded, not that there are none, and loads them again on request', async () => {
      const fixture = TestBed.createComponent(SystemsPage);
      fixture.detectChanges();
      backend.expectOne(SYSTEMS).flush(null, FAILED);
      await show(fixture);

      expect(el(fixture).querySelector('table')).toBeNull();
      expect(alerts(el(fixture))).toEqual(['Bilgiler alınamadı. Tekrar dene']);

      click(fixture, buttonIn(el(fixture), 'Tekrar dene'));
      await settle();
      backend.expectOne(SYSTEMS).flush(IN_DEMO);
      await show(fixture);

      expect(alerts(el(fixture))).toEqual([]);
      expect(rows(fixture)).toHaveLength(3);
    });

    it('asks for the systems again after a change', async () => {
      const fixture = await render();

      askAndFinish(fixture, () => rowOf(fixture, 'Müşteri sistemi'), 'Kapat', 'Kapatmayı tamamla');
      await answer(call('POST', `${SYSTEMS}/s-musteri/close`), null);
      await reload(fixture, [duyuru, { ...musteri, active: false }, magaza]);

      expect(rows(fixture)[1][4]).toBe('Kapalı');
    });
  });

  describe('the live stream', () => {
    it('loads the list again on a message about systems and on no other', async () => {
      const fixture = await render([duyuru, magaza]);

      (['users', 'policies', 'types'] as const).forEach(kind => live.send({ kind }));
      await quiet();
      backend.expectNone(SYSTEMS);

      live.send({ kind: 'systems' });
      await quiet();
      backend.expectOne(SYSTEMS).flush([duyuru, musteri, magaza]);
      await show(fixture);

      expect(rows(fixture).map(row => row[0])).toEqual(['Duyuru sistemi', 'Müşteri sistemi', 'Online mağaza']);
    });

    it('leaves the form to connect a system, and what is typed in it, as it is', async () => {
      const fixture = await render([duyuru]);
      fillAdd(fixture);

      live.send({ kind: 'systems' });
      await quiet();
      backend.expectOne(SYSTEMS).flush([duyuru, magaza]);
      await show(fixture);

      expect(panel(fixture)).not.toBeNull();
      expect(field(fixture, 'sf-name').value).toBe(NEW_SYSTEM.name);
      expect(field(fixture, 'sf-code').value).toBe(NEW_SYSTEM.code);
      expect(rows(fixture).map(row => row[0])).toEqual(['Duyuru sistemi', 'Online mağaza']);
    });

    it('leaves the key that is on the screen where it is', async () => {
      const fixture = await render([duyuru]);
      fillAdd(fixture);
      click(fixture, submit(fixture));
      await finishAdd(fixture, ADDED, [duyuru, musteri]);
      const shown = secretsIn(panel(fixture));
      expect(shown.join(' ')).toContain(KEY);

      live.send({ kind: 'systems' });
      await quiet();
      backend.expectOne(SYSTEMS).flush([duyuru, musteri, magaza]);
      await show(fixture);

      expect(secretsIn(panel(fixture))).toEqual(shown);
      expect(rows(fixture).map(row => row[0])).toEqual(['Duyuru sistemi', 'Müşteri sistemi', 'Online mağaza']);
    });

    it('leaves the form of a row being changed with what is typed in it, also when the row is gone from the list', async () => {
      const fixture = await render([duyuru, portal]);
      click(fixture, buttonIn(rowOf(fixture, 'Portal'), 'Düzenle'));
      type(fixture, 'sf-name', 'Portal Yeni');

      live.send({ kind: 'systems' });
      await quiet();
      backend.expectOne(SYSTEMS).flush([duyuru]);
      await show(fixture);

      expect(rows(fixture).map(row => row[0])).toEqual(['Duyuru sistemi']);
      expect(panel(fixture)).not.toBeNull();
      expect(field(fixture, 'sf-name').value).toBe('Portal Yeni');
    });
  });

  describe('the demo\'s own systems', () => {
    it('offer no change, no new key, closing or opening, and say Demo sistemi instead', async () => {
      const fixture = await render();

      for (const name of ['Duyuru sistemi', 'Online mağaza']) {
        const row = rowOf(fixture, name);
        expect(buttonsIn(row), name).toEqual([]);
        expect(text(row.querySelector('td:last-child')), name).toBe('Demo sistemi');
      }
    });

    it('leave a system that an admin connected its buttons', async () => {
      const fixture = await render();

      const row = rowOf(fixture, 'Müşteri sistemi');

      expect(buttonsIn(row)).toEqual(['Düzenle Müşteri sistemi', 'Anahtarı yenile Müşteri sistemi', 'Kapat Müşteri sistemi']);
      expect(text(row)).not.toContain('Demo sistemi');
    });

    it('are Demo system in English', async () => {
      localStorage.setItem('mlas.lang', 'en');

      const fixture = await render();

      expect(text(rowOf(fixture, 'Online mağaza').querySelector('td:last-child'))).toBe('Demo system');
      expect(buttonsIn(rowOf(fixture, 'Müşteri sistemi'))).toEqual(['Edit Müşteri sistemi', 'Renew key Müşteri sistemi', 'Close Müşteri sistemi']);
    });
  });

  describe('closing and opening', () => {
    it('asks before it closes: Kapat posts nothing, and gives way to what finishes it and what gives it up, which name the system', async () => {
      const fixture = await render();
      const row = () => rowOf(fixture, 'Müşteri sistemi');

      click(fixture, buttonIn(row(), 'Kapat'));

      backend.expectNone(`${SYSTEMS}/s-musteri/close`);
      expect(buttonsIn(row())).toEqual(['Düzenle Müşteri sistemi', 'Anahtarı yenile Müşteri sistemi', 'Kapatmayı tamamla Müşteri sistemi', 'Vazgeç Müşteri sistemi']);
      expect(document.activeElement).toBe(buttonIn(row(), 'Kapatmayı tamamla'));
    });

    it('posts when Kapatmayı tamamla is pressed, and the row shows Kapalı and Yeniden aç', async () => {
      const fixture = await render();
      const row = () => rowOf(fixture, 'Müşteri sistemi');

      askAndFinish(fixture, row, 'Kapat', 'Kapatmayı tamamla');
      const sent = call('POST', `${SYSTEMS}/s-musteri/close`);
      expect(sent.request.body).toBeNull();
      await answer(sent, null);
      await reload(fixture, [duyuru, { ...musteri, active: false }, magaza]);

      expect(cellsOf(row())[4]).toBe('Kapalı');
      expect(buttonsIn(row())).toEqual(['Düzenle Müşteri sistemi', 'Anahtarı yenile Müşteri sistemi', 'Yeniden aç Müşteri sistemi']);
    });

    it('posts nothing when Vazgeç is pressed, and gives the cursor back to Kapat', async () => {
      const fixture = await render();
      const row = () => rowOf(fixture, 'Müşteri sistemi');
      click(fixture, buttonIn(row(), 'Kapat'));

      click(fixture, buttonIn(row(), 'Vazgeç'));

      backend.expectNone(r => r.method === 'POST');
      expect(buttonsIn(row())).toEqual(['Düzenle Müşteri sistemi', 'Anahtarı yenile Müşteri sistemi', 'Kapat Müşteri sistemi']);
      expect(document.activeElement).toBe(buttonIn(row(), 'Kapat'));
    });

    it('asks one question at a time: another action, or a panel, takes the open one back', async () => {
      const fixture = await render(IN_REAL_USE);
      const asked = () => finishers(fixture, 'tamamla');

      click(fixture, buttonIn(rowOf(fixture, 'Müşteri sistemi'), 'Kapat'));
      expect(asked()).toEqual(['Kapatmayı tamamla Müşteri sistemi']);
      click(fixture, buttonIn(rowOf(fixture, 'Portal'), 'Anahtarı yenile'));
      expect(asked()).toEqual(['Yenilemeyi tamamla Portal']);
      click(fixture, buttonIn(rowOf(fixture, 'Portal'), 'Düzenle'));
      expect(asked()).toEqual([]);

      click(fixture, buttonIn(rowOf(fixture, 'Portal'), 'Anahtarı yenile'));
      expect(asked()).toEqual(['Yenilemeyi tamamla Portal']);
      click(fixture, addButton(fixture));
      expect(asked()).toEqual([]);

      click(fixture, buttonIn(rowOf(fixture, 'Müşteri sistemi'), 'Kapat'));
      expect(asked()).toEqual(['Kapatmayı tamamla Müşteri sistemi']);
      click(fixture, buttonIn(rowOf(fixture, 'Eski sistem'), 'Yeniden aç'));
      expect(asked()).toEqual(['Yeniden açmayı tamamla Eski sistem']);
      click(fixture, buttonIn(rowOf(fixture, 'Müşteri sistemi'), 'Kapat'));
      expect(asked()).toEqual(['Kapatmayı tamamla Müşteri sistemi']);
    });

    it('asks for the admin\'s code before it opens a system again: Yeniden aç posts nothing, and its question takes the code', async () => {
      const fixture = await render([{ ...musteri, active: false }, magaza]);
      const row = () => rowOf(fixture, 'Müşteri sistemi');

      click(fixture, buttonIn(row(), 'Yeniden aç'));

      backend.expectNone(`${SYSTEMS}/s-musteri/reopen`);
      expect(buttonsIn(row())).toEqual(['Düzenle Müşteri sistemi', 'Anahtarı yenile Müşteri sistemi', 'Yeniden açmayı tamamla Müşteri sistemi', 'Vazgeç Müşteri sistemi']);
      expect(document.activeElement).toBe(field(fixture, ROW_CODE));
      expect(buttonIn(row(), 'Yeniden açmayı tamamla')!.disabled).toBe(true);
    });

    it('posts the opening with the admin\'s code in the header, and the row is Etkin again', async () => {
      const fixture = await render([{ ...musteri, active: false }, magaza]);

      askAndFinish(fixture, () => rowOf(fixture, 'Müşteri sistemi'), 'Yeniden aç', 'Yeniden açmayı tamamla', CODE);
      const sent = call('POST', `${SYSTEMS}/s-musteri/reopen`);
      expect(sent.request.headers.get('X-One-Time-Code')).toBe(CODE);
      expect(sent.request.body).toBeNull();
      await answer(sent, null);
      await reload(fixture, [musteri, magaza]);

      expect(cellsOf(rowOf(fixture, 'Müşteri sistemi'))[4]).toBe('Etkin');
      expect(buttonsIn(rowOf(fixture, 'Müşteri sistemi'))).toEqual(['Düzenle Müşteri sistemi', 'Anahtarı yenile Müşteri sistemi', 'Kapat Müşteri sistemi']);
      expect(announced(fixture)).toBe('Müşteri sistemi: Etkin');
      expect(document.activeElement).toBe(buttonIn(rowOf(fixture, 'Müşteri sistemi'), 'Kapat'));
    });

    it('keeps the question of an opening open when the code is turned down, and says why under the field', async () => {
      const fixture = await render([{ ...musteri, active: false }, magaza]);
      const row = () => rowOf(fixture, 'Müşteri sistemi');

      askAndFinish(fixture, row, 'Yeniden aç', 'Yeniden açmayı tamamla', CODE);
      await answer(call('POST', `${SYSTEMS}/s-musteri/reopen`), { violation: 'CODE_REFUSED' }, FORBIDDEN);
      fixture.detectChanges();

      expect(text(row().querySelector('#row-admin-code-error'))).toBe('Kod kabul edilmedi.');
      expect(cellsOf(row())[4]).toBe('Kapalı');
      expect(field(fixture, ROW_CODE).value).toBe('');
      expect(document.activeElement).toBe(field(fixture, ROW_CODE));

      type(fixture, ROW_CODE, '135790');
      click(fixture, buttonIn(row(), 'Yeniden açmayı tamamla'));
      const again = call('POST', `${SYSTEMS}/s-musteri/reopen`);
      expect(again.request.headers.get('X-One-Time-Code')).toBe('135790');
      await answer(again, null);
      await reload(fixture, [musteri, magaza]);
    });

    it('says until when code entry is closed, under the field of the question', async () => {
      vi.useFakeTimers({ toFake: ['Date'] });
      vi.setSystemTime(new Date(2026, 11, 9, 14, 10));
      try {
        const fixture = await render([{ ...musteri, active: false }, magaza]);
        const row = () => rowOf(fixture, 'Müşteri sistemi');

        askAndFinish(fixture, row, 'Yeniden aç', 'Yeniden açmayı tamamla', CODE);
        await answer(call('POST', `${SYSTEMS}/s-musteri/reopen`), { violation: 'CODE_LOCKED', lockedUntil: new Date(2026, 11, 9, 14, 35).toISOString() },
          { status: 429, statusText: 'Too Many Requests' });
        fixture.detectChanges();

        expect(text(row().querySelector('#row-admin-code-error'))).toBe('Kod girişi kapalı. Açılış saati: 14:35.');
        expect(field(fixture, ROW_CODE).value).toBe(CODE);
      } finally {
        vi.useRealTimers();
      }
    });

    it('puts the cursor on the button the row has now, which the one pressed gave way to', async () => {
      const fixture = await render();
      askAndFinish(fixture, () => rowOf(fixture, 'Müşteri sistemi'), 'Kapat', 'Kapatmayı tamamla');
      await answer(call('POST', `${SYSTEMS}/s-musteri/close`), null);
      await reload(fixture, [duyuru, { ...musteri, active: false }, magaza]);

      expect(document.activeElement).toBe(buttonIn(rowOf(fixture, 'Müşteri sistemi'), 'Yeniden aç'));
    });

    it('tells a screen reader how the row ended up', async () => {
      const fixture = await render();
      expect(announced(fixture)).toBe('');

      askAndFinish(fixture, () => rowOf(fixture, 'Müşteri sistemi'), 'Kapat', 'Kapatmayı tamamla');
      await answer(call('POST', `${SYSTEMS}/s-musteri/close`), null);
      await reload(fixture, [duyuru, { ...musteri, active: false }, magaza]);

      expect(announced(fixture)).toBe('Müşteri sistemi: Kapalı');
    });

    it('does not finish what it asked within 400 ms of the question, and does from 400 ms on', async () => {
      guardDelay.ms = 400;
      vi.useFakeTimers({ toFake: ['Date'] });
      try {
        const fixture = await render();
        click(fixture, buttonIn(rowOf(fixture, 'Müşteri sistemi'), 'Kapat'));
        const finish = () => buttonIn(rowOf(fixture, 'Müşteri sistemi'), 'Kapatmayı tamamla')!;

        vi.advanceTimersByTime(399);
        click(fixture, finish());
        backend.expectNone(`${SYSTEMS}/s-musteri/close`);

        vi.advanceTimersByTime(1);
        click(fixture, finish());
        call('POST', `${SYSTEMS}/s-musteri/close`);
      } finally {
        guardDelay.ms = 0;
        vi.useRealTimers();
      }
    });

    it('sends nothing twice while the first is on its way', async () => {
      const fixture = await render();
      click(fixture, buttonIn(rowOf(fixture, 'Müşteri sistemi'), 'Kapat'));
      const finish = buttonIn(rowOf(fixture, 'Müşteri sistemi'), 'Kapatmayı tamamla')!;

      // both presses come before the screen has drawn the first one's effect
      finish.click();
      finish.click();
      fixture.detectChanges();

      const sent = backend.match(`${SYSTEMS}/s-musteri/close`);
      expect(sent).toHaveLength(1);
      expect(buttonIn(rowOf(fixture, 'Müşteri sistemi'), 'Kapat')!.disabled).toBe(true);
      sent[0].flush(null);
      await settle();
      await reload(fixture, IN_DEMO);
    });

    it('says in its own words why a demo system cannot be closed, and not in the server\'s', async () => {
      const fixture = await render(IN_REAL_USE);

      askAndFinish(fixture, () => rowOf(fixture, 'Müşteri sistemi'), 'Kapat', 'Kapatmayı tamamla');
      await answer(call('POST', `${SYSTEMS}/s-musteri/close`), { reason: 'DEMO_DATA', detail: 'Not available with the demo data.', status: 409 }, CONFLICT);
      fixture.detectChanges();

      expect(alerts(el(fixture))).toEqual(['Müşteri sistemi: Demo verisi açıkken bu işlem yapılamaz.']);
      expect(text(el(fixture))).not.toContain('Not available with the demo data.');
      // nothing changed: the row is open, the question is gone, and the button that was pressed is there to press again
      expect(cellsOf(rowOf(fixture, 'Müşteri sistemi'))[4]).toBe('Etkin');
      expect(finishers(fixture, 'tamamla')).toEqual([]);
      expect(document.activeElement).toBe(buttonIn(rowOf(fixture, 'Müşteri sistemi'), 'Kapat'));
    });

    it('says only that the action failed when the server names no reason it knows, and never repeats its English', async () => {
      const fixture = await render();

      askAndFinish(fixture, () => rowOf(fixture, 'Müşteri sistemi'), 'Kapat', 'Kapatmayı tamamla');
      await answer(call('POST', `${SYSTEMS}/s-musteri/close`), { reason: 'SOMETHING_NEW', detail: 'Something new happened.', status: 409 }, CONFLICT);
      fixture.detectChanges();

      expect(alerts(el(fixture))).toEqual(['Müşteri sistemi: İşlem yapılamadı.']);
      expect(text(el(fixture))).not.toContain('Something new happened.');
    });

    it('says the same when the server cannot be reached', async () => {
      const fixture = await render();

      askAndFinish(fixture, () => rowOf(fixture, 'Müşteri sistemi'), 'Kapat', 'Kapatmayı tamamla');
      call('POST', `${SYSTEMS}/s-musteri/close`).error(new ProgressEvent('error'));
      await settle();
      fixture.detectChanges();

      expect(alerts(el(fixture))).toEqual(['Müşteri sistemi: İşlem yapılamadı.']);
    });

    it('takes the message away when the next action starts', async () => {
      const fixture = await render();
      askAndFinish(fixture, () => rowOf(fixture, 'Müşteri sistemi'), 'Kapat', 'Kapatmayı tamamla');
      await answer(call('POST', `${SYSTEMS}/s-musteri/close`), null, FAILED);
      fixture.detectChanges();
      expect(alerts(el(fixture))).toHaveLength(1);

      askAndFinish(fixture, () => rowOf(fixture, 'Müşteri sistemi'), 'Kapat', 'Kapatmayı tamamla');

      expect(alerts(el(fixture))).toEqual([]);
      await answer(call('POST', `${SYSTEMS}/s-musteri/close`), null);
      await reload(fixture, IN_DEMO);
    });
  });

  describe('renewing the key', () => {
    it('asks before it renews: Anahtarı yenile posts nothing, and gives way to what finishes it and what gives it up, which name the system', async () => {
      const fixture = await render();
      const row = () => rowOf(fixture, 'Müşteri sistemi');

      click(fixture, buttonIn(row(), 'Anahtarı yenile'));

      backend.expectNone(`${SYSTEMS}/s-musteri/renew-key`);
      expect(buttonsIn(row())).toEqual(['Düzenle Müşteri sistemi', 'Yenilemeyi tamamla Müşteri sistemi', 'Vazgeç Müşteri sistemi', 'Kapat Müşteri sistemi']);
      // the renewal asks for the admin's code, which is typed first
      expect(labelsIn(row())).toEqual(['Doğrulama kodu']);
      expect(document.activeElement).toBe(field(fixture, ROW_CODE));
      expect(buttonIn(row(), 'Yenilemeyi tamamla')!.disabled).toBe(true);
    });

    it('posts the renewal with the admin\'s code in the header, and nothing in the body', async () => {
      const fixture = await render();

      askAndFinish(fixture, () => rowOf(fixture, 'Müşteri sistemi'), 'Anahtarı yenile', 'Yenilemeyi tamamla', '482 913');

      const sent = call('POST', `${SYSTEMS}/s-musteri/renew-key`);
      expect(sent.request.headers.get('X-One-Time-Code')).toBe(CODE);
      expect(sent.request.body).toBeNull();
      await answer(sent, { key: NEW_KEY, webhookSecret: NEW_SECRET });
      await reload(fixture, IN_DEMO);
      expect(field(fixture, ROW_CODE)).toBeNull();
    });

    it.each([
      ['not accepted', { violation: 'CODE_REFUSED' }, FORBIDDEN, 'Kod kabul edilmedi.', ''],
      ['used before', { violation: 'CODE_USED' }, FORBIDDEN, 'Bu kod kullanıldı. Sıradaki kodu girin.', ''],
      ['turned down while code entry is closed', { violation: 'CODE_LOCKED' }, { status: 429, statusText: 'Too Many Requests' }, 'Çok sayıda hatalı kod girildi. Bir süre sonra yeniden deneyin.', CODE]
    ])('keeps the question open when the code was %s, says so under the field, shows no panel, and puts the cursor in the box', async (_, body, status, said, left) => {
      const fixture = await render();
      const row = () => rowOf(fixture, 'Müşteri sistemi');

      askAndFinish(fixture, row, 'Anahtarı yenile', 'Yenilemeyi tamamla', CODE);
      await answer(call('POST', `${SYSTEMS}/s-musteri/renew-key`), body, status);
      fixture.detectChanges();

      expect(alerts(el(fixture))).toEqual([said]);
      expect(text(row().querySelector('#row-admin-code-error'))).toBe(said);
      expect(field(fixture, ROW_CODE).value).toBe(left);
      expect(document.activeElement).toBe(field(fixture, ROW_CODE));
      expect(buttonsIn(row())).toContain('Yenilemeyi tamamla Müşteri sistemi');
      expect(panel(fixture)).toBeNull();
    });

    it('posts nothing when Vazgeç is pressed, and gives the cursor back to Anahtarı yenile', async () => {
      const fixture = await render();
      const row = () => rowOf(fixture, 'Müşteri sistemi');
      click(fixture, buttonIn(row(), 'Anahtarı yenile'));

      click(fixture, buttonIn(row(), 'Vazgeç'));

      backend.expectNone(r => r.method === 'POST');
      expect(buttonsIn(row())).toEqual(['Düzenle Müşteri sistemi', 'Anahtarı yenile Müşteri sistemi', 'Kapat Müşteri sistemi']);
      expect(document.activeElement).toBe(buttonIn(row(), 'Anahtarı yenile'));
    });

    it('shows the new key and the new secret after Yenilemeyi tamamla, and no longer once the panel is closed', async () => {
      const fixture = await render();
      const store = fixture.debugElement.injector.get(SystemsStore);

      askAndFinish(fixture, () => rowOf(fixture, 'Müşteri sistemi'), 'Anahtarı yenile', 'Yenilemeyi tamamla', CODE);
      const sent = call('POST', `${SYSTEMS}/s-musteri/renew-key`);
      expect(sent.request.body).toBeNull();
      await answer(sent, { key: NEW_KEY, webhookSecret: NEW_SECRET });
      await reload(fixture, IN_DEMO);

      expect(text(panel(fixture)!.querySelector('h2'))).toBe('Anahtar yenilendi');
      expect(factsIn(panel(fixture))).toEqual({ 'Ad': 'Müşteri sistemi', 'Kod': 'credit-limit' });
      expect(secretsIn(panel(fixture))).toEqual([`Sistem anahtarı: ${NEW_KEY}`, `Webhook imza sırrı: ${NEW_SECRET}`]);
      expect(text(panel(fixture)!.querySelector('.note'))).toBe('Bu değerler bir daha gösterilmez.');
      expect(buttonsIn(panel(fixture)!)).toEqual(['Kopyala Sistem anahtarı', 'Kopyala Webhook imza sırrı', 'Kapat']);
      expect(document.activeElement).toBe(panel(fixture));

      click(fixture, buttonIn(panel(fixture), 'Kapat'));

      expect(panel(fixture)).toBeNull();
      for (const secret of [NEW_KEY, NEW_SECRET]) {
        expect(el(fixture).innerHTML).not.toContain(secret);
        expect(JSON.stringify(store.systems())).not.toContain(secret);
        expect(JSON.stringify({ ...localStorage })).not.toContain(secret);
        expect(JSON.stringify({ ...sessionStorage })).not.toContain(secret);
      }
      // and the cursor is back on the button that asked
      expect(document.activeElement).toBe(buttonIn(rowOf(fixture, 'Müşteri sistemi'), 'Anahtarı yenile'));
    });

    it('shows the new pair as soon as the renewal is answered, before the list is loaded again', async () => {
      const fixture = await render();
      askAndFinish(fixture, () => rowOf(fixture, 'Müşteri sistemi'), 'Anahtarı yenile', 'Yenilemeyi tamamla', CODE);

      await answer(call('POST', `${SYSTEMS}/s-musteri/renew-key`), { key: NEW_KEY, webhookSecret: NEW_SECRET });
      fixture.detectChanges();

      // the list is asked for, and has not answered
      const list = call('GET', SYSTEMS);
      expect(text(panel(fixture)!.querySelector('h2'))).toBe('Anahtar yenilendi');
      expect(secretsIn(panel(fixture))).toEqual([`Sistem anahtarı: ${NEW_KEY}`, `Webhook imza sırrı: ${NEW_SECRET}`]);
      list.flush(IN_DEMO);
      await show(fixture);
      expect(secretsIn(panel(fixture))).toEqual([`Sistem anahtarı: ${NEW_KEY}`, `Webhook imza sırrı: ${NEW_SECRET}`]);
    });

    it('offers nothing that would replace the screen while the renewal is on its way: Sistem bağla and every button of the rows are off', async () => {
      const fixture = await render(IN_REAL_USE);

      askAndFinish(fixture, () => rowOf(fixture, 'Müşteri sistemi'), 'Anahtarı yenile', 'Yenilemeyi tamamla', CODE);

      const off = (button: HTMLButtonElement | undefined) => button?.disabled;
      expect(off(addButton(fixture))).toBe(true);
      for (const name of ['Düzenle', 'Anahtarı yenile', 'Kapat']) expect(off(buttonIn(rowOf(fixture, 'Portal'), name)), name).toBe(true);
      expect(off(buttonIn(rowOf(fixture, 'Eski sistem'), 'Yeniden aç'))).toBe(true);
      backend.match(r => r.method === 'POST')[0].flush({ key: NEW_KEY, webhookSecret: NEW_SECRET });
      await settle();
      await reload(fixture, IN_REAL_USE);
      // and the screen is as it was once the answer has come
      expect(off(buttonIn(rowOf(fixture, 'Portal'), 'Düzenle'))).toBe(false);
      expect(off(addButton(fixture))).toBe(false);
    });

    it('lets nothing replace the screen while the renewal is on its way, however fast it is pressed: Sistem bağla, Düzenle, and the actions of the rows', async () => {
      const fixture = await render(IN_REAL_USE);
      click(fixture, buttonIn(rowOf(fixture, 'Müşteri sistemi'), 'Anahtarı yenile'));
      type(fixture, ROW_CODE, CODE);
      // the buttons are taken before the finishing press: the screen has not drawn that the renewal is on its way, so they are still on, and only the guards of the code stand in the way
      const finish = buttonIn(rowOf(fixture, 'Müşteri sistemi'), 'Yenilemeyi tamamla')!;
      const others = [addButton(fixture), buttonIn(rowOf(fixture, 'Portal'), 'Düzenle'), buttonIn(rowOf(fixture, 'Portal'), 'Anahtarı yenile'),
        buttonIn(rowOf(fixture, 'Portal'), 'Kapat'), buttonIn(rowOf(fixture, 'Eski sistem'), 'Yeniden aç')];

      finish.click();
      others.forEach(button => button!.click());
      fixture.detectChanges();

      expect(panel(fixture)).toBeNull();
      // the question of the renewal stays, off, for the next code if the server turns this one down; no other is asked
      expect(finishers(fixture, 'tamamla')).toEqual(['Yenilemeyi tamamla Müşteri sistemi']);
      expect(buttonIn(rowOf(fixture, 'Müşteri sistemi'), 'Yenilemeyi tamamla')!.disabled).toBe(true);
      // the renewal is the one call on its way
      const sent = backend.match(r => r.method !== 'GET');
      expect(sent.map(r => `${r.request.method} ${r.request.url}`)).toEqual([`POST ${SYSTEMS}/s-musteri/renew-key`]);
      sent[0].flush({ key: NEW_KEY, webhookSecret: NEW_SECRET });
      await settle();
      await reload(fixture, IN_REAL_USE);
    });

    it('renews the key of a closed system as well', async () => {
      const fixture = await render(IN_REAL_USE);
      expect(buttonsIn(rowOf(fixture, 'Eski sistem'))).toEqual(['Düzenle Eski sistem', 'Anahtarı yenile Eski sistem', 'Yeniden aç Eski sistem']);

      await renew(fixture, 'Eski sistem', 's-eski', IN_REAL_USE);

      expect(text(panel(fixture)!.querySelector('h2'))).toBe('Anahtar yenilendi');
      expect(factsIn(panel(fixture))['Ad']).toBe('Eski sistem');
    });

    it('copies each value, as it copies a first one', async () => {
      const writeText = vi.fn().mockResolvedValue(undefined);
      Object.defineProperty(navigator, 'clipboard', { configurable: true, value: { writeText } });
      const fixture = await render();
      await renew(fixture, 'Müşteri sistemi', 's-musteri', IN_DEMO);

      click(fixture, buttonIn(panel(fixture), 'Kopyala Webhook'));
      await settle();
      fixture.detectChanges();

      expect(writeText).toHaveBeenCalledExactlyOnceWith(NEW_SECRET);
      expect(buttonsIn(panel(fixture)!)).toEqual(['Kopyala Sistem anahtarı', 'Kopyalandı Webhook imza sırrı', 'Kapat']);
    });

    it('shows a new pair as not copied yet, when it replaces the one of the same system', async () => {
      const fixture = await render();
      fillAdd(fixture);
      click(fixture, submit(fixture));
      await finishAdd(fixture);
      click(fixture, buttonIn(panel(fixture), 'Kopyala Sistem anahtarı'));
      await settle();
      fixture.detectChanges();
      expect(buttonsIn(panel(fixture)!)).toEqual(['Kopyalandı Sistem anahtarı', 'Kopyala Webhook imza sırrı', 'Kapat']);

      await renew(fixture, 'Müşteri sistemi', 's-musteri', IN_DEMO);

      expect(text(panel(fixture)!.querySelector('h2'))).toBe('Anahtar yenilendi');
      expect(secretsIn(panel(fixture))).toEqual([`Sistem anahtarı: ${NEW_KEY}`, `Webhook imza sırrı: ${NEW_SECRET}`]);
      expect(buttonsIn(panel(fixture)!)).toEqual(['Kopyala Sistem anahtarı', 'Kopyala Webhook imza sırrı', 'Kapat']);
    });

    it('says in its own words what the server turned the renewal down for, and shows no panel', async () => {
      const fixture = await render(IN_REAL_USE);

      askAndFinish(fixture, () => rowOf(fixture, 'Portal'), 'Anahtarı yenile', 'Yenilemeyi tamamla', CODE);
      await answer(call('POST', `${SYSTEMS}/s-portal/renew-key`), { reason: 'DEMO_DATA', detail: 'Not available with the demo data.', status: 409 }, CONFLICT);
      fixture.detectChanges();

      expect(panel(fixture)).toBeNull();
      expect(alerts(el(fixture))).toEqual(['Portal: Demo verisi açıkken bu işlem yapılamaz.']);
      expect(text(el(fixture))).not.toContain('Not available with the demo data.');
      expect(document.activeElement).toBe(buttonIn(rowOf(fixture, 'Portal'), 'Anahtarı yenile'));
    });

    it('shows no panel when the renewal fails, and says only that the action failed', async () => {
      const fixture = await render(IN_REAL_USE);

      askAndFinish(fixture, () => rowOf(fixture, 'Portal'), 'Anahtarı yenile', 'Yenilemeyi tamamla', CODE);
      await answer(call('POST', `${SYSTEMS}/s-portal/renew-key`), null, FAILED);
      fixture.detectChanges();

      expect(panel(fixture)).toBeNull();
      expect(alerts(el(fixture))).toEqual(['Portal: İşlem yapılamadı.']);
      expect(document.activeElement).toBe(buttonIn(rowOf(fixture, 'Portal'), 'Anahtarı yenile'));
    });
  });

  describe('connecting a system', () => {
    it('opens a panel headed Sistem bağla with the fields of a new system, and the cursor in the first', async () => {
      const fixture = await render();
      expect(panel(fixture)).toBeNull();

      click(fixture, buttonIn(el(fixture), 'Sistem bağla'));

      expect(panel(fixture)!.getAttribute('role')).toBe('region');
      expect(text(panel(fixture)!.querySelector('h2'))).toBe('Sistem bağla');
      expect(panel(fixture)!.getAttribute('aria-labelledby')).toBe(panel(fixture)!.querySelector('h2')!.id);
      expect(labelsIn(panel(fixture))).toEqual(['Ad', 'Talep türü (Türkçe)', 'Talep türü (İngilizce)', 'Kod', 'Webhook adresi (isteğe bağlı)', 'Doğrulama kodu']);
      expect(document.activeElement).toBe(field(fixture, 'sf-name'));
      expect(text(submit(fixture))).toBe('Bağla');
    });

    it('posts the system, and shows the key and the webhook secret under the notice that they are shown once', async () => {
      const fixture = await render();
      fillAdd(fixture);

      click(fixture, submit(fixture));
      const sent = call('POST', SYSTEMS);
      expect(sent.request.body).toEqual({
        name: 'Müşteri sistemi', requestTypeTr: 'Kredi limiti', requestTypeEn: 'Credit limit', code: 'credit-limit', webhookUrl: 'https://crm.sirket.com/hooks/approval'
      });
      await answer(sent, ADDED, CREATED);
      await reload(fixture, IN_DEMO);

      expect(text(panel(fixture)!.querySelector('h2'))).toBe('Sistem bağlandı');
      expect(factsIn(panel(fixture))).toEqual({ 'Ad': 'Müşteri sistemi', 'Kod': 'credit-limit' });
      expect(secretsIn(panel(fixture))).toEqual([`Sistem anahtarı: ${KEY}`, `Webhook imza sırrı: ${SECRET}`]);
      expect(text(panel(fixture)!.querySelector('.note'))).toBe('Bu değerler bir daha gösterilmez.');
      expect(buttonsIn(panel(fixture)!)).toEqual(['Kopyala Sistem anahtarı', 'Kopyala Webhook imza sırrı', 'Kapat']);
      // the form is gone, and the list has the new row
      expect(panel(fixture)!.querySelector('form')).toBeNull();
      expect(rows(fixture).map(row => row[0])).toContain('Müşteri sistemi');
    });

    it('posts a system without a webhook with null for one', async () => {
      const fixture = await render();
      fillAdd(fixture, { webhook: '' });

      click(fixture, submit(fixture));

      const sent = call('POST', SYSTEMS);
      expect(sent.request.body).toEqual({ name: 'Müşteri sistemi', requestTypeTr: 'Kredi limiti', requestTypeEn: 'Credit limit', code: 'credit-limit', webhookUrl: null });
      await answer(sent, { ...ADDED, system: portal }, CREATED);
      await reload(fixture, IN_DEMO);
    });

    it('shows a taken code in the form, under the code, with the cursor there, and the panel stays', async () => {
      const fixture = await render();
      fillAdd(fixture);

      click(fixture, submit(fixture));
      await answer(call('POST', SYSTEMS), { reason: 'CODE_TAKEN', detail: 'Another system has this code.', status: 409 }, CONFLICT);
      fixture.detectChanges();

      expect(text(panel(fixture)!.querySelector('h2'))).toBe('Sistem bağla');
      expect(messagesIn(panel(fixture))).toEqual(['Bu kod kullanılıyor.']);
      expect(document.activeElement).toBe(field(fixture, 'sf-code'));
      expect(text(el(fixture))).not.toContain('Another system has this code.');
      // nothing changed, so nothing is loaded again, and nothing is on its way
      backend.expectNone(r => r.method === 'GET');
      expect(submit(fixture).disabled).toBe(false);
    });

    it('opens empty when Sistem bağla is pressed while the form of another system is open', async () => {
      const fixture = await render();
      click(fixture, buttonIn(rowOf(fixture, 'Müşteri sistemi'), 'Düzenle'));
      expect(field(fixture, 'sf-name').value).toBe('Müşteri sistemi');

      click(fixture, buttonIn(el(fixture), 'Sistem bağla'));

      expect(text(panel(fixture)!.querySelector('h2'))).toBe('Sistem bağla');
      expect(field(fixture, 'sf-name').value).toBe('');
      expect(field(fixture, 'sf-code')).not.toBeNull();
    });

    /** The key and the secret have a screen to arrive on: nothing replaces the form while the add is on its way. */
    describe('while an add is on its way', () => {
      it('nothing replaces the form, however fast it is pressed: Vazgeç, Sistem bağla, Düzenle, and the actions that ask', async () => {
        const fixture = await render(IN_REAL_USE);
        fillAdd(fixture);
        const row = () => rowOf(fixture, 'Portal');

        // the presses come before the screen has drawn that the add is on its way
        submit(fixture).click();
        [buttonIn(panel(fixture), 'Vazgeç'), addButton(fixture), buttonIn(row(), 'Düzenle'), buttonIn(row(), 'Anahtarı yenile'),
          buttonIn(row(), 'Kapat')].forEach(button => button!.click());
        fixture.detectChanges();

        expect(text(panel(fixture)!.querySelector('h2'))).toBe('Sistem bağla');
        expect(field(fixture, 'sf-name').value).toBe('Müşteri sistemi');
        expect(finishers(fixture, 'tamamla')).toEqual([]);
        // the add is the one call on its way
        const sent = backend.match(r => r.method !== 'GET');
        expect(sent.map(r => `${r.request.method} ${r.request.url}`)).toEqual([`POST ${SYSTEMS}`]);
        sent[0].flush(ADDED, CREATED);
        await settle();
        await reload(fixture, IN_REAL_USE);
      });

      it('offers nothing that would: Vazgeç, Bağla, Sistem bağla and every button of the rows are off', async () => {
        const fixture = await render(IN_REAL_USE);
        fillAdd(fixture);

        click(fixture, submit(fixture));

        const off = (button: HTMLButtonElement | undefined) => button?.disabled;
        expect(off(buttonIn(panel(fixture), 'Vazgeç'))).toBe(true);
        expect(off(submit(fixture))).toBe(true);
        expect(off(addButton(fixture))).toBe(true);
        for (const name of ['Düzenle', 'Anahtarı yenile', 'Kapat']) {
          expect(off(buttonIn(rowOf(fixture, 'Portal'), name)), name).toBe(true);
        }
        backend.match(r => r.method === 'POST')[0].flush(ADDED, CREATED);
        await settle();
        await reload(fixture, IN_REAL_USE);
        // and the screen is as it was once the answer has come
        expect(off(buttonIn(rowOf(fixture, 'Portal'), 'Düzenle'))).toBe(false);
        expect(off(addButton(fixture))).toBe(false);
      });

      it('shows the key and the secret as soon as the add is answered, before the list is loaded again', async () => {
        const fixture = await render([portal]);
        fillAdd(fixture);
        click(fixture, submit(fixture));

        await answer(call('POST', SYSTEMS), ADDED, CREATED);
        fixture.detectChanges();

        // the list is asked for, and has not answered
        const list = call('GET', SYSTEMS);
        expect(text(panel(fixture)!.querySelector('h2'))).toBe('Sistem bağlandı');
        expect(secretsIn(panel(fixture))).toEqual([`Sistem anahtarı: ${KEY}`, `Webhook imza sırrı: ${SECRET}`]);
        expect(rows(fixture).map(row => row[0])).toEqual(['Portal']);
        list.flush([musteri, portal]);
        await show(fixture);
        expect(rows(fixture).map(row => row[0])).toEqual(['Müşteri sistemi', 'Portal']);
        expect(secretsIn(panel(fixture))).toEqual([`Sistem anahtarı: ${KEY}`, `Webhook imza sırrı: ${SECRET}`]);
      });
    });

    /** The other way round: what is on its way from a row must not make a form over that is filled in. */
    it('keeps a form that is filled in from sending and from being given up while a renewal is on its way, however fast it is pressed', async () => {
      const fixture = await render(IN_REAL_USE);
      fillAdd(fixture);
      click(fixture, buttonIn(rowOf(fixture, 'Portal'), 'Anahtarı yenile'));
      type(fixture, ROW_CODE, CODE);
      // the buttons are taken before the finishing press: the screen has not drawn that the renewal is on its way, so they are still on, and only the guards of the code stand in the way
      const finish = buttonIn(rowOf(fixture, 'Portal'), 'Yenilemeyi tamamla')!;
      const send = submit(fixture);
      const giveUp = buttonIn(panel(fixture), 'Vazgeç')!;

      finish.click();
      send.click();
      giveUp.click();
      fixture.detectChanges();

      // the form is still there, as it was filled in, and its buttons are off now that the screen has drawn the renewal
      expect(text(panel(fixture)!.querySelector('h2'))).toBe('Sistem bağla');
      expect(field(fixture, 'sf-name').value).toBe('Müşteri sistemi');
      expect(submit(fixture).disabled).toBe(true);
      expect(buttonIn(panel(fixture), 'Vazgeç')!.disabled).toBe(true);
      // the renewal is the one call on its way
      const sent = backend.match(r => r.method !== 'GET');
      expect(sent.map(r => `${r.request.method} ${r.request.url}`)).toEqual([`POST ${SYSTEMS}/s-portal/renew-key`]);
      sent[0].flush({ key: NEW_KEY, webhookSecret: NEW_SECRET });
      await settle();
      fixture.detectChanges();
      expect(text(panel(fixture)!.querySelector('h2'))).toBe('Anahtar yenilendi');
      await reload(fixture, IN_REAL_USE);
    });

    describe('the key and the secret', () => {
      /** Connects the system, and answers as the server does. */
      async function connect(): Promise<ComponentFixture<SystemsPage>> {
        const fixture = await render([portal]);
        fillAdd(fixture);
        click(fixture, submit(fixture));
        await finishAdd(fixture, ADDED, [musteri, portal]);
        return fixture;
      }

      it('are copied one by one, and each says so', async () => {
        const writeText = vi.fn().mockResolvedValue(undefined);
        Object.defineProperty(navigator, 'clipboard', { configurable: true, value: { writeText } });
        const fixture = await connect();

        click(fixture, buttonIn(panel(fixture), 'Kopyala Sistem anahtarı'));
        await settle();
        fixture.detectChanges();

        expect(writeText).toHaveBeenCalledExactlyOnceWith(KEY);
        expect(buttonsIn(panel(fixture)!)).toEqual(['Kopyalandı Sistem anahtarı', 'Kopyala Webhook imza sırrı', 'Kapat']);
        const regions = Array.from(panel(fixture)!.querySelectorAll('.sr-only[aria-live="polite"]')).map(region => text(region));
        expect(regions).toEqual(['Kopyalandı', '']);
      });

      it('are selected, to be copied by hand, where the browser refuses the copy', async () => {
        Object.defineProperty(navigator, 'clipboard', { configurable: true, value: { writeText: vi.fn().mockRejectedValue(new Error('denied')) } });
        const fixture = await connect();

        click(fixture, buttonIn(panel(fixture), 'Kopyala Webhook'));
        await settle();
        fixture.detectChanges();

        expect(window.getSelection()?.toString()).toBe(SECRET);
        expect(buttonsIn(panel(fixture)!)).toEqual(['Kopyala Sistem anahtarı', 'Kopyala Webhook imza sırrı', 'Kapat']);
      });

      it('have no Kopyala where the browser has no clipboard at all, and stay there to be selected', async () => {
        delete (navigator as { clipboard?: unknown }).clipboard;
        const fixture = await connect();

        expect(buttonsIn(panel(fixture)!)).toEqual(['Kapat']);
        expect(secretsIn(panel(fixture))).toEqual([`Sistem anahtarı: ${KEY}`, `Webhook imza sırrı: ${SECRET}`]);
      });

      it('are shown once: they are gone from the screen, the store and the browser when the panel closes', async () => {
        const fixture = await connect();
        const store = fixture.debugElement.injector.get(SystemsStore);
        for (const secret of [KEY, SECRET]) {
          expect(text(el(fixture))).toContain(secret);
          expect(JSON.stringify(store.systems())).not.toContain(secret);
        }

        click(fixture, buttonIn(panel(fixture), 'Kapat'));

        expect(panel(fixture)).toBeNull();
        for (const secret of [KEY, SECRET]) {
          expect(el(fixture).innerHTML).not.toContain(secret);
          expect(JSON.stringify(store.systems())).not.toContain(secret);
          expect(JSON.stringify({ ...localStorage })).not.toContain(secret);
          expect(JSON.stringify({ ...sessionStorage })).not.toContain(secret);
        }
        // and the cursor is back on the button that opened it
        expect(document.activeElement).toBe(buttonIn(el(fixture), 'Sistem bağla'));
      });

      it('are not there when the panel is opened again', async () => {
        const fixture = await connect();
        click(fixture, buttonIn(panel(fixture), 'Kapat'));

        click(fixture, buttonIn(el(fixture), 'Sistem bağla'));

        expect(el(fixture).innerHTML).not.toContain(KEY);
        expect(el(fixture).innerHTML).not.toContain(SECRET);
        expect(field(fixture, 'sf-name').value).toBe('');
      });

      it('stay on the screen when the list is loaded again meanwhile', async () => {
        const fixture = await connect();
        void fixture.debugElement.injector.get(SystemsStore).load();
        await settle();
        call('GET', SYSTEMS).flush([musteri, portal]);
        await show(fixture);

        expect(secretsIn(panel(fixture))).toEqual([`Sistem anahtarı: ${KEY}`, `Webhook imza sırrı: ${SECRET}`]);
      });

      it('have the cursor put on the notice, where the admin reads them', async () => {
        const fixture = await connect();

        expect(document.activeElement).toBe(panel(fixture));
      });
    });

    describe('closing the panel', () => {
      it('is done with Vazgeç, which sends nothing and gives the cursor back to Sistem bağla', async () => {
        const fixture = await render();
        fillAdd(fixture);

        click(fixture, buttonIn(panel(fixture), 'Vazgeç'));

        expect(panel(fixture)).toBeNull();
        backend.expectNone(r => r.method === 'POST');
        expect(document.activeElement).toBe(buttonIn(el(fixture), 'Sistem bağla'));
      });

      it('opens empty again, with no message, whatever was typed and turned back before', async () => {
        const fixture = await render();
        fillAdd(fixture, { name: '' });
        click(fixture, submit(fixture));
        expect(messagesIn(panel(fixture))).toHaveLength(1);
        click(fixture, buttonIn(panel(fixture), 'Vazgeç'));

        click(fixture, buttonIn(el(fixture), 'Sistem bağla'));

        expect(field(fixture, 'sf-code').value).toBe('');
        expect(messagesIn(panel(fixture))).toEqual([]);
      });
    });
  });

  describe('changing a system', () => {
    it('opens a panel headed Sistemi düzenle with what the system has, the code told, and the cursor in the first field', async () => {
      const fixture = await render();

      click(fixture, buttonIn(rowOf(fixture, 'Müşteri sistemi'), 'Düzenle'));

      expect(text(panel(fixture)!.querySelector('h2'))).toBe('Sistemi düzenle');
      expect(field(fixture, 'sf-name').value).toBe('Müşteri sistemi');
      expect(field(fixture, 'sf-type-tr').value).toBe('Kredi limiti');
      expect(field(fixture, 'sf-type-en').value).toBe('Credit limit');
      expect(field(fixture, 'sf-webhook').value).toBe('https://crm.sirket.com/hooks/approval');
      expect(field(fixture, 'sf-code')).toBeNull();
      expect(factsIn(panel(fixture))).toEqual({ 'Kod': 'credit-limit' });
      expect(document.activeElement).toBe(field(fixture, 'sf-name'));
    });

    it('nothing replaces the form of a change while it is on its way, Sistem bağla included', async () => {
      const fixture = await render();
      click(fixture, buttonIn(rowOf(fixture, 'Müşteri sistemi'), 'Düzenle'));
      const add = addButton(fixture);

      // the second press comes before the screen has drawn that the change is on its way
      submit(fixture).click();
      add.click();
      fixture.detectChanges();

      expect(text(panel(fixture)!.querySelector('h2'))).toBe('Sistemi düzenle');
      expect(field(fixture, 'sf-name').value).toBe('Müşteri sistemi');
      expect(add.disabled).toBe(true);
      await answer(call('PUT', `${SYSTEMS}/s-musteri`), musteri);
      await reload(fixture, IN_DEMO);
      // the change is done: the panel is closed, as it is after any change
      expect(panel(fixture)).toBeNull();
    });

    it('puts the changes, closes the panel, gives the cursor back to Düzenle and shows the new details', async () => {
      const fixture = await render();
      click(fixture, buttonIn(rowOf(fixture, 'Müşteri sistemi'), 'Düzenle'));
      type(fixture, 'sf-name', 'Müşteri portalı');
      type(fixture, 'sf-type-tr', 'Limit artışı');
      type(fixture, 'sf-type-en', 'Limit increase');
      type(fixture, 'sf-webhook', 'https://crm.sirket.com/hooks/v2');

      click(fixture, submit(fixture));
      const sent = call('PUT', `${SYSTEMS}/s-musteri`);
      expect(sent.request.body).toEqual({ name: 'Müşteri portalı', requestTypeTr: 'Limit artışı', requestTypeEn: 'Limit increase', webhookUrl: 'https://crm.sirket.com/hooks/v2' });
      await answer(sent, { ...musteri, name: 'Müşteri portalı' });
      await reload(fixture, [duyuru, { ...musteri, name: 'Müşteri portalı', requestTypeTr: 'Limit artışı', requestTypeEn: 'Limit increase', webhookUrl: 'https://crm.sirket.com/hooks/v2' }, magaza]);

      expect(panel(fixture)).toBeNull();
      expect(rows(fixture)[1].slice(0, 4)).toEqual(['Müşteri portalı', 'Limit artışı', 'credit-limit', 'https://crm.sirket.com/hooks/v2']);
      expect(document.activeElement).toBe(buttonIn(rowOf(fixture, 'Müşteri portalı'), 'Düzenle'));
    });

    it('takes the webhook away when it is emptied, and the row shows a dash', async () => {
      const fixture = await render();
      click(fixture, buttonIn(rowOf(fixture, 'Müşteri sistemi'), 'Düzenle'));
      type(fixture, 'sf-webhook', '');

      click(fixture, submit(fixture));
      const sent = call('PUT', `${SYSTEMS}/s-musteri`);
      expect(sent.request.body).toEqual({ name: 'Müşteri sistemi', requestTypeTr: 'Kredi limiti', requestTypeEn: 'Credit limit', webhookUrl: null });
      await answer(sent, { ...musteri, webhookUrl: null });
      await reload(fixture, [duyuru, { ...musteri, webhookUrl: null }, magaza]);

      expect(rows(fixture)[1][3]).toBe('–');
    });

    it('opens the form of another system when Düzenle is pressed on another row, with nothing of the first in it', async () => {
      const fixture = await render(IN_REAL_USE);
      click(fixture, buttonIn(rowOf(fixture, 'Portal'), 'Düzenle'));
      type(fixture, 'sf-name', 'Başka Biri');
      click(fixture, submit(fixture));
      await answer(call('PUT', `${SYSTEMS}/s-portal`), null, FAILED);
      fixture.detectChanges();
      expect(alerts(panel(fixture))).toEqual(['Sistem kaydedilemedi.']);

      click(fixture, buttonIn(rowOf(fixture, 'Müşteri sistemi'), 'Düzenle'));

      expect(field(fixture, 'sf-name').value).toBe('Müşteri sistemi');
      expect(field(fixture, 'sf-webhook').value).toBe('https://crm.sirket.com/hooks/approval');
      expect(alerts(panel(fixture))).toEqual([]);
      expect(document.activeElement).toBe(field(fixture, 'sf-name'));
    });

    it('closes with Vazgeç and gives the cursor back to Düzenle of that row', async () => {
      const fixture = await render();
      click(fixture, buttonIn(rowOf(fixture, 'Müşteri sistemi'), 'Düzenle'));

      click(fixture, buttonIn(panel(fixture), 'Vazgeç'));

      expect(panel(fixture)).toBeNull();
      expect(document.activeElement).toBe(buttonIn(rowOf(fixture, 'Müşteri sistemi'), 'Düzenle'));
    });
  });

  /** A question asked beside an open form is not the form's: it goes when the form finishes, however it does. */
  describe('a question that is open while a form is', () => {
    it('is taken back when the add hands the key and the secret over', async () => {
      const fixture = await render(IN_REAL_USE);
      fillAdd(fixture);
      click(fixture, buttonIn(rowOf(fixture, 'Portal'), 'Kapat'));
      expect(finishers(fixture, 'tamamla')).toEqual(['Kapatmayı tamamla Portal']);

      click(fixture, submit(fixture));
      await finishAdd(fixture, ADDED, IN_REAL_USE);

      expect(text(panel(fixture)!.querySelector('h2'))).toBe('Sistem bağlandı');
      expect(finishers(fixture, 'tamamla')).toEqual([]);
      backend.expectNone(r => r.method === 'POST');
    });

    it('is taken back when a change is saved', async () => {
      const fixture = await render();
      click(fixture, buttonIn(rowOf(fixture, 'Müşteri sistemi'), 'Düzenle'));
      click(fixture, buttonIn(rowOf(fixture, 'Müşteri sistemi'), 'Kapat'));
      expect(finishers(fixture, 'tamamla')).toEqual(['Kapatmayı tamamla Müşteri sistemi']);

      click(fixture, submit(fixture));
      await answer(call('PUT', `${SYSTEMS}/s-musteri`), musteri);
      await reload(fixture, IN_DEMO);

      expect(panel(fixture)).toBeNull();
      expect(finishers(fixture, 'tamamla')).toEqual([]);
      backend.expectNone(r => r.method === 'POST');
    });

    it('is taken back when the form is given up', async () => {
      const fixture = await render(IN_REAL_USE);
      click(fixture, buttonIn(rowOf(fixture, 'Portal'), 'Düzenle'));
      click(fixture, buttonIn(rowOf(fixture, 'Müşteri sistemi'), 'Kapat'));
      expect(finishers(fixture, 'tamamla')).toEqual(['Kapatmayı tamamla Müşteri sistemi']);

      click(fixture, buttonIn(panel(fixture), 'Vazgeç'));

      expect(panel(fixture)).toBeNull();
      expect(finishers(fixture, 'tamamla')).toEqual([]);
      backend.expectNone(r => r.method === 'POST');
    });
  });

  describe('on a phone', () => {
    /** The items of the list, which is how a phone shows the systems. */
    const items = (fixture: ComponentFixture<unknown>) => Array.from(el(fixture).querySelectorAll('ul.rows > li'));
    /** What each part of an item says; the actions, which are many, are told one after the other. */
    const partsOf = (item: Element) => Array.from(item.children)
      .map(part => (part.classList.contains('acts') ? Array.from(part.children).map(child => text(child)).join(' | ') : text(part)));

    it('lists the systems with the same facts, labelled, and no table', async () => {
      screen(true);
      const fixture = await render();

      expect(el(fixture).querySelector('table')).toBeNull();
      expect(items(fixture).map(partsOf)).toEqual([
        ['Duyuru sistemi', 'Etkin', 'Talep türü: Toplu duyuru', 'Kod: announcement', 'Webhook: –', 'Demo sistemi'],
        ['Müşteri sistemi', 'Etkin', 'Talep türü: Kredi limiti', 'Kod: credit-limit', 'Webhook: https://crm.sirket.com/hooks/approval',
          'Düzenle Müşteri sistemi | Anahtarı yenile Müşteri sistemi | Kapat Müşteri sistemi'],
        ['Online mağaza', 'Etkin', 'Talep türü: Fiyat değişikliği', 'Kod: price-change', 'Webhook: –', 'Demo sistemi']
      ]);
    });

    it('asks, and then closes a system from the list, as from the table', async () => {
      screen(true);
      const fixture = await render();
      click(fixture, buttonIn(items(fixture)[1], 'Kapat'));
      backend.expectNone(`${SYSTEMS}/s-musteri/close`);
      expect(buttonsIn(items(fixture)[1])).toEqual(['Düzenle Müşteri sistemi', 'Anahtarı yenile Müşteri sistemi', 'Kapatmayı tamamla Müşteri sistemi', 'Vazgeç Müşteri sistemi']);
      expect(document.activeElement).toBe(buttonIn(items(fixture)[1], 'Kapatmayı tamamla'));

      click(fixture, buttonIn(items(fixture)[1], 'Kapatmayı tamamla'));
      await answer(call('POST', `${SYSTEMS}/s-musteri/close`), null);
      await reload(fixture, [duyuru, { ...musteri, active: false }, magaza]);

      expect(partsOf(items(fixture)[1]).slice(0, 2)).toEqual(['Müşteri sistemi', 'Kapalı']);
      expect(buttonsIn(items(fixture)[1])).toEqual(['Düzenle Müşteri sistemi', 'Anahtarı yenile Müşteri sistemi', 'Yeniden aç Müşteri sistemi']);
      expect(document.activeElement).toBe(buttonIn(items(fixture)[1], 'Yeniden aç'));
    });

    it('asks, and then renews the key from the list, and shows the pair in the panel above it', async () => {
      screen(true);
      const fixture = await render();
      click(fixture, buttonIn(items(fixture)[1], 'Anahtarı yenile'));
      backend.expectNone(`${SYSTEMS}/s-musteri/renew-key`);
      expect(document.activeElement).toBe(field(fixture, ROW_CODE));

      type(fixture, ROW_CODE, CODE);
      click(fixture, buttonIn(items(fixture)[1], 'Yenilemeyi tamamla'));
      await answer(call('POST', `${SYSTEMS}/s-musteri/renew-key`), { key: NEW_KEY, webhookSecret: NEW_SECRET });
      await reload(fixture, IN_DEMO);

      expect(secretsIn(panel(fixture))).toEqual([`Sistem anahtarı: ${NEW_KEY}`, `Webhook imza sırrı: ${NEW_SECRET}`]);
      click(fixture, buttonIn(panel(fixture), 'Kapat'));
      expect(document.activeElement).toBe(buttonIn(items(fixture)[1], 'Anahtarı yenile'));
    });

    it('gives Vazgeç the same way back in the list, to Kapat', async () => {
      screen(true);
      const fixture = await render();
      click(fixture, buttonIn(items(fixture)[1], 'Kapat'));

      click(fixture, buttonIn(items(fixture)[1], 'Vazgeç'));

      backend.expectNone(r => r.method === 'POST');
      expect(buttonsIn(items(fixture)[1])).toEqual(['Düzenle Müşteri sistemi', 'Anahtarı yenile Müşteri sistemi', 'Kapat Müşteri sistemi']);
      expect(document.activeElement).toBe(buttonIn(items(fixture)[1], 'Kapat'));
    });

    it('opens the form for a change from the list, and gives the cursor back to it', async () => {
      screen(true);
      const fixture = await render();

      click(fixture, buttonIn(items(fixture)[1], 'Düzenle'));
      expect(field(fixture, 'sf-name').value).toBe('Müşteri sistemi');
      click(fixture, buttonIn(panel(fixture), 'Vazgeç'));

      expect(document.activeElement).toBe(buttonIn(items(fixture)[1], 'Düzenle'));
    });

    it('follows the screen between a phone and a desk', async () => {
      const display = screen(false);
      const fixture = await render();
      expect(el(fixture).querySelector('ul.rows')).toBeNull();
      expect(el(fixture).querySelectorAll('table')).toHaveLength(1);

      display.resize(true);
      fixture.detectChanges();
      expect(el(fixture).querySelector('table')).toBeNull();
      expect(items(fixture)).toHaveLength(3);

      display.resize(false);
      fixture.detectChanges();
      expect(el(fixture).querySelector('ul.rows')).toBeNull();
      expect(el(fixture).querySelectorAll('table')).toHaveLength(1);
    });
  });

  describe('in English', () => {
    beforeEach(() => localStorage.setItem('mlas.lang', 'en'));

    it('speaks the language of the interface', async () => {
      const fixture = await render(IN_REAL_USE);

      expect(text(el(fixture).querySelector('h1'))).toBe('Connected systems');
      expect(headers(fixture)).toEqual(['Name', 'Request type', 'Code', 'Webhook', 'Status', 'Action']);
      expect(rows(fixture).map(row => [row[0], row[4]])).toEqual([['Eski sistem', 'Closed'], ['Müşteri sistemi', 'Active'], ['Portal', 'Active']]);
      expect(buttonsIn(el(fixture)).slice(0, 5)).toEqual(['Connect system', 'Edit Eski sistem', 'Renew key Eski sistem', 'Reopen Eski sistem', 'Edit Müşteri sistemi']);
    });

    it('names what finishes each action that asks first, and what gives it up', async () => {
      const fixture = await render(IN_REAL_USE);
      const row = () => rowOf(fixture, 'Portal');

      for (const [action, finishing] of [['Close', 'Finish closing'], ['Renew key', 'Finish the renewal']]) {
        click(fixture, buttonIn(row(), action));
        expect(buttonIn(row(), finishing), finishing).toBeDefined();
        expect(text(buttonIn(row(), finishing))).toBe(`${finishing} Portal`);
        expect(text(buttonIn(row(), 'Back'))).toBe('Back Portal');
        click(fixture, buttonIn(row(), 'Back'));
      }
      backend.expectNone(r => r.method === 'POST');
    });

    it('speaks it in the headings of the panel', async () => {
      const fixture = await render();

      click(fixture, addButton(fixture));
      expect(text(panel(fixture)!.querySelector('h2'))).toBe('Connect system');

      click(fixture, buttonIn(rowOf(fixture, 'Müşteri sistemi'), 'Edit'));
      expect(text(panel(fixture)!.querySelector('h2'))).toBe('Edit system');
    });

    it('speaks it in the notice of a system connected', async () => {
      const fixture = await render();
      fillAdd(fixture);
      click(fixture, submit(fixture));
      await finishAdd(fixture);

      expect(text(panel(fixture)!.querySelector('h2'))).toBe('System connected');
      expect(factsIn(panel(fixture))).toEqual({ 'Name': 'Müşteri sistemi', 'Code': 'credit-limit' });
      expect(secretsIn(panel(fixture))).toEqual([`System key: ${KEY}`, `Webhook signing secret: ${SECRET}`]);
      expect(text(panel(fixture)!.querySelector('.note'))).toBe('These values are not shown again.');
      expect(buttonsIn(panel(fixture)!)).toEqual(['Copy System key', 'Copy Webhook signing secret', 'Close']);
    });

    it('speaks it in the notice of a key renewed, and in what it says of a refusal', async () => {
      const fixture = await render();
      await renew(fixture, 'Müşteri sistemi', 's-musteri', IN_DEMO, ['Renew key', 'Finish the renewal']);

      expect(text(panel(fixture)!.querySelector('h2'))).toBe('Key renewed');
      click(fixture, buttonIn(panel(fixture), 'Close'));

      askAndFinish(fixture, () => rowOf(fixture, 'Müşteri sistemi'), 'Close', 'Finish closing');
      await answer(call('POST', `${SYSTEMS}/s-musteri/close`), { reason: 'DEMO_DATA', detail: 'Nicht verfügbar.', status: 409 }, CONFLICT);
      fixture.detectChanges();
      expect(alerts(el(fixture))).toEqual(['Müşteri sistemi: This is not available with the demo data.']);
    });
  });
});
