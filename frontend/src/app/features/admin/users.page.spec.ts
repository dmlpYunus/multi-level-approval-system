import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { providePrimeNG } from 'primeng/config';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { AdminUser, PolicyView } from '../../api/models';
import { AppConfig } from '../../core/app-config';
import { Live } from '../../core/live.service';
import { Body, NO_GUARD, guardDelay, ROW_CODE, alerts, announced, answer, askAndFinish, buttonIn, buttonsIn, cellsOf, click, el, factsIn, field, finishers, headers, labelsIn, messagesIn, liveStub, onBackend, panel, pick, quiet, rowOf, rows, screen, settle, show, submit, text, type } from '../../ui/page.testing';
import { UsersPage } from './users.page';
import { UsersStore } from './users.store';

const USERS = '/api/admin/users';
const POLICIES = '/api/policies';
const CONFIG = '/api/config';
const DEMO_CODE = '/api/auth/code/demo';
const CREATED = { status: 201, statusText: 'Created' };
const CONFLICT = { status: 409, statusText: 'Conflict' };
const FAILED = { status: 500, statusText: 'Internal Server Error' };
const FORBIDDEN = { status: 403, statusText: 'Forbidden' };
const ONE_TIME = 'k7mq-2xte-p9rw-hn4c';
/** The admin's code, as it is typed. */
const CODE = '482913';

const user = (fields: Partial<AdminUser> = {}): AdminUser => ({
  id: 'u1', username: 'trader', displayName: 'Deniz Yılmaz', email: 'trader@example.com', phoneNumber: '+905550000001',
  role: 'TRADER', approvalLevel: null, active: true, ready: true, demo: false, ...fields
});
const policy = (level: number): PolicyView => ({
  level, name: `Level ${level}`, policy: { quorum: { type: 'COUNT', approvals: 1 }, timeout: 'PT45M', otpRequired: level >= 4, smsEnabled: false }
});
const LEVELS_0_TO_5 = [0, 1, 2, 3, 4, 5].map(policy);

/** An approver an admin added, at level 3. */
const ayse = user({ id: 'u-ayse', username: 'ayse.sahin', displayName: 'Ayşe Şahin', email: 'ayse.sahin@sirket.com', phoneNumber: '+905551234567', role: 'APPROVER', approvalLevel: 3 });
/** The demo's own accounts. */
const deniz = user({ id: 'u-deniz', username: 'trader', displayName: 'Deniz Yılmaz', demo: true });
const elif = user({ id: 'u-elif', username: 'approver5', displayName: 'Elif Demir', email: 'approver5@example.com', phoneNumber: '+905550000015', role: 'APPROVER', approvalLevel: 5, demo: true });
const umut = user({ id: 'u-umut', username: 'admin', displayName: 'Umut Aydın', email: 'admin@example.com', phoneNumber: '+905550000099', role: 'ADMIN', demo: true });
/** The demo's list, in the order of the Turkish alphabet, which is the order the server sends it in. */
const IN_DEMO = [ayse, deniz, elif, umut];

/** Real use: the first admin, and two people who have not finished their first login. */
const ada = user({ id: 'a-ada', username: 'ada.admin', displayName: 'Ada Admin', email: 'ada@example.com', phoneNumber: '+905550000100', role: 'ADMIN' });
const burak = user({ id: 'a-burak', username: 'burak', displayName: 'Burak Kaya', email: 'burak@sirket.com', phoneNumber: '+905550000002', ready: false });
const cem = user({ id: 'a-cem', username: 'cem.onay', displayName: 'Cem Özer', email: 'cem@sirket.com', phoneNumber: '+905550000003', role: 'APPROVER', approvalLevel: 2, ready: false });
const IN_REAL_USE = [ada, ayse, burak, cem];

describe('UsersPage', () => {
  let backend: HttpTestingController;
  let live: ReturnType<typeof liveStub>;

  beforeEach(() => {
    localStorage.setItem('mlas.lang', 'tr');
    sessionStorage.clear();
    // a browser that gives a clipboard, as every address that is secure does; the tests of one that does not take it away
    Object.defineProperty(navigator, 'clipboard', { configurable: true, value: { writeText: vi.fn().mockResolvedValue(undefined) } });
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting(), providePrimeNG({ theme: 'none' }), NO_GUARD, { provide: Live, useValue: live = liveStub() }]
    });
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    try {
      // in the demo a code field asks for the admin's code while it is on screen, which the tests of the code ask after; the others leave it be
      backend.match(DEMO_CODE);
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

  /** The server says how the installation runs, as it does when the app starts; null is a server that cannot say. */
  async function configure(demo: boolean | null): Promise<void> {
    const loaded = TestBed.inject(AppConfig).load();
    const request = backend.expectOne(CONFIG);
    if (demo === null) request.flush(null, FAILED);
    else request.flush({ demo });
    await loaded;
  }

  /** The screen, with the users the server sends and the levels the rules define. */
  async function render(users: AdminUser[] = IN_DEMO, options: { demo?: boolean | null; levels?: PolicyView[] } = {}): Promise<ComponentFixture<UsersPage>> {
    await configure(options.demo === undefined ? true : options.demo);
    const fixture = TestBed.createComponent(UsersPage);
    fixture.detectChanges();
    backend.expectOne(USERS).flush(users);
    backend.expectOne(POLICIES).flush(options.levels ?? LEVELS_0_TO_5);
    await show(fixture);
    return fixture;
  }

  const NEW_APPROVER = { name: 'Ayşe Şahin', username: 'ayse.sahin', email: 'ayse.sahin@sirket.com', phone: '+905551234567', role: 'APPROVER', level: '3', code: CODE };

  /** Opens the form to add a user, unless it is open, and fills it as an admin would, with the admin's code where the role asks for it. */
  function fillAdd(fixture: ComponentFixture<unknown>, values: Partial<typeof NEW_APPROVER> = {}): void {
    if (!panel(fixture)) click(fixture, el(fixture).querySelector('button[data-focus="add"]') as HTMLButtonElement);
    const v = { ...NEW_APPROVER, ...values };
    type(fixture, 'uf-name', v.name);
    type(fixture, 'uf-username', v.username);
    type(fixture, 'uf-email', v.email);
    type(fixture, 'uf-phone', v.phone);
    pick(fixture, 'uf-role', v.role);
    if (v.role === 'APPROVER') pick(fixture, 'uf-level', v.level);
    if (v.role === 'APPROVER' || v.role === 'ADMIN') type(fixture, 'uf-admin-code', v.code);
  }

  /** The list the screen loads again after a change, which the server answers with {@code users}. */
  const reload = (fixture: ComponentFixture<unknown>, users: AdminUser[]) => reloadFrom(fixture, USERS, users);

  /** Answers the add that is on its way as the server does, and the list that is loaded after it. */
  async function finishAdd(fixture: ComponentFixture<unknown>, added: Body = { user: ayse, oneTimePassword: null }, list: AdminUser[] = IN_DEMO): Promise<void> {
    await answer(call('POST', USERS), added, CREATED);
    await reload(fixture, list);
  }

  /** Signs in as {@code admin}, as the login leaves the session in the browser. */
  function signIn(admin: AdminUser): void {
    sessionStorage.setItem('mlas.token', JSON.stringify('t0ken'));
    sessionStorage.setItem('mlas.user', JSON.stringify({ id: admin.id, username: admin.username, displayName: admin.displayName, role: admin.role, approvalLevel: null }));
  }

  describe('the live stream', () => {
    it('loads the list again on a message about users and on no other', async () => {
      const fixture = await render([ada, burak], { demo: false });

      (['systems', 'policies', 'types'] as const).forEach(kind => live.send({ kind }));
      live.send({ kind: 'audit', seq: 1 });
      await quiet();
      backend.expectNone(USERS);

      live.send({ kind: 'users' });
      await quiet();
      backend.expectOne(USERS).flush([ada, burak, ayse]);
      await show(fixture);

      expect(rows(fixture).map(row => row[0])).toEqual(['Ada Admin', 'Burak Kaya', 'Ayşe Şahin']);
    });

    it('leaves the form to add a user, and what is typed in it, as it is', async () => {
      const fixture = await render([ada], { demo: false });
      fillAdd(fixture);

      live.send({ kind: 'users' });
      await quiet();
      backend.expectOne(USERS).flush([ada, burak]);
      await show(fixture);

      expect(text(panel(fixture)!.querySelector('h2'))).toBe('Kullanıcı ekle');
      expect(field(fixture, 'uf-name').value).toBe(NEW_APPROVER.name);
      expect(field(fixture, 'uf-email').value).toBe(NEW_APPROVER.email);
      expect(rows(fixture).map(row => row[0])).toEqual(['Ada Admin', 'Burak Kaya']);
    });

    it('leaves the one-time password that is on the screen where it is', async () => {
      const fixture = await render([ada], { demo: false });
      fillAdd(fixture);
      click(fixture, submit(fixture));
      await finishAdd(fixture, { user: { ...ayse, ready: false }, oneTimePassword: ONE_TIME }, [ada, { ...ayse, ready: false }]);

      live.send({ kind: 'users' });
      await quiet();
      backend.expectOne(USERS).flush([ada, { ...ayse, ready: false }, burak]);
      await show(fixture);

      expect(text(panel(fixture)!.querySelector('h2'))).toBe('Kullanıcı eklendi');
      expect(text(panel(fixture)!.querySelector('.secret'))).toContain(ONE_TIME);
      expect(rows(fixture).map(row => row[0])).toEqual(['Ada Admin', 'Ayşe Şahin', 'Burak Kaya']);
    });

    it('leaves the form of a row being changed with what is typed in it, also when the row is gone from the list', async () => {
      const fixture = await render([ada, burak], { demo: false });
      click(fixture, buttonIn(rowOf(fixture, 'Burak Kaya'), 'Düzenle'));
      type(fixture, 'uf-name', 'Burak Kaya Yeni');

      live.send({ kind: 'users' });
      await quiet();
      backend.expectOne(USERS).flush([ada, { ...burak, displayName: 'Burak Kaya Yeni' }]);
      await show(fixture);
      expect(field(fixture, 'uf-name').value).toBe('Burak Kaya Yeni');

      live.send({ kind: 'users' });
      await quiet();
      backend.expectOne(USERS).flush([ada]);
      await show(fixture);

      expect(rows(fixture).map(row => row[0])).toEqual(['Ada Admin']);
      expect(panel(fixture)).not.toBeNull();
      expect(field(fixture, 'uf-name').value).toBe('Burak Kaya Yeni');
    });
  });

  describe('the list', () => {
    it('is headed Kullanıcılar, and lists everyone with their role, in the order the server sends', async () => {
      const fixture = await render();

      expect(text(el(fixture).querySelector('h1'))).toBe('Kullanıcılar');
      expect(headers(fixture)).toEqual(['Ad', 'Kullanıcı adı', 'Rol', 'Seviye', 'E-posta', 'Telefon', 'Durum', 'İşlem']);
      expect(rows(fixture).map(row => row.slice(0, 7))).toEqual([
        ['Ayşe Şahin', 'ayse.sahin', 'Onaycı', '3Orta', 'ayse.sahin@sirket.com', '+905551234567', 'Etkin'],
        ['Deniz Yılmaz', 'trader', 'Yatırımcı', '', 'trader@example.com', '+905550000001', 'Etkin'],
        ['Elif Demir', 'approver5', 'Onaycı', '5Kritik', 'approver5@example.com', '+905550000015', 'Etkin'],
        ['Umut Aydın', 'admin', 'Yönetici', '', 'admin@example.com', '+905550000099', 'Etkin']
      ]);
    });

    it('names every role as the rest of the app does', async () => {
      const everyRole = [user({ id: 'r1', displayName: 'A', role: 'TRADER' }), user({ id: 'r2', displayName: 'B', role: 'REQUESTER' }),
        user({ id: 'r3', displayName: 'C', role: 'APPROVER', approvalLevel: 1 }), user({ id: 'r4', displayName: 'D', role: 'ADMIN' })];

      const fixture = await render(everyRole);

      expect(rows(fixture).map(row => row[2])).toEqual(['Yatırımcı', 'Talep sahibi', 'Onaycı', 'Yönetici']);
    });

    it('says Kapalı for a closed account', async () => {
      const fixture = await render([ada, { ...burak, active: false }], { demo: false });

      expect(rows(fixture).map(row => row[6])).toEqual(['Etkin', 'Kapalı']);
    });

    it('keeps the order of the server, not an order of its own', async () => {
      const fixture = await render([user({ id: 'z', displayName: 'Zeynep' }), user({ id: 'a', displayName: 'Ayşe' }), user({ id: 'c', displayName: 'Çağla' })]);

      expect(rows(fixture).map(row => row[0])).toEqual(['Zeynep', 'Ayşe', 'Çağla']);
    });

    it('gives the name, the username, the e-mail and the phone number whole on hover, where their narrow columns cut them short', async () => {
      const fixture = await render([ada], { demo: false });

      const titles = Array.from(el(fixture).querySelectorAll('tbody tr:first-child td')).slice(0, 6).map(cell => cell.getAttribute('title'));
      expect(titles).toEqual(['Ada Admin', 'ada.admin', null, null, 'ada@example.com', '+905550000100']);
    });

    it('has no Doğrulama column in the demo', async () => {
      const fixture = await render();

      expect(headers(fixture)).not.toContain('Doğrulama');
    });

    it('has the Doğrulama column outside the demo, Hazır or Kurulum bekliyor', async () => {
      const fixture = await render(IN_REAL_USE, { demo: false });

      expect(headers(fixture)).toEqual(['Ad', 'Kullanıcı adı', 'Rol', 'Seviye', 'E-posta', 'Telefon', 'Durum', 'Doğrulama', 'İşlem']);
      expect(rows(fixture).map(row => [row[0], row[7]])).toEqual([
        ['Ada Admin', 'Hazır'], ['Ayşe Şahin', 'Hazır'], ['Burak Kaya', 'Kurulum bekliyor'], ['Cem Özer', 'Kurulum bekliyor']
      ]);
    });

    it('takes an installation it could not ask about for a real one', async () => {
      const fixture = await render(IN_REAL_USE, { demo: null });

      expect(headers(fixture)).toContain('Doğrulama');
    });

    it('asks for the rules once, and for the users again after a change', async () => {
      const fixture = await render();

      askAndFinish(fixture, () => rowOf(fixture, 'Ayşe Şahin'), 'Kapat', 'Kapatmayı tamamla');
      await answer(call('POST', `${USERS}/u-ayse/close`), null);
      await reload(fixture, [{ ...ayse, active: false }, deniz, elif, umut]);

      // backend.verify() finds the call for the rules if there was a second
      expect(rows(fixture)[0][6]).toBe('Kapalı');
    });

    it('shows the list that was asked for last, whichever answer comes last', async () => {
      const fixture = await render();
      const store = fixture.debugElement.injector.get(UsersStore);

      void store.load();
      void store.load();
      await settle();
      const [older, newer] = backend.match(r => r.method === 'GET' && r.url === USERS);
      newer.flush([ayse]);
      older.flush(IN_DEMO);
      await show(fixture);

      expect(rows(fixture).map(row => row[0])).toEqual(['Ayşe Şahin']);
    });

    it('says when the users cannot be loaded, not that there are none, and loads them again on request', async () => {
      await configure(true);
      const fixture = TestBed.createComponent(UsersPage);
      fixture.detectChanges();
      backend.expectOne(USERS).flush(null, FAILED);
      backend.expectOne(POLICIES).flush(LEVELS_0_TO_5);
      await show(fixture);

      expect(el(fixture).querySelector('table')).toBeNull();
      expect(alerts(el(fixture))).toEqual(['Bilgiler alınamadı. Tekrar dene']);

      click(fixture, buttonIn(el(fixture), 'Tekrar dene'));
      await settle();
      backend.expectOne(USERS).flush(IN_DEMO);
      backend.expectOne(POLICIES).flush(LEVELS_0_TO_5);
      await show(fixture);

      expect(alerts(el(fixture))).toEqual([]);
      expect(rows(fixture)).toHaveLength(4);
    });
  });

  describe('the demo\'s own accounts', () => {
    it('offer no change, closing or opening, and say Demo hesabı instead', async () => {
      const fixture = await render();

      for (const name of ['Deniz Yılmaz', 'Elif Demir', 'Umut Aydın']) {
        const row = rowOf(fixture, name);
        expect(buttonsIn(row), name).toEqual([]);
        expect(text(row.querySelector('td:last-child')), name).toBe('Demo hesabı');
      }
    });

    it('leave an account that an admin added its change and its closing', async () => {
      const fixture = await render();

      const row = rowOf(fixture, 'Ayşe Şahin');

      expect(buttonsIn(row)).toEqual(['Düzenle Ayşe Şahin', 'Kapat Ayşe Şahin']);
      expect(text(row)).not.toContain('Demo hesabı');
    });

    it('are Demo account in English', async () => {
      localStorage.setItem('mlas.lang', 'en');

      const fixture = await render();

      expect(text(rowOf(fixture, 'Elif Demir').querySelector('td:last-child'))).toBe('Demo account');
      expect(buttonsIn(rowOf(fixture, 'Ayşe Şahin'))).toEqual(['Edit Ayşe Şahin', 'Close Ayşe Şahin']);
    });
  });

  describe('closing and opening', () => {
    it('asks before it closes: Kapat posts nothing, and gives way to what finishes it and what gives it up, which name the person', async () => {
      const fixture = await render();
      const row = () => rowOf(fixture, 'Ayşe Şahin');

      click(fixture, buttonIn(row(), 'Kapat'));

      backend.expectNone(`${USERS}/u-ayse/close`);
      expect(buttonsIn(row())).toEqual(['Düzenle Ayşe Şahin', 'Kapatmayı tamamla Ayşe Şahin', 'Vazgeç Ayşe Şahin']);
      expect(document.activeElement).toBe(buttonIn(row(), 'Kapatmayı tamamla'));
    });

    it('posts when Kapatmayı tamamla is pressed, and the row shows Kapalı and Yeniden aç', async () => {
      const fixture = await render();
      const row = () => rowOf(fixture, 'Ayşe Şahin');

      askAndFinish(fixture, row, 'Kapat', 'Kapatmayı tamamla');
      const sent = call('POST', `${USERS}/u-ayse/close`);
      expect(sent.request.body).toBeNull();
      await answer(sent, null);
      await reload(fixture, [{ ...ayse, active: false }, deniz, elif, umut]);

      expect(cellsOf(row())[6]).toBe('Kapalı');
      expect(buttonsIn(row())).toEqual(['Düzenle Ayşe Şahin', 'Yeniden aç Ayşe Şahin']);
    });

    it('posts nothing when Vazgeç is pressed, and gives the cursor back to Kapat', async () => {
      const fixture = await render();
      const row = () => rowOf(fixture, 'Ayşe Şahin');
      click(fixture, buttonIn(row(), 'Kapat'));

      click(fixture, buttonIn(row(), 'Vazgeç'));

      backend.expectNone(r => r.method === 'POST');
      expect(buttonsIn(row())).toEqual(['Düzenle Ayşe Şahin', 'Kapat Ayşe Şahin']);
      expect(document.activeElement).toBe(buttonIn(row(), 'Kapat'));
    });

    it.each([
      ['Kapat', 'Kapatmayı tamamla', 'close', null, null],
      ['Şifreyi sıfırla', 'Şifre sıfırlamayı tamamla', 'reset-password', { oneTimePassword: ONE_TIME }, CODE],
      ['Kodu sıfırla', 'Kod sıfırlamayı tamamla', 'reset-code', null, CODE]
    ])('asks before %s posts anything, and posts when %s is pressed, with the admin\'s code where it asks for one', async (action, finishing, path, answered, code) => {
      const fixture = await render(IN_REAL_USE, { demo: false });
      const row = () => rowOf(fixture, 'Cem Özer');

      click(fixture, buttonIn(row(), action));

      backend.expectNone(`${USERS}/a-cem/${path}`);
      expect(buttonsIn(row())).not.toContain(`${action} Cem Özer`);
      expect(buttonsIn(row())).toContain(`${finishing} Cem Özer`);
      expect(field(fixture, ROW_CODE) !== null).toBe(code !== null);
      if (code) type(fixture, ROW_CODE, code);
      click(fixture, buttonIn(row(), finishing));
      const sent = call('POST', `${USERS}/a-cem/${path}`);
      expect(sent.request.body).toBeNull();
      expect(sent.request.headers.get('X-One-Time-Code')).toBe(code);
      await answer(sent, answered);
      await reload(fixture, IN_REAL_USE);
    });

    it('asks one question at a time: another action, a panel, or Yeniden aç takes the open one back', async () => {
      const fixture = await render([ada, { ...burak, active: false }, cem], { demo: false });
      const asked = () => finishers(fixture, 'tamamla');

      click(fixture, buttonIn(rowOf(fixture, 'Ada Admin'), 'Kapat'));
      expect(asked()).toEqual(['Kapatmayı tamamla Ada Admin']);
      click(fixture, buttonIn(rowOf(fixture, 'Cem Özer'), 'Şifreyi sıfırla'));
      expect(asked()).toEqual(['Şifre sıfırlamayı tamamla Cem Özer']);
      click(fixture, buttonIn(rowOf(fixture, 'Cem Özer'), 'Düzenle'));
      expect(asked()).toEqual([]);

      click(fixture, buttonIn(rowOf(fixture, 'Cem Özer'), 'Kodu sıfırla'));
      expect(asked()).toEqual(['Kod sıfırlamayı tamamla Cem Özer']);
      click(fixture, el(fixture).querySelector('button[data-focus="add"]') as HTMLButtonElement);
      expect(asked()).toEqual([]);

      click(fixture, buttonIn(rowOf(fixture, 'Ada Admin'), 'Kapat'));
      expect(asked()).toEqual(['Kapatmayı tamamla Ada Admin']);
      click(fixture, buttonIn(rowOf(fixture, 'Burak Kaya'), 'Yeniden aç'));
      expect(asked()).toEqual([]);
      await answer(call('POST', `${USERS}/a-burak/reopen`), null);
      await reload(fixture, [ada, burak, cem]);
    });

    /** A question asked beside an open form is not the form's: it goes when the form finishes, however it does. */
    describe('a question that is open while a form is', () => {
      it('is taken back when the add hands the password over', async () => {
        const fixture = await render([ada, burak], { demo: false });
        fillAdd(fixture);
        click(fixture, buttonIn(rowOf(fixture, 'Burak Kaya'), 'Kapat'));
        expect(finishers(fixture, 'tamamla')).toEqual(['Kapatmayı tamamla Burak Kaya']);

        click(fixture, submit(fixture));
        await finishAdd(fixture, { user: { ...ayse, ready: false }, oneTimePassword: ONE_TIME }, [ada, burak, { ...ayse, ready: false }]);

        expect(text(panel(fixture)!.querySelector('h2'))).toBe('Kullanıcı eklendi');
        expect(finishers(fixture, 'tamamla')).toEqual([]);
        expect(buttonIn(rowOf(fixture, 'Burak Kaya'), 'Kapat')).toBeDefined();
        backend.expectNone(r => r.method === 'POST');
      });

      it('is taken back when a change is saved', async () => {
        const fixture = await render();
        click(fixture, buttonIn(rowOf(fixture, 'Ayşe Şahin'), 'Düzenle'));
        click(fixture, buttonIn(rowOf(fixture, 'Ayşe Şahin'), 'Kapat'));
        expect(finishers(fixture, 'tamamla')).toEqual(['Kapatmayı tamamla Ayşe Şahin']);

        click(fixture, submit(fixture));
        await answer(call('PUT', `${USERS}/u-ayse`), ayse);
        await reload(fixture, IN_DEMO);

        expect(panel(fixture)).toBeNull();
        expect(finishers(fixture, 'tamamla')).toEqual([]);
        backend.expectNone(r => r.method === 'POST');
      });

      it('is taken back when the form is given up', async () => {
        const fixture = await render(IN_REAL_USE, { demo: false });
        click(fixture, buttonIn(rowOf(fixture, 'Burak Kaya'), 'Düzenle'));
        click(fixture, buttonIn(rowOf(fixture, 'Cem Özer'), 'Kapat'));
        expect(finishers(fixture, 'tamamla')).toEqual(['Kapatmayı tamamla Cem Özer']);

        click(fixture, buttonIn(panel(fixture), 'Vazgeç'));

        expect(panel(fixture)).toBeNull();
        expect(finishers(fixture, 'tamamla')).toEqual([]);
        backend.expectNone(r => r.method === 'POST');
      });
    });

    it('posts Yeniden aç of a trader at once, without a code, and the row is Etkin again', async () => {
      const fixture = await render([{ ...burak, active: false }, deniz]);

      click(fixture, buttonIn(rowOf(fixture, 'Burak Kaya'), 'Yeniden aç'));
      const sent = call('POST', `${USERS}/a-burak/reopen`);
      expect(sent.request.body).toBeNull();
      expect(sent.request.headers.get('X-One-Time-Code')).toBeNull();
      await answer(sent, null);
      await reload(fixture, [burak, deniz]);

      expect(cellsOf(rowOf(fixture, 'Burak Kaya'))[6]).toBe('Etkin');
      expect(buttonsIn(rowOf(fixture, 'Burak Kaya'))).toEqual(['Düzenle Burak Kaya', 'Kapat Burak Kaya']);
      expect(announced(fixture)).toBe('Burak Kaya: Etkin');
      expect(document.activeElement).toBe(buttonIn(rowOf(fixture, 'Burak Kaya'), 'Kapat'));
    });

    it('finishes the question with Enter in the code field once the code is six digits, and does nothing before', async () => {
      const fixture = await render([{ ...ayse, active: false }, deniz]);
      const row = () => rowOf(fixture, 'Ayşe Şahin');
      const enter = () => {
        field(fixture, ROW_CODE).dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));
        fixture.detectChanges();
      };

      click(fixture, buttonIn(row(), 'Yeniden aç'));
      type(fixture, ROW_CODE, '48291');
      enter();
      backend.expectNone(`${USERS}/u-ayse/reopen`);

      type(fixture, ROW_CODE, CODE);
      enter();
      const sent = call('POST', `${USERS}/u-ayse/reopen`);
      expect(sent.request.headers.get('X-One-Time-Code')).toBe(CODE);
      await answer(sent, null);
      await reload(fixture, [ayse, deniz]);
    });

    it('asks before it opens the account of an approver or an admin again, for the admin\'s code, and posts it with the code', async () => {
      const fixture = await render([{ ...ayse, active: false }, { ...ada, active: false }, deniz]);
      const row = () => rowOf(fixture, 'Ayşe Şahin');

      click(fixture, buttonIn(row(), 'Yeniden aç'));

      backend.expectNone(`${USERS}/u-ayse/reopen`);
      expect(buttonsIn(row())).toEqual(['Düzenle Ayşe Şahin', 'Yeniden açmayı tamamla Ayşe Şahin', 'Vazgeç Ayşe Şahin']);
      expect(labelsIn(row())).toEqual(['Doğrulama kodu']);
      expect(document.activeElement).toBe(field(fixture, ROW_CODE));
      expect(buttonIn(row(), 'Yeniden açmayı tamamla')!.disabled).toBe(true);

      type(fixture, ROW_CODE, '482 913');
      expect(buttonIn(row(), 'Yeniden açmayı tamamla')!.disabled).toBe(false);
      click(fixture, buttonIn(row(), 'Yeniden açmayı tamamla'));
      const sent = call('POST', `${USERS}/u-ayse/reopen`);
      expect(sent.request.headers.get('X-One-Time-Code')).toBe(CODE);
      await answer(sent, null);
      await reload(fixture, [ayse, { ...ada, active: false }, deniz]);

      expect(cellsOf(row())[6]).toBe('Etkin');
      expect(field(fixture, ROW_CODE)).toBeNull();
      expect(announced(fixture)).toBe('Ayşe Şahin: Etkin');
      expect(document.activeElement).toBe(buttonIn(row(), 'Kapat'));
      // an admin is asked the same
      click(fixture, buttonIn(rowOf(fixture, 'Ada Admin'), 'Yeniden aç'));
      expect(buttonsIn(rowOf(fixture, 'Ada Admin'))).toContain('Yeniden açmayı tamamla Ada Admin');
    });

    it('posts nothing when Vazgeç is pressed after Yeniden aç, and gives the cursor back to Yeniden aç', async () => {
      const fixture = await render([{ ...ayse, active: false }, deniz]);
      const row = () => rowOf(fixture, 'Ayşe Şahin');
      click(fixture, buttonIn(row(), 'Yeniden aç'));

      click(fixture, buttonIn(row(), 'Vazgeç'));

      backend.expectNone(r => r.method === 'POST');
      expect(buttonsIn(row())).toEqual(['Düzenle Ayşe Şahin', 'Yeniden aç Ayşe Şahin']);
      expect(document.activeElement).toBe(buttonIn(row(), 'Yeniden aç'));
    });

    it('puts the cursor on the button the row has now, which the one pressed gave way to', async () => {
      const fixture = await render();
      askAndFinish(fixture, () => rowOf(fixture, 'Ayşe Şahin'), 'Kapat', 'Kapatmayı tamamla');
      await answer(call('POST', `${USERS}/u-ayse/close`), null);
      await reload(fixture, [{ ...ayse, active: false }, deniz, elif, umut]);

      expect(document.activeElement).toBe(buttonIn(rowOf(fixture, 'Ayşe Şahin'), 'Yeniden aç'));
    });

    it('tells a screen reader how the row ended up', async () => {
      const fixture = await render();
      expect(announced(fixture)).toBe('');

      askAndFinish(fixture, () => rowOf(fixture, 'Ayşe Şahin'), 'Kapat', 'Kapatmayı tamamla');
      await answer(call('POST', `${USERS}/u-ayse/close`), null);
      await reload(fixture, [{ ...ayse, active: false }, deniz, elif, umut]);

      expect(announced(fixture)).toBe('Ayşe Şahin: Kapalı');
    });

    it('does not finish what it asked within 400 ms of the question, and does from 400 ms on', async () => {
      guardDelay.ms = 400;
      vi.useFakeTimers({ toFake: ['Date'] });
      try {
        const fixture = await render();
        click(fixture, buttonIn(rowOf(fixture, 'Ayşe Şahin'), 'Kapat'));
        const finish = () => buttonIn(rowOf(fixture, 'Ayşe Şahin'), 'Kapatmayı tamamla')!;

        vi.advanceTimersByTime(399);
        click(fixture, finish());
        backend.expectNone(`${USERS}/u-ayse/close`);

        vi.advanceTimersByTime(1);
        click(fixture, finish());
        call('POST', `${USERS}/u-ayse/close`);
      } finally {
        guardDelay.ms = 0;
        vi.useRealTimers();
      }
    });

    it('sends nothing twice while the first is on its way', async () => {
      const fixture = await render();
      click(fixture, buttonIn(rowOf(fixture, 'Ayşe Şahin'), 'Kapat'));
      const finish = buttonIn(rowOf(fixture, 'Ayşe Şahin'), 'Kapatmayı tamamla')!;

      // both presses come before the screen has drawn the first one's effect
      finish.click();
      finish.click();
      fixture.detectChanges();

      const sent = backend.match(`${USERS}/u-ayse/close`);
      expect(sent).toHaveLength(1);
      expect(buttonIn(rowOf(fixture, 'Ayşe Şahin'), 'Kapat')!.disabled).toBe(true);
      sent[0].flush(null);
      await settle();
      await reload(fixture, IN_DEMO);
    });

    it('says in its own words why the last admin cannot be closed, and not in the server\'s', async () => {
      const fixture = await render(IN_REAL_USE, { demo: false });

      askAndFinish(fixture, () => rowOf(fixture, 'Ada Admin'), 'Kapat', 'Kapatmayı tamamla');
      await answer(call('POST', `${USERS}/a-ada/close`), { reason: 'LAST_ADMIN', detail: 'The last active admin cannot be closed.', status: 409 }, CONFLICT);
      fixture.detectChanges();

      expect(alerts(el(fixture))).toEqual(['Ada Admin: Son etkin yönetici kapatılamaz.']);
      expect(text(el(fixture))).not.toContain('The last active admin');
      // nothing changed: the row is open, the question is gone, and the button that was pressed is there to press again
      expect(cellsOf(rowOf(fixture, 'Ada Admin'))[6]).toBe('Etkin');
      expect(finishers(fixture, 'tamamla')).toEqual([]);
      expect(document.activeElement).toBe(buttonIn(rowOf(fixture, 'Ada Admin'), 'Kapat'));
    });

    it('says in its own words that nobody closes their own account, if the server says so', async () => {
      const fixture = await render(IN_REAL_USE, { demo: false });

      askAndFinish(fixture, () => rowOf(fixture, 'Ada Admin'), 'Kapat', 'Kapatmayı tamamla');
      await answer(call('POST', `${USERS}/a-ada/close`), { reason: 'OWN_ACCOUNT', detail: 'An admin cannot close their own account.', status: 409 }, CONFLICT);
      fixture.detectChanges();

      expect(alerts(el(fixture))).toEqual(['Ada Admin: Kendi hesabınızı kapatamazsınız.']);
    });

    it('says only that the action failed when the server names no reason it knows, and never repeats its English', async () => {
      const fixture = await render();

      askAndFinish(fixture, () => rowOf(fixture, 'Ayşe Şahin'), 'Kapat', 'Kapatmayı tamamla');
      await answer(call('POST', `${USERS}/u-ayse/close`), { reason: 'SOMETHING_NEW', detail: 'Something new happened.', status: 409 }, CONFLICT);
      fixture.detectChanges();

      expect(alerts(el(fixture))).toEqual(['Ayşe Şahin: İşlem yapılamadı.']);
      expect(text(el(fixture))).not.toContain('Something new happened.');
    });

    it('takes the message away when the next action starts', async () => {
      const fixture = await render();
      askAndFinish(fixture, () => rowOf(fixture, 'Ayşe Şahin'), 'Kapat', 'Kapatmayı tamamla');
      await answer(call('POST', `${USERS}/u-ayse/close`), null, FAILED);
      fixture.detectChanges();
      expect(alerts(el(fixture))).toHaveLength(1);

      askAndFinish(fixture, () => rowOf(fixture, 'Ayşe Şahin'), 'Kapat', 'Kapatmayı tamamla');

      expect(alerts(el(fixture))).toEqual([]);
      await answer(call('POST', `${USERS}/u-ayse/close`), null);
      await reload(fixture, IN_DEMO);
    });
  });

  /** R32: an admin does not lock themselves out. */
  describe('the row of the admin who is signed in', () => {
    const bora = user({ id: 'a-bora', username: 'bora.admin', displayName: 'Bora Admin', email: 'bora@example.com', phoneNumber: '+905550000101', role: 'ADMIN' });
    const admins = [ada, bora, burak];

    it('has neither Kapat nor Şifreyi sıfırla, and keeps Düzenle and Kodu sıfırla; the rows of the others have them all', async () => {
      signIn(ada);

      const fixture = await render(admins, { demo: false });

      expect(buttonsIn(rowOf(fixture, 'Ada Admin'))).toEqual(['Düzenle Ada Admin', 'Kodu sıfırla Ada Admin']);
      expect(buttonsIn(rowOf(fixture, 'Bora Admin'))).toEqual(['Düzenle Bora Admin', 'Kapat Bora Admin', 'Şifreyi sıfırla Bora Admin', 'Kodu sıfırla Bora Admin']);
      expect(buttonsIn(rowOf(fixture, 'Burak Kaya'))).toEqual(['Düzenle Burak Kaya', 'Kapat Burak Kaya', 'Şifreyi sıfırla Burak Kaya']);
    });

    it('is no different in the list of a phone', async () => {
      signIn(ada);
      screen(true);

      const fixture = await render(admins, { demo: false });
      const names = Array.from(el(fixture).querySelectorAll('ul.rows > li')).map(item => buttonsIn(item));

      expect(names).toEqual([
        ['Düzenle Ada Admin', 'Kodu sıfırla Ada Admin'],
        ['Düzenle Bora Admin', 'Kapat Bora Admin', 'Şifreyi sıfırla Bora Admin', 'Kodu sıfırla Bora Admin'],
        ['Düzenle Burak Kaya', 'Kapat Burak Kaya', 'Şifreyi sıfırla Burak Kaya']
      ]);
    });

    it('posts its own code reset once and signs out at once: no list is loaded, no call is made, and no notice says the session expired', async () => {
      signIn(ada);
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
      const fixture = await render(admins, { demo: false });

      askAndFinish(fixture, () => rowOf(fixture, 'Ada Admin'), 'Kodu sıfırla', 'Kod sıfırlamayı tamamla', CODE);
      const sent = call('POST', `${USERS}/a-ada/reset-code`);
      expect(sent.request.body).toBeNull();
      await answer(sent, null);
      fixture.detectChanges();

      expect(sessionStorage.getItem('mlas.token')).toBeNull();
      expect(sessionStorage.getItem('mlas.user')).toBeNull();
      // the app's own sign-out: to the login page, with no reason (not ?reason=expired)
      expect(navigate).toHaveBeenCalledExactlyOnceWith(['/login'], {});
      backend.expectNone(() => true);
    });

    it('stays signed in, with the reason, when its own code reset is turned down', async () => {
      signIn(ada);
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
      const fixture = await render(admins, { demo: false });

      askAndFinish(fixture, () => rowOf(fixture, 'Ada Admin'), 'Kodu sıfırla', 'Kod sıfırlamayı tamamla', CODE);
      await answer(call('POST', `${USERS}/a-ada/reset-code`), { reason: 'DEMO_DATA', detail: 'Not available with the demo data.', status: 409 }, CONFLICT);
      fixture.detectChanges();

      expect(alerts(el(fixture))).toEqual(['Ada Admin: Demo verisi açıkken bu işlem yapılamaz.']);
      expect(sessionStorage.getItem('mlas.token')).not.toBeNull();
      expect(navigate).not.toHaveBeenCalled();
      expect(document.activeElement).toBe(buttonIn(rowOf(fixture, 'Ada Admin'), 'Kodu sıfırla'));
    });

    it('loads the list again after the code reset of another admin, as after anyone\'s, and stays signed in', async () => {
      signIn(ada);
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
      const fixture = await render(admins, { demo: false });

      askAndFinish(fixture, () => rowOf(fixture, 'Bora Admin'), 'Kodu sıfırla', 'Kod sıfırlamayı tamamla', CODE);
      await answer(call('POST', `${USERS}/a-bora/reset-code`), null);
      await reload(fixture, [ada, { ...bora, ready: false }, burak]);

      expect(cellsOf(rowOf(fixture, 'Bora Admin'))[7]).toBe('Kurulum bekliyor');
      expect(announced(fixture)).toBe('Bora Admin: Kurulum bekliyor');
      expect(navigate).not.toHaveBeenCalled();
      expect(sessionStorage.getItem('mlas.token')).not.toBeNull();
    });
  });

  describe('adding a user', () => {
    it('opens a panel headed Kullanıcı ekle with the fields of a new user, and the cursor in the first', async () => {
      const fixture = await render();
      expect(panel(fixture)).toBeNull();

      click(fixture, buttonIn(el(fixture), 'Kullanıcı ekle'));

      expect(panel(fixture)!.getAttribute('role')).toBe('region');
      expect(text(panel(fixture)!.querySelector('h2'))).toBe('Kullanıcı ekle');
      expect(panel(fixture)!.getAttribute('aria-labelledby')).toBe(panel(fixture)!.querySelector('h2')!.id);
      expect(labelsIn(panel(fixture))).toEqual(['Ad', 'Kullanıcı adı', 'E-posta', 'Telefon', 'Rol']);
      expect(document.activeElement).toBe(field(fixture, 'uf-name'));
      expect(text(submit(fixture))).toBe('Ekle');
    });

    it('posts a level-3 approver, and in the demo says Şifre: demo', async () => {
      const fixture = await render();
      fillAdd(fixture);

      click(fixture, submit(fixture));
      const sent = call('POST', USERS);
      expect(sent.request.body).toEqual({
        displayName: 'Ayşe Şahin', username: 'ayse.sahin', email: 'ayse.sahin@sirket.com', phoneNumber: '+905551234567', role: 'APPROVER', approvalLevel: 3
      });
      await answer(sent, { user: ayse, oneTimePassword: null }, CREATED);
      await reload(fixture, IN_DEMO);

      expect(text(panel(fixture)!.querySelector('h2'))).toBe('Kullanıcı eklendi');
      expect(text(panel(fixture)!.querySelector('.secret'))).toBe('Şifre: demo');
      expect(factsIn(panel(fixture))).toEqual({ 'Ad': 'Ayşe Şahin', 'Kullanıcı adı': 'ayse.sahin' });
      expect(text(panel(fixture))).not.toContain('Tek seferlik şifre');
      // the password of the demo is on every screen of the demo: there is nothing to say of it being shown once
      expect(panel(fixture)!.querySelector('.note')).toBeNull();
      expect(buttonsIn(panel(fixture)!)).toEqual(['Kapat']);
      // the form is gone, and the list has the new row
      expect(panel(fixture)!.querySelector('form')).toBeNull();
      expect(rows(fixture).map(row => row[0])).toContain('Ayşe Şahin');
    });

    it('opens empty when Kullanıcı ekle is pressed while the form of another person is open', async () => {
      const fixture = await render();
      click(fixture, buttonIn(rowOf(fixture, 'Ayşe Şahin'), 'Düzenle'));
      expect(field(fixture, 'uf-name').value).toBe('Ayşe Şahin');

      click(fixture, buttonIn(el(fixture), 'Kullanıcı ekle'));

      expect(text(panel(fixture)!.querySelector('h2'))).toBe('Kullanıcı ekle');
      expect(field(fixture, 'uf-name').value).toBe('');
      expect(field(fixture, 'uf-username')).not.toBeNull();
    });

    /** The one-time password has a screen to arrive on: nothing replaces the form while the add is on its way. */
    describe('while an add is on its way', () => {
      it('nothing replaces the form, however fast it is pressed: Vazgeç, Kullanıcı ekle, Düzenle, and the actions that ask', async () => {
        const fixture = await render([ada, ayse], { demo: false });
        fillAdd(fixture);
        const add = el(fixture).querySelector('button[data-focus="add"]') as HTMLButtonElement;
        const row = () => rowOf(fixture, 'Ayşe Şahin');

        // the presses come before the screen has drawn that the add is on its way
        submit(fixture).click();
        [buttonIn(panel(fixture), 'Vazgeç'), add, buttonIn(row(), 'Düzenle'), buttonIn(row(), 'Kapat'), buttonIn(row(), 'Şifreyi sıfırla'),
          buttonIn(row(), 'Kodu sıfırla')].forEach(button => button!.click());
        fixture.detectChanges();

        expect(text(panel(fixture)!.querySelector('h2'))).toBe('Kullanıcı ekle');
        expect(field(fixture, 'uf-name').value).toBe('Ayşe Şahin');
        expect(finishers(fixture, 'tamamla')).toEqual([]);
        // the add is the one call on its way
        const sent = backend.match(r => r.method !== 'GET');
        expect(sent.map(r => `${r.request.method} ${r.request.url}`)).toEqual([`POST ${USERS}`]);
        sent[0].flush({ user: ayse, oneTimePassword: ONE_TIME }, CREATED);
        await settle();
        await reload(fixture, [ada, ayse]);
      });

      it('offers nothing that would: Vazgeç, Ekle, Kullanıcı ekle and every button of the rows are off', async () => {
        const fixture = await render([ada, ayse], { demo: false });
        fillAdd(fixture);

        click(fixture, submit(fixture));

        const off = (button: HTMLButtonElement | undefined) => button?.disabled;
        expect(off(buttonIn(panel(fixture), 'Vazgeç'))).toBe(true);
        expect(off(submit(fixture))).toBe(true);
        expect(off(el(fixture).querySelector('button[data-focus="add"]') as HTMLButtonElement)).toBe(true);
        for (const name of ['Düzenle', 'Kapat', 'Şifreyi sıfırla', 'Kodu sıfırla']) {
          expect(off(buttonIn(rowOf(fixture, 'Ayşe Şahin'), name)), name).toBe(true);
        }
        backend.match(r => r.method === 'POST')[0].flush({ user: ayse, oneTimePassword: ONE_TIME }, CREATED);
        await settle();
        await reload(fixture, [ada, ayse]);
        // and the screen is as it was once the answer has come
        expect(off(buttonIn(rowOf(fixture, 'Ayşe Şahin'), 'Düzenle'))).toBe(false);
        expect(off(el(fixture).querySelector('button[data-focus="add"]') as HTMLButtonElement)).toBe(false);
      });

      it('shows the one-time password as soon as the add is answered, before the list is loaded again', async () => {
        const fixture = await render([ada], { demo: false });
        fillAdd(fixture);
        click(fixture, submit(fixture));

        await answer(call('POST', USERS), { user: { ...ayse, ready: false }, oneTimePassword: ONE_TIME }, CREATED);
        fixture.detectChanges();

        // the list is asked for, and has not answered
        const list = call('GET', USERS);
        expect(text(panel(fixture)!.querySelector('h2'))).toBe('Kullanıcı eklendi');
        expect(text(panel(fixture)!.querySelector('.secret'))).toContain(`Tek seferlik şifre: ${ONE_TIME}`);
        expect(rows(fixture).map(row => row[0])).toEqual(['Ada Admin']);
        list.flush([ada, { ...ayse, ready: false }]);
        await show(fixture);
        expect(rows(fixture).map(row => row[0])).toEqual(['Ada Admin', 'Ayşe Şahin']);
        expect(text(panel(fixture)!.querySelector('.secret'))).toContain(ONE_TIME);
      });
    });

    /** The other way round: what is on its way from a row must not make a form over that is filled in. */
    it('keeps a form that is filled in from sending and from being given up while a reset of a password is on its way, however fast it is pressed', async () => {
      const fixture = await render([ada, burak], { demo: false });
      fillAdd(fixture);
      click(fixture, buttonIn(rowOf(fixture, 'Burak Kaya'), 'Şifreyi sıfırla'));
      type(fixture, ROW_CODE, CODE);
      // the buttons are taken before the finishing press: the screen has not drawn that the reset is on its way, so they are still on, and only the guards of the code stand in the way
      const finish = buttonIn(rowOf(fixture, 'Burak Kaya'), 'Şifre sıfırlamayı tamamla')!;
      const send = submit(fixture);
      const giveUp = buttonIn(panel(fixture), 'Vazgeç')!;

      finish.click();
      send.click();
      giveUp.click();
      fixture.detectChanges();

      // the form is still there, as it was filled in, and its buttons are off now that the screen has drawn the reset
      expect(text(panel(fixture)!.querySelector('h2'))).toBe('Kullanıcı ekle');
      expect(field(fixture, 'uf-name').value).toBe('Ayşe Şahin');
      expect(submit(fixture).disabled).toBe(true);
      expect(buttonIn(panel(fixture), 'Vazgeç')!.disabled).toBe(true);
      // the reset is the one call on its way
      const sent = backend.match(r => r.method !== 'GET');
      expect(sent.map(r => `${r.request.method} ${r.request.url}`)).toEqual([`POST ${USERS}/a-burak/reset-password`]);
      sent[0].flush({ oneTimePassword: ONE_TIME });
      await settle();
      fixture.detectChanges();
      expect(text(panel(fixture)!.querySelector('h2'))).toBe('Şifre sıfırlandı');
      await reload(fixture, [ada, burak]);
    });

    describe('outside the demo', () => {
      const added = { user: { ...ayse, ready: false }, oneTimePassword: ONE_TIME };

      /** Adds the approver, and answers with a one-time password. */
      async function addAyse(): Promise<ComponentFixture<UsersPage>> {
        const fixture = await render([ada], { demo: false });
        fillAdd(fixture);
        click(fixture, submit(fixture));
        await finishAdd(fixture, added, [ada, added.user]);
        return fixture;
      }

      it('shows the one-time password with a copy button', async () => {
        const fixture = await addAyse();

        expect(text(panel(fixture)!.querySelector('h2'))).toBe('Kullanıcı eklendi');
        expect(text(panel(fixture)!.querySelector('.secret'))).toContain(`Tek seferlik şifre: ${ONE_TIME}`);
        expect(text(panel(fixture)!.querySelector('.note'))).toBe('Bu şifre bir daha gösterilmez.');
        expect(text(panel(fixture))).not.toContain('Şifre: demo');
        expect(buttonsIn(panel(fixture)!)).toEqual(['Kopyala Tek seferlik şifre', 'Kapat']);
        expect(rows(fixture).map(row => row[7])).toEqual(['Hazır', 'Kurulum bekliyor']);
      });

      it('copies it, and says it did', async () => {
        const writeText = vi.fn().mockResolvedValue(undefined);
        Object.defineProperty(navigator, 'clipboard', { configurable: true, value: { writeText } });
        const fixture = await addAyse();

        click(fixture, buttonIn(panel(fixture), 'Kopyala'));
        await settle();
        fixture.detectChanges();

        expect(writeText).toHaveBeenCalledExactlyOnceWith(ONE_TIME);
        expect(buttonsIn(panel(fixture)!)).toEqual(['Kopyalandı Tek seferlik şifre', 'Kapat']);
        expect(text(panel(fixture)!.querySelector('.sr-only[aria-live="polite"]'))).toBe('Kopyalandı');
      });

      it('selects the password, to be copied by hand, where the browser refuses the copy', async () => {
        const writeText = vi.fn().mockRejectedValue(new Error('denied'));
        Object.defineProperty(navigator, 'clipboard', { configurable: true, value: { writeText } });
        const fixture = await addAyse();

        click(fixture, buttonIn(panel(fixture), 'Kopyala'));
        await settle();
        fixture.detectChanges();

        expect(window.getSelection()?.toString()).toBe(ONE_TIME);
        // it was not copied, and does not say so
        expect(buttonsIn(panel(fixture)!)).toEqual(['Kopyala Tek seferlik şifre', 'Kapat']);
        expect(text(panel(fixture)!.querySelector('.secret'))).toContain(ONE_TIME);
      });

      it('has no Kopyala where the browser has no clipboard at all, and the password stays there to be selected', async () => {
        delete (navigator as { clipboard?: unknown }).clipboard;
        const fixture = await addAyse();

        expect(buttonsIn(panel(fixture)!)).toEqual(['Kapat']);
        expect(text(panel(fixture)!.querySelector('.secret'))).toBe(`Tek seferlik şifre: ${ONE_TIME}`);
      });

      it('shows a new password as not copied yet when it replaces the one of the same person', async () => {
        const fixture = await addAyse();
        click(fixture, buttonIn(panel(fixture), 'Kopyala'));
        await settle();
        fixture.detectChanges();
        expect(buttonsIn(panel(fixture)!)).toEqual(['Kopyalandı Tek seferlik şifre', 'Kapat']);

        askAndFinish(fixture, () => rowOf(fixture, 'Ayşe Şahin'), 'Şifreyi sıfırla', 'Şifre sıfırlamayı tamamla', CODE);
        await answer(call('POST', `${USERS}/u-ayse/reset-password`), { oneTimePassword: 'w3bz-8nfa-q5dk-ym2r' });
        await reload(fixture, [ada, added.user]);

        expect(text(panel(fixture)!.querySelector('h2'))).toBe('Şifre sıfırlandı');
        expect(text(panel(fixture)!.querySelector('.secret'))).toContain('Tek seferlik şifre: w3bz-8nfa-q5dk-ym2r');
        expect(buttonsIn(panel(fixture)!)).toEqual(['Kopyala Tek seferlik şifre', 'Kapat']);
        expect(text(panel(fixture)!.querySelector('.sr-only[aria-live="polite"]'))).toBe('');
      });

      it('shows it once: it is gone from the screen, the store and the browser when the panel closes', async () => {
        const fixture = await addAyse();
        const store = fixture.debugElement.injector.get(UsersStore);
        expect(text(el(fixture))).toContain(ONE_TIME);
        expect(JSON.stringify(store.users())).not.toContain(ONE_TIME);

        click(fixture, buttonIn(panel(fixture), 'Kapat'));

        expect(panel(fixture)).toBeNull();
        expect(el(fixture).innerHTML).not.toContain(ONE_TIME);
        expect(JSON.stringify(store.users())).not.toContain(ONE_TIME);
        expect(JSON.stringify({ ...localStorage })).not.toContain(ONE_TIME);
        expect(JSON.stringify({ ...sessionStorage })).not.toContain(ONE_TIME);
        // and the cursor is back on the button that opened it
        expect(document.activeElement).toBe(buttonIn(el(fixture), 'Kullanıcı ekle'));
      });

      it('is not there when the panel is opened again', async () => {
        const fixture = await addAyse();
        click(fixture, buttonIn(panel(fixture), 'Kapat'));

        click(fixture, buttonIn(el(fixture), 'Kullanıcı ekle'));

        expect(el(fixture).innerHTML).not.toContain(ONE_TIME);
        expect(field(fixture, 'uf-name').value).toBe('');
      });

      it('stays on the screen when the list is loaded again meanwhile', async () => {
        const fixture = await addAyse();
        void fixture.debugElement.injector.get(UsersStore).load();
        await settle();
        call('GET', USERS).flush([ada, added.user]);
        await show(fixture);

        expect(text(panel(fixture)!.querySelector('.secret'))).toContain(ONE_TIME);
      });

      it('puts the cursor on the notice, where the admin reads the password', async () => {
        const fixture = await addAyse();

        expect(document.activeElement).toBe(panel(fixture));
      });
    });

    describe('closing the panel', () => {
      it('is done with Vazgeç, which sends nothing and gives the cursor back to Kullanıcı ekle', async () => {
        const fixture = await render();
        fillAdd(fixture);

        click(fixture, buttonIn(panel(fixture), 'Vazgeç'));

        expect(panel(fixture)).toBeNull();
        backend.expectNone(r => r.method === 'POST');
        expect(document.activeElement).toBe(buttonIn(el(fixture), 'Kullanıcı ekle'));
      });

      it('opens empty again, with no message, whatever was typed and turned back before', async () => {
        const fixture = await render();
        fillAdd(fixture, { name: '' });
        click(fixture, submit(fixture));
        expect(messagesIn(panel(fixture))).toHaveLength(1);
        click(fixture, buttonIn(panel(fixture), 'Vazgeç'));

        click(fixture, buttonIn(el(fixture), 'Kullanıcı ekle'));

        expect(field(fixture, 'uf-username').value).toBe('');
        expect(field(fixture, 'uf-role').value).toBe('');
        expect(messagesIn(panel(fixture))).toEqual([]);
      });
    });
  });

  describe('changing a user', () => {
    it('opens a panel headed Kullanıcıyı düzenle with what the person has, and the cursor in the first field', async () => {
      const fixture = await render();

      click(fixture, buttonIn(rowOf(fixture, 'Ayşe Şahin'), 'Düzenle'));

      expect(text(panel(fixture)!.querySelector('h2'))).toBe('Kullanıcıyı düzenle');
      expect(field(fixture, 'uf-name').value).toBe('Ayşe Şahin');
      expect(factsIn(panel(fixture))).toEqual({ 'Kullanıcı adı': 'ayse.sahin', 'Rol': 'Onaycı' });
      expect(document.activeElement).toBe(field(fixture, 'uf-name'));
    });

    it('nothing replaces the form of a change while it is on its way, Kullanıcı ekle included', async () => {
      const fixture = await render();
      click(fixture, buttonIn(rowOf(fixture, 'Ayşe Şahin'), 'Düzenle'));
      const add = el(fixture).querySelector('button[data-focus="add"]') as HTMLButtonElement;

      // the second press comes before the screen has drawn that the change is on its way
      submit(fixture).click();
      add.click();
      fixture.detectChanges();

      expect(text(panel(fixture)!.querySelector('h2'))).toBe('Kullanıcıyı düzenle');
      expect(field(fixture, 'uf-name').value).toBe('Ayşe Şahin');
      expect(add.disabled).toBe(true);
      await answer(call('PUT', `${USERS}/u-ayse`), ayse);
      await reload(fixture, IN_DEMO);
      // the change is done: the panel is closed, as it is after any change
      expect(panel(fixture)).toBeNull();
    });

    it('puts the changes, closes the panel, gives the cursor back to Düzenle and shows the new details', async () => {
      const fixture = await render();
      click(fixture, buttonIn(rowOf(fixture, 'Ayşe Şahin'), 'Düzenle'));
      type(fixture, 'uf-name', 'Ayşe Şahin Kaya');
      type(fixture, 'uf-phone', '+905559876543');
      pick(fixture, 'uf-level', '4');

      click(fixture, submit(fixture));
      const sent = call('PUT', `${USERS}/u-ayse`);
      expect(sent.request.body).toEqual({ displayName: 'Ayşe Şahin Kaya', email: 'ayse.sahin@sirket.com', phoneNumber: '+905559876543', approvalLevel: 4 });
      await answer(sent, { ...ayse, displayName: 'Ayşe Şahin Kaya' });
      await reload(fixture, [{ ...ayse, displayName: 'Ayşe Şahin Kaya', phoneNumber: '+905559876543', approvalLevel: 4 }, deniz, elif, umut]);

      expect(panel(fixture)).toBeNull();
      expect(rows(fixture)[0].slice(0, 7)).toEqual(['Ayşe Şahin Kaya', 'ayse.sahin', 'Onaycı', '4Yüksek', 'ayse.sahin@sirket.com', '+905559876543', 'Etkin']);
      expect(document.activeElement).toBe(buttonIn(rowOf(fixture, 'Ayşe Şahin Kaya'), 'Düzenle'));
    });

    it('opens the form of another person when Düzenle is pressed on another row, with nothing of the first in it', async () => {
      const fixture = await render(IN_REAL_USE, { demo: false });
      click(fixture, buttonIn(rowOf(fixture, 'Burak Kaya'), 'Düzenle'));
      type(fixture, 'uf-name', 'Başka Biri');
      click(fixture, submit(fixture));
      await answer(call('PUT', `${USERS}/a-burak`), null, FAILED);
      fixture.detectChanges();
      expect(alerts(panel(fixture))).toEqual(['Kullanıcı kaydedilemedi.']);

      click(fixture, buttonIn(rowOf(fixture, 'Cem Özer'), 'Düzenle'));

      expect(field(fixture, 'uf-name').value).toBe('Cem Özer');
      expect(field(fixture, 'uf-level').value).toBe('2');
      expect(alerts(panel(fixture))).toEqual([]);
      expect(document.activeElement).toBe(field(fixture, 'uf-name'));
    });

    it('closes with Vazgeç and gives the cursor back to Düzenle of that row', async () => {
      const fixture = await render();
      click(fixture, buttonIn(rowOf(fixture, 'Ayşe Şahin'), 'Düzenle'));

      click(fixture, buttonIn(panel(fixture), 'Vazgeç'));

      expect(panel(fixture)).toBeNull();
      expect(document.activeElement).toBe(buttonIn(rowOf(fixture, 'Ayşe Şahin'), 'Düzenle'));
    });
  });

  describe('outside the demo', () => {
    /** The widths the columns are given: every one but the e-mail's, which has what is left of the table's. */
    function columnsOf(fixture: ComponentFixture<UsersPage>): { fixed: number[]; table: number } {
      const table = el(fixture).querySelector('p-table table') as HTMLTableElement;
      const fixed = Array.from<HTMLElement>(table.querySelectorAll('thead th')).map(th => Number.parseInt(th.style.width, 10)).filter(Number.isFinite);
      return { fixed, table: Number.parseInt(table.style.minWidth, 10) };
    }

    it('fits a 1280-pixel window, and leaves the actions room for the widest of their buttons', async () => {
      const fixture = await render(IN_REAL_USE, { demo: false });

      const { fixed, table } = columnsOf(fixture);
      // every column but the e-mail's has its width: the actions' too
      expect(fixed).toHaveLength(8);
      // The page has 1230 pixels there inside the panel's borders, 1213 beside a scrollbar of 17 pixels (Chrome on
      // Windows): a table of 1210 is seen whole beside either.
      expect(table).toBeLessThanOrEqual(1210);
      // the actions wrap, and the widest of them on its own, Şifre sıfırlamayı tamamla or Finish the password reset,
      // takes about 175 pixels, with 12 of padding on each side of the cell: the actions' column is the last width
      expect(fixed[fixed.length - 1]).toBeGreaterThanOrEqual(200);
      // the e-mail has what is left, 162 pixels at the least
      expect(table - fixed.reduce((sum, width) => sum + width, 0)).toBeGreaterThanOrEqual(162);
    });

    it('gives a Turkish number its column whole', async () => {
      const fixture = await render(IN_REAL_USE, { demo: false });

      // +90 and ten digits take up to about 114 pixels at 13px, with 12 of padding on each side of the cell
      const phone = Array.from<HTMLElement>(el(fixture).querySelectorAll('p-table thead th')).find(th => th.textContent?.trim() === 'Telefon');
      expect(Number.parseInt(phone!.style.width, 10)).toBeGreaterThanOrEqual(138);
    });

    it('offers Şifreyi sıfırla to everyone, and Kodu sıfırla to the people who have a phone linked', async () => {
      const fixture = await render(IN_REAL_USE, { demo: false });

      expect(buttonsIn(rowOf(fixture, 'Ada Admin'))).toEqual(['Düzenle Ada Admin', 'Kapat Ada Admin', 'Şifreyi sıfırla Ada Admin', 'Kodu sıfırla Ada Admin']);
      expect(buttonsIn(rowOf(fixture, 'Burak Kaya'))).toEqual(['Düzenle Burak Kaya', 'Kapat Burak Kaya', 'Şifreyi sıfırla Burak Kaya']);
      expect(buttonsIn(rowOf(fixture, 'Cem Özer'))).toEqual(['Düzenle Cem Özer', 'Kapat Cem Özer', 'Şifreyi sıfırla Cem Özer', 'Kodu sıfırla Cem Özer']);
    });

    it('shows the new one-time password after Şifreyi sıfırla, and no longer once the panel is closed', async () => {
      const fixture = await render(IN_REAL_USE, { demo: false });

      askAndFinish(fixture, () => rowOf(fixture, 'Burak Kaya'), 'Şifreyi sıfırla', 'Şifre sıfırlamayı tamamla', CODE);
      const sent = call('POST', `${USERS}/a-burak/reset-password`);
      expect(sent.request.body).toBeNull();
      await answer(sent, { oneTimePassword: ONE_TIME });
      await reload(fixture, IN_REAL_USE);

      expect(text(panel(fixture)!.querySelector('h2'))).toBe('Şifre sıfırlandı');
      expect(factsIn(panel(fixture))).toEqual({ 'Ad': 'Burak Kaya', 'Kullanıcı adı': 'burak' });
      expect(text(panel(fixture)!.querySelector('.secret'))).toContain(`Tek seferlik şifre: ${ONE_TIME}`);
      expect(buttonsIn(panel(fixture)!)).toEqual(['Kopyala Tek seferlik şifre', 'Kapat']);
      expect(document.activeElement).toBe(panel(fixture));

      click(fixture, buttonIn(panel(fixture), 'Kapat'));

      expect(panel(fixture)).toBeNull();
      expect(el(fixture).innerHTML).not.toContain(ONE_TIME);
      expect(JSON.stringify(fixture.debugElement.injector.get(UsersStore).users())).not.toContain(ONE_TIME);
      expect(document.activeElement).toBe(buttonIn(rowOf(fixture, 'Burak Kaya'), 'Şifreyi sıfırla'));
    });

    it('shows the new one-time password as soon as the reset is answered, before the list is loaded again', async () => {
      const fixture = await render(IN_REAL_USE, { demo: false });
      askAndFinish(fixture, () => rowOf(fixture, 'Burak Kaya'), 'Şifreyi sıfırla', 'Şifre sıfırlamayı tamamla', CODE);

      await answer(call('POST', `${USERS}/a-burak/reset-password`), { oneTimePassword: ONE_TIME });
      fixture.detectChanges();

      const list = call('GET', USERS);
      expect(text(panel(fixture)!.querySelector('h2'))).toBe('Şifre sıfırlandı');
      expect(text(panel(fixture)!.querySelector('.secret'))).toContain(`Tek seferlik şifre: ${ONE_TIME}`);
      list.flush(IN_REAL_USE);
      await show(fixture);
      expect(text(panel(fixture)!.querySelector('.secret'))).toContain(ONE_TIME);
    });

    it('copies the new password as it copies a first one', async () => {
      const writeText = vi.fn().mockResolvedValue(undefined);
      Object.defineProperty(navigator, 'clipboard', { configurable: true, value: { writeText } });
      const fixture = await render(IN_REAL_USE, { demo: false });
      askAndFinish(fixture, () => rowOf(fixture, 'Burak Kaya'), 'Şifreyi sıfırla', 'Şifre sıfırlamayı tamamla', CODE);
      await answer(call('POST', `${USERS}/a-burak/reset-password`), { oneTimePassword: ONE_TIME });
      await reload(fixture, IN_REAL_USE);

      click(fixture, buttonIn(panel(fixture), 'Kopyala'));

      expect(writeText).toHaveBeenCalledExactlyOnceWith(ONE_TIME);
    });

    it('takes Kodu sıfırla to the server, and the row waits for the phone again', async () => {
      const fixture = await render(IN_REAL_USE, { demo: false });

      askAndFinish(fixture, () => rowOf(fixture, 'Ayşe Şahin'), 'Kodu sıfırla', 'Kod sıfırlamayı tamamla', CODE);
      const sent = call('POST', `${USERS}/u-ayse/reset-code`);
      expect(sent.request.body).toBeNull();
      await answer(sent, null);
      await reload(fixture, IN_REAL_USE.map(u => (u.id === 'u-ayse' ? { ...u, ready: false } : u)));

      expect(cellsOf(rowOf(fixture, 'Ayşe Şahin'))[7]).toBe('Kurulum bekliyor');
      expect(announced(fixture)).toBe('Ayşe Şahin: Kurulum bekliyor');
      expect(panel(fixture)).toBeNull();
      expect(document.activeElement).toBe(buttonIn(rowOf(fixture, 'Ayşe Şahin'), 'Kodu sıfırla'));
    });

    it('says in its own words what the server turned a reset down for', async () => {
      const fixture = await render(IN_REAL_USE, { demo: false });

      askAndFinish(fixture, () => rowOf(fixture, 'Cem Özer'), 'Kodu sıfırla', 'Kod sıfırlamayı tamamla', CODE);
      await answer(call('POST', `${USERS}/a-cem/reset-code`), { reason: 'NO_PHONE_FOR_ROLE', detail: 'Only approvers and admins have a phone linked.', status: 409 }, CONFLICT);
      fixture.detectChanges();

      expect(alerts(el(fixture))).toEqual(['Cem Özer: Bu rolün bağlı telefonu yok.']);
      expect(text(el(fixture))).not.toContain('Only approvers');
    });

    it('shows no panel when the reset of a password fails', async () => {
      const fixture = await render(IN_REAL_USE, { demo: false });

      askAndFinish(fixture, () => rowOf(fixture, 'Burak Kaya'), 'Şifreyi sıfırla', 'Şifre sıfırlamayı tamamla', CODE);
      await answer(call('POST', `${USERS}/a-burak/reset-password`), null, FAILED);
      fixture.detectChanges();

      expect(panel(fixture)).toBeNull();
      expect(alerts(el(fixture))).toEqual(['Burak Kaya: İşlem yapılamadı.']);
      expect(document.activeElement).toBe(buttonIn(rowOf(fixture, 'Burak Kaya'), 'Şifreyi sıfırla'));
    });
  });

  describe('the admin\'s code in a question', () => {
    const endsIn = (seconds: number) => new Date(Date.now() + seconds * 1000).toISOString();
    const codeBox = (fixture: ComponentFixture<unknown>) => field(fixture, ROW_CODE);

    it('stands in the question of every action that asks for it, and in no other', async () => {
      const fixture = await render([ada, { ...ayse, active: false }, burak], { demo: false });

      for (const [person, action, asked] of [
        ['Ada Admin', 'Kapat', false], ['Ada Admin', 'Şifreyi sıfırla', true], ['Ada Admin', 'Kodu sıfırla', true], ['Ayşe Şahin', 'Yeniden aç', true]
      ] as const) {
        click(fixture, buttonIn(rowOf(fixture, person), action));
        expect(codeBox(fixture) !== null, action).toBe(asked);
        expect(document.activeElement, action).toBe(asked ? codeBox(fixture) : buttonIn(rowOf(fixture, person), 'Kapatmayı tamamla'));
      }
      // Yeniden aç of a trader asks nothing: there is no question
      click(fixture, buttonIn(rowOf(fixture, 'Burak Kaya'), 'Kapat'));
      expect(codeBox(fixture)).toBeNull();
    });

    it('keeps the button that finishes off until the code is six digits, and lets no press through meanwhile', async () => {
      const fixture = await render(IN_REAL_USE, { demo: false });
      const row = () => rowOf(fixture, 'Burak Kaya');
      click(fixture, buttonIn(row(), 'Şifreyi sıfırla'));
      const finish = () => buttonIn(row(), 'Şifre sıfırlamayı tamamla')!;
      expect(finish().disabled).toBe(true);

      type(fixture, ROW_CODE, '48291');
      expect(finish().disabled).toBe(true);
      finish().click();
      backend.expectNone(r => r.method === 'POST');

      type(fixture, ROW_CODE, CODE);
      expect(finish().disabled).toBe(false);
    });

    it.each([
      ['not accepted', 'CODE_REFUSED', 'Kod kabul edilmedi.'],
      ['used before', 'CODE_USED', 'Bu kod kullanıldı. Sıradaki kodu girin.']
    ])('keeps the question open for the next code when the code was %s: why is told under the field, the box is empty and has the cursor', async (_, violation, said) => {
      const fixture = await render(IN_REAL_USE, { demo: false });
      const row = () => rowOf(fixture, 'Burak Kaya');

      askAndFinish(fixture, row, 'Şifreyi sıfırla', 'Şifre sıfırlamayı tamamla', CODE);
      await answer(call('POST', `${USERS}/a-burak/reset-password`), { violation, status: 403 }, FORBIDDEN);
      fixture.detectChanges();

      expect(alerts(el(fixture))).toEqual([said]);
      expect(text(row().querySelector('#row-admin-code-error'))).toBe(said);
      expect(codeBox(fixture).value).toBe('');
      expect(codeBox(fixture).getAttribute('aria-invalid')).toBe('true');
      expect(codeBox(fixture).getAttribute('aria-describedby')).toBe('row-admin-code-error');
      expect(document.activeElement).toBe(codeBox(fixture));
      expect(buttonsIn(row())).toContain('Şifre sıfırlamayı tamamla Burak Kaya');
      expect(panel(fixture)).toBeNull();

      // the next code goes through, and the text with it
      type(fixture, ROW_CODE, '135790');
      click(fixture, buttonIn(row(), 'Şifre sıfırlamayı tamamla'));
      expect(alerts(el(fixture))).toEqual([]);
      const sent = call('POST', `${USERS}/a-burak/reset-password`);
      expect(sent.request.headers.get('X-One-Time-Code')).toBe('135790');
      await answer(sent, { oneTimePassword: ONE_TIME });
      await reload(fixture, IN_REAL_USE);
      expect(text(panel(fixture)!.querySelector('h2'))).toBe('Şifre sıfırlandı');
    });

    it('keeps the question open, and the code, when code entry is closed for a while', async () => {
      const fixture = await render(IN_REAL_USE, { demo: false });
      const row = () => rowOf(fixture, 'Cem Özer');

      askAndFinish(fixture, row, 'Kodu sıfırla', 'Kod sıfırlamayı tamamla', CODE);
      await answer(call('POST', `${USERS}/a-cem/reset-code`), { violation: 'CODE_LOCKED', status: 429 }, { status: 429, statusText: 'Too Many Requests' });
      fixture.detectChanges();

      expect(alerts(el(fixture))).toEqual(['Çok sayıda hatalı kod girildi. Bir süre sonra yeniden deneyin.']);
      expect(codeBox(fixture).value).toBe(CODE);
      expect(buttonsIn(row())).toContain('Kod sıfırlamayı tamamla Cem Özer');
    });

    it('asks with an empty box again, whatever the question before it left there', async () => {
      const fixture = await render(IN_REAL_USE, { demo: false });
      const row = () => rowOf(fixture, 'Burak Kaya');
      askAndFinish(fixture, row, 'Şifreyi sıfırla', 'Şifre sıfırlamayı tamamla', CODE);
      await answer(call('POST', `${USERS}/a-burak/reset-password`), { violation: 'CODE_REFUSED', status: 403 }, FORBIDDEN);
      fixture.detectChanges();

      click(fixture, buttonIn(row(), 'Vazgeç'));
      click(fixture, buttonIn(row(), 'Şifreyi sıfırla'));

      expect(alerts(el(fixture))).toEqual([]);
      expect(codeBox(fixture).value).toBe('');
      expect(codeBox(fixture).getAttribute('aria-invalid')).toBe('false');
    });

    it('shows the admin\'s code beside the field in the demo, and asks for it no longer once the question is gone', async () => {
      const fixture = await render([{ ...ayse, active: false }, deniz]);
      backend.expectNone(DEMO_CODE);

      click(fixture, buttonIn(rowOf(fixture, 'Ayşe Şahin'), 'Yeniden aç'));
      backend.expectOne(DEMO_CODE).flush({ code: CODE, validUntil: endsIn(20) });
      fixture.detectChanges();
      expect(text(rowOf(fixture, 'Ayşe Şahin').querySelector('g-code-field .demo'))).toBe('Demo kodu: 482 913');

      click(fixture, buttonIn(rowOf(fixture, 'Ayşe Şahin'), 'Vazgeç'));
      click(fixture, buttonIn(rowOf(fixture, 'Ayşe Şahin'), 'Yeniden aç'));
      backend.expectOne(DEMO_CODE);
    });

    it('shows the next code in the demo after one that was used', async () => {
      const fixture = await render([{ ...ayse, active: false }, deniz]);
      click(fixture, buttonIn(rowOf(fixture, 'Ayşe Şahin'), 'Yeniden aç'));
      backend.expectOne(DEMO_CODE).flush({ code: CODE, validUntil: endsIn(20) });
      type(fixture, ROW_CODE, CODE);

      click(fixture, buttonIn(rowOf(fixture, 'Ayşe Şahin'), 'Yeniden açmayı tamamla'));
      await answer(call('POST', `${USERS}/u-ayse/reopen`), { violation: 'CODE_USED', status: 403 }, FORBIDDEN);
      backend.expectOne(DEMO_CODE).flush({ code: '135790', validUntil: endsIn(30) });
      fixture.detectChanges();

      expect(text(rowOf(fixture, 'Ayşe Şahin').querySelector('g-code-field .demo'))).toBe('Demo kodu: 135 790');
    });

    it('is the admin\'s own code in English too', async () => {
      localStorage.setItem('mlas.lang', 'en');
      const fixture = await render([{ ...ayse, active: false }], { demo: false });

      click(fixture, buttonIn(rowOf(fixture, 'Ayşe Şahin'), 'Reopen'));

      expect(labelsIn(rowOf(fixture, 'Ayşe Şahin'))).toEqual(['One-time code']);
      expect(buttonsIn(rowOf(fixture, 'Ayşe Şahin')).slice(0, 3)).toEqual(['Edit Ayşe Şahin', 'Finish reopening Ayşe Şahin', 'Back Ayşe Şahin']);
    });
  });

  describe('in the demo', () => {
    it('has no reset buttons at all', async () => {
      const fixture = await render();

      expect(el(fixture).textContent).not.toContain('sıfırla');
      expect(buttonsIn(el(fixture)).filter(name => name.includes('sıfırla'))).toEqual([]);
    });
  });

  describe('on a phone', () => {
    /** The items of the list, which is how a phone shows the users. */
    const items = (fixture: ComponentFixture<unknown>) => Array.from(el(fixture).querySelectorAll('ul.rows > li'));
    /** What each part of an item says; the actions, which are many, are told one after the other. */
    const partsOf = (item: Element) => Array.from(item.children)
      .map(part => (part.classList.contains('acts') ? Array.from(part.children).map(child => text(child)).join(' | ') : text(part)));

    it('lists the users with the same facts, and no table', async () => {
      screen(true);
      const fixture = await render();

      expect(el(fixture).querySelector('table')).toBeNull();
      expect(items(fixture).map(partsOf)).toEqual([
        ['Ayşe Şahin', 'Etkin', 'ayse.sahin', 'Onaycı 3Orta', 'ayse.sahin@sirket.com', '+905551234567', 'Düzenle Ayşe Şahin | Kapat Ayşe Şahin'],
        ['Deniz Yılmaz', 'Etkin', 'trader', 'Yatırımcı', 'trader@example.com', '+905550000001', 'Demo hesabı'],
        ['Elif Demir', 'Etkin', 'approver5', 'Onaycı 5Kritik', 'approver5@example.com', '+905550000015', 'Demo hesabı'],
        ['Umut Aydın', 'Etkin', 'admin', 'Yönetici', 'admin@example.com', '+905550000099', 'Demo hesabı']
      ]);
    });

    it('adds the Doğrulama and the resets outside the demo', async () => {
      screen(true);
      const fixture = await render([ayse, burak], { demo: false });

      expect(items(fixture).map(partsOf)).toEqual([
        ['Ayşe Şahin', 'Etkin', 'ayse.sahin', 'Onaycı 3Orta', 'ayse.sahin@sirket.com', '+905551234567', 'Doğrulama: Hazır',
          'Düzenle Ayşe Şahin | Kapat Ayşe Şahin | Şifreyi sıfırla Ayşe Şahin | Kodu sıfırla Ayşe Şahin'],
        ['Burak Kaya', 'Etkin', 'burak', 'Yatırımcı', 'burak@sirket.com', '+905550000002', 'Doğrulama: Kurulum bekliyor',
          'Düzenle Burak Kaya | Kapat Burak Kaya | Şifreyi sıfırla Burak Kaya']
      ]);
    });

    it('asks, and then closes an account from the list, as from the table', async () => {
      screen(true);
      const fixture = await render();
      click(fixture, buttonIn(items(fixture)[0], 'Kapat'));
      backend.expectNone(`${USERS}/u-ayse/close`);
      expect(buttonsIn(items(fixture)[0])).toEqual(['Düzenle Ayşe Şahin', 'Kapatmayı tamamla Ayşe Şahin', 'Vazgeç Ayşe Şahin']);
      expect(document.activeElement).toBe(buttonIn(items(fixture)[0], 'Kapatmayı tamamla'));

      click(fixture, buttonIn(items(fixture)[0], 'Kapatmayı tamamla'));
      await answer(call('POST', `${USERS}/u-ayse/close`), null);
      await reload(fixture, [{ ...ayse, active: false }, deniz, elif, umut]);

      expect(partsOf(items(fixture)[0]).slice(0, 2)).toEqual(['Ayşe Şahin', 'Kapalı']);
      expect(buttonsIn(items(fixture)[0])).toEqual(['Düzenle Ayşe Şahin', 'Yeniden aç Ayşe Şahin']);
      expect(document.activeElement).toBe(buttonIn(items(fixture)[0], 'Yeniden aç'));
    });

    it('gives Vazgeç the same way back in the list, to Kapat', async () => {
      screen(true);
      const fixture = await render();
      click(fixture, buttonIn(items(fixture)[0], 'Kapat'));

      click(fixture, buttonIn(items(fixture)[0], 'Vazgeç'));

      backend.expectNone(r => r.method === 'POST');
      expect(buttonsIn(items(fixture)[0])).toEqual(['Düzenle Ayşe Şahin', 'Kapat Ayşe Şahin']);
      expect(document.activeElement).toBe(buttonIn(items(fixture)[0], 'Kapat'));
    });

    it('opens the form for a change from the list, and gives the cursor back to it', async () => {
      screen(true);
      const fixture = await render();

      click(fixture, buttonIn(items(fixture)[0], 'Düzenle'));
      expect(field(fixture, 'uf-name').value).toBe('Ayşe Şahin');
      click(fixture, buttonIn(panel(fixture), 'Vazgeç'));

      expect(document.activeElement).toBe(buttonIn(items(fixture)[0], 'Düzenle'));
    });

    it('follows the screen between a phone and a desk', async () => {
      const display = screen(false);
      const fixture = await render();
      expect(el(fixture).querySelector('ul.rows')).toBeNull();
      expect(el(fixture).querySelectorAll('table')).toHaveLength(1);

      display.resize(true);
      fixture.detectChanges();
      expect(el(fixture).querySelector('table')).toBeNull();
      expect(items(fixture)).toHaveLength(4);

      display.resize(false);
      fixture.detectChanges();
      expect(el(fixture).querySelector('ul.rows')).toBeNull();
      expect(el(fixture).querySelectorAll('table')).toHaveLength(1);
    });
  });

  describe('in English', () => {
    beforeEach(() => localStorage.setItem('mlas.lang', 'en'));

    it('speaks the language of the interface', async () => {
      const fixture = await render(IN_REAL_USE, { demo: false });

      expect(text(el(fixture).querySelector('h1'))).toBe('Users');
      expect(headers(fixture)).toEqual(['Name', 'Username', 'Role', 'Level', 'Email', 'Phone', 'Status', 'Verification', 'Action']);
      expect(rows(fixture).map(row => [row[0], row[2], row[6], row[7]])).toEqual([
        ['Ada Admin', 'Admin', 'Active', 'Ready'], ['Ayşe Şahin', 'Approver', 'Active', 'Ready'],
        ['Burak Kaya', 'Trader', 'Active', 'Setup pending'], ['Cem Özer', 'Approver', 'Active', 'Setup pending']
      ]);
      expect(buttonsIn(el(fixture)).slice(0, 5)).toEqual(['Add user', 'Edit Ada Admin', 'Close Ada Admin', 'Reset password Ada Admin', 'Reset code Ada Admin']);
    });

    it('names what finishes each action that asks first, and what gives it up', async () => {
      const fixture = await render(IN_REAL_USE, { demo: false });
      const row = () => rowOf(fixture, 'Cem Özer');

      for (const [action, finishing] of [['Close', 'Finish closing'], ['Reset password', 'Finish the password reset'], ['Reset code', 'Finish the code reset']]) {
        click(fixture, buttonIn(row(), action));
        expect(buttonIn(row(), finishing), finishing).toBeDefined();
        expect(text(buttonIn(row(), finishing))).toBe(`${finishing} Cem Özer`);
        expect(text(buttonIn(row(), 'Back'))).toBe('Back Cem Özer');
        click(fixture, buttonIn(row(), 'Back'));
      }
      backend.expectNone(r => r.method === 'POST');
    });

    it('speaks it in the headings of the panel', async () => {
      const fixture = await render();

      click(fixture, el(fixture).querySelector('button[data-focus="add"]') as HTMLButtonElement);
      expect(text(panel(fixture)!.querySelector('h2'))).toBe('Add user');

      click(fixture, buttonIn(rowOf(fixture, 'Ayşe Şahin'), 'Edit'));
      expect(text(panel(fixture)!.querySelector('h2'))).toBe('Edit user');
    });

    it('speaks it in the notice of a user added', async () => {
      const fixture = await render();
      fillAdd(fixture);
      click(fixture, submit(fixture));
      await finishAdd(fixture);

      expect(text(panel(fixture)!.querySelector('h2'))).toBe('User added');
      expect(text(panel(fixture)!.querySelector('.secret'))).toBe('Password: demo');
      expect(buttonsIn(panel(fixture)!)).toEqual(['Close']);
    });

    it('speaks it in the notice of a password reset', async () => {
      const fixture = await render(IN_REAL_USE, { demo: false });
      askAndFinish(fixture, () => rowOf(fixture, 'Burak Kaya'), 'Reset password', 'Finish the password reset', CODE);
      await answer(call('POST', `${USERS}/a-burak/reset-password`), { oneTimePassword: ONE_TIME });
      await reload(fixture, IN_REAL_USE);

      expect(text(panel(fixture)!.querySelector('h2'))).toBe('Password reset');
      expect(text(panel(fixture)!.querySelector('.secret'))).toContain(`One-time password: ${ONE_TIME}`);
      expect(text(panel(fixture)!.querySelector('.note'))).toBe('This password is not shown again.');
      expect(buttonsIn(panel(fixture)!)).toEqual(['Copy One-time password', 'Close']);
    });
  });
});
