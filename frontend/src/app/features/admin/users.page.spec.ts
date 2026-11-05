import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { providePrimeNG } from 'primeng/config';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { AdminUser, PolicyView } from '../../api/models';
import { AppConfig } from '../../core/app-config';
import { UsersPage } from './users.page';
import { UsersStore } from './users.store';

const USERS = '/api/admin/users';
const POLICIES = '/api/policies';
const CONFIG = '/api/config';
const CREATED = { status: 201, statusText: 'Created' };
const CONFLICT = { status: 409, statusText: 'Conflict' };
const BAD_REQUEST = { status: 400, statusText: 'Bad Request' };
const FAILED = { status: 500, statusText: 'Internal Server Error' };
const ONE_TIME = 'k7mq-2xte-p9rw-hn4c';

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

  beforeEach(() => {
    localStorage.setItem('mlas.lang', 'tr');
    sessionStorage.clear();
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(), providePrimeNG({ theme: 'none' })]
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
      sessionStorage.clear();
    }
  });

  const settle = () => new Promise(resolve => setTimeout(resolve));

  /** Lets the answers that were flushed reach the screen. */
  async function show(fixture: ComponentFixture<unknown>): Promise<void> {
    await settle();
    await fixture.whenStable();
    fixture.detectChanges();
  }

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

  const el = (fixture: ComponentFixture<unknown>) => fixture.nativeElement as HTMLElement;
  const text = (node: Element | null | undefined) => node?.textContent?.replace(/\s+/g, ' ').trim() ?? '';
  const headers = (fixture: ComponentFixture<unknown>) => Array.from(el(fixture).querySelectorAll('thead th')).map(th => text(th));
  const cellsOf = (row: Element) => Array.from(row.querySelectorAll('td')).map(td => text(td));
  const rows = (fixture: ComponentFixture<unknown>) => Array.from(el(fixture).querySelectorAll('tbody tr')).map(cellsOf);
  /** The row of the person named {@code name}, on a desk. */
  const rowOf = (fixture: ComponentFixture<unknown>, name: string) =>
    Array.from(el(fixture).querySelectorAll('tbody tr')).find(row => text(row.querySelector('td')) === name) as HTMLElement;
  /** The buttons in {@code scope}, by their names. */
  const buttonsIn = (scope: Element) => Array.from(scope.querySelectorAll('button')).map(button => text(button));
  const buttonIn = (scope: Element | null | undefined, label: string) =>
    Array.from(scope?.querySelectorAll('button') ?? []).find(button => text(button).startsWith(label)) as HTMLButtonElement | undefined;
  /** The facts of a list of labelled pairs: the label of each, and what it says. */
  const factsIn = (scope: Element | null) =>
    Object.fromEntries(Array.from(scope?.querySelectorAll('dt') ?? []).map(dt => [text(dt), text(dt.nextElementSibling)]));
  const panel = (fixture: ComponentFixture<unknown>) => el(fixture).querySelector('.panel') as HTMLElement | null;
  const field = (fixture: ComponentFixture<unknown>, id: string) => el(fixture).querySelector('#' + id) as HTMLInputElement & HTMLSelectElement;
  const labelsIn = (scope: Element | null) => Array.from(scope?.querySelectorAll('label') ?? []).map(label => text(label));
  const alerts = (scope: Element | null) => Array.from(scope?.querySelectorAll('[role="alert"]') ?? []).map(alert => text(alert));
  const messagesIn = (scope: Element | null) => Array.from(scope?.querySelectorAll('small.err') ?? []).map(small => text(small));
  /** What the screen says to a reader of the screen, after an action. */
  const announced = (fixture: ComponentFixture<unknown>) => text(el(fixture).querySelector('.sr-only[aria-live="polite"]'));

  function click(fixture: ComponentFixture<unknown>, button: HTMLButtonElement | undefined): void {
    if (!button) throw new Error('No such button');
    button.click();
    fixture.detectChanges();
  }

  function type(fixture: ComponentFixture<unknown>, id: string, typed: string): void {
    const box = field(fixture, id);
    box.value = typed;
    box.dispatchEvent(new Event('input'));
    fixture.detectChanges();
  }

  function pick(fixture: ComponentFixture<unknown>, id: string, value: string): void {
    const select = field(fixture, id);
    select.value = value;
    select.dispatchEvent(new Event('change'));
    fixture.detectChanges();
  }

  const NEW_APPROVER = { name: 'Ayşe Şahin', username: 'ayse.sahin', email: 'ayse.sahin@sirket.com', phone: '+905551234567', role: 'APPROVER', level: '3' };

  /** Opens the form to add a user, unless it is open, and fills it as an admin would. */
  function fillAdd(fixture: ComponentFixture<unknown>, values: Partial<typeof NEW_APPROVER> = {}): void {
    if (!panel(fixture)) click(fixture, el(fixture).querySelector('button[data-focus="add"]') as HTMLButtonElement);
    const v = { ...NEW_APPROVER, ...values };
    type(fixture, 'uf-name', v.name);
    type(fixture, 'uf-username', v.username);
    type(fixture, 'uf-email', v.email);
    type(fixture, 'uf-phone', v.phone);
    pick(fixture, 'uf-role', v.role);
    if (v.role === 'APPROVER') pick(fixture, 'uf-level', v.level);
  }

  const submit = (fixture: ComponentFixture<unknown>) => panel(fixture)!.querySelector('button[type="submit"]') as HTMLButtonElement;

  /** The one call to {@code url} by {@code method} that the screen has made. */
  const call = (method: string, url: string): TestRequest => backend.expectOne(r => r.method === method && r.url === url);

  /** Answers a call, and lets what follows from it happen. */
  async function answer(request: TestRequest, body: unknown, status?: { status: number; statusText: string }): Promise<void> {
    request.flush(body, status);
    await settle();
  }

  /** The list the screen loads again after a change, which the server answers with {@code users}. */
  async function reload(fixture: ComponentFixture<unknown>, users: AdminUser[]): Promise<void> {
    await settle();
    call('GET', USERS).flush(users);
    await show(fixture);
  }

  /** Answers the add that is on its way as the server does, and the list that is loaded after it. */
  async function finishAdd(fixture: ComponentFixture<unknown>, added: unknown = { user: ayse, oneTimePassword: null }, list: AdminUser[] = IN_DEMO): Promise<void> {
    await answer(call('POST', USERS), added, CREATED);
    await reload(fixture, list);
  }

  /**
   * The answer {@code window.matchMedia} gives: a phone's screen or a desk's. {@code resize} is the screen crossing the
   * breakpoint.
   */
  function screen(phone: boolean) {
    let changed: (event: MediaQueryListEvent) => void = () => undefined;
    vi.stubGlobal('matchMedia', (query: string) => ({
      matches: phone, media: query,
      addEventListener: (_: string, listener: (event: MediaQueryListEvent) => void) => { changed = listener; },
      removeEventListener: () => undefined
    }));
    return { resize: (matches: boolean) => changed({ matches } as MediaQueryListEvent) };
  }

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

      click(fixture, buttonIn(rowOf(fixture, 'Ayşe Şahin'), 'Kapat'));
      await answer(call('POST', `${USERS}/u-ayse/close`), null);
      await reload(fixture, [{ ...ayse, active: false }, deniz, elif, umut]);

      // backend.verify() finds the call for the rules if there was a second
      expect(rows(fixture)[0][6]).toBe('Kapalı');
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
    it('posts Kapat, and the row shows Kapalı and Yeniden aç', async () => {
      const fixture = await render();

      click(fixture, buttonIn(rowOf(fixture, 'Ayşe Şahin'), 'Kapat'));
      const sent = call('POST', `${USERS}/u-ayse/close`);
      expect(sent.request.body).toBeNull();
      await answer(sent, null);
      await reload(fixture, [{ ...ayse, active: false }, deniz, elif, umut]);

      const row = rowOf(fixture, 'Ayşe Şahin');
      expect(cellsOf(row)[6]).toBe('Kapalı');
      expect(buttonsIn(row)).toEqual(['Düzenle Ayşe Şahin', 'Yeniden aç Ayşe Şahin']);
    });

    it('posts Yeniden aç, and the row is Etkin again', async () => {
      const fixture = await render([{ ...ayse, active: false }, deniz]);

      click(fixture, buttonIn(rowOf(fixture, 'Ayşe Şahin'), 'Yeniden aç'));
      const sent = call('POST', `${USERS}/u-ayse/reopen`);
      expect(sent.request.body).toBeNull();
      await answer(sent, null);
      await reload(fixture, [ayse, deniz]);

      expect(cellsOf(rowOf(fixture, 'Ayşe Şahin'))[6]).toBe('Etkin');
      expect(buttonsIn(rowOf(fixture, 'Ayşe Şahin'))).toEqual(['Düzenle Ayşe Şahin', 'Kapat Ayşe Şahin']);
      expect(announced(fixture)).toBe('Ayşe Şahin: Etkin');
      expect(document.activeElement).toBe(buttonIn(rowOf(fixture, 'Ayşe Şahin'), 'Kapat'));
    });

    it('puts the cursor on the button the row has now, which the one pressed gave way to', async () => {
      const fixture = await render();
      click(fixture, buttonIn(rowOf(fixture, 'Ayşe Şahin'), 'Kapat'));
      await answer(call('POST', `${USERS}/u-ayse/close`), null);
      await reload(fixture, [{ ...ayse, active: false }, deniz, elif, umut]);

      expect(document.activeElement).toBe(buttonIn(rowOf(fixture, 'Ayşe Şahin'), 'Yeniden aç'));
    });

    it('tells a screen reader how the row ended up', async () => {
      const fixture = await render();
      expect(announced(fixture)).toBe('');

      click(fixture, buttonIn(rowOf(fixture, 'Ayşe Şahin'), 'Kapat'));
      await answer(call('POST', `${USERS}/u-ayse/close`), null);
      await reload(fixture, [{ ...ayse, active: false }, deniz, elif, umut]);

      expect(announced(fixture)).toBe('Ayşe Şahin: Kapalı');
    });

    it('sends nothing twice while the first is on its way', async () => {
      const fixture = await render();
      const kapat = buttonIn(rowOf(fixture, 'Ayşe Şahin'), 'Kapat')!;

      // both presses come before the screen has drawn the first one's effect
      kapat.click();
      kapat.click();
      fixture.detectChanges();

      const sent = backend.match(`${USERS}/u-ayse/close`);
      expect(sent).toHaveLength(1);
      expect(kapat.disabled).toBe(true);
      sent[0].flush(null);
      await settle();
      await reload(fixture, IN_DEMO);
    });

    it('says in its own words why the last admin cannot be closed, and not in the server\'s', async () => {
      const fixture = await render(IN_REAL_USE, { demo: false });

      click(fixture, buttonIn(rowOf(fixture, 'Ada Admin'), 'Kapat'));
      await answer(call('POST', `${USERS}/a-ada/close`), { reason: 'LAST_ADMIN', detail: 'The last active admin cannot be closed.', status: 409 }, CONFLICT);
      fixture.detectChanges();

      expect(alerts(el(fixture))).toEqual(['Ada Admin: Son etkin yönetici kapatılamaz.']);
      expect(text(el(fixture))).not.toContain('The last active admin');
      // nothing changed: the row is open, and the button that was pressed is there to press again
      expect(cellsOf(rowOf(fixture, 'Ada Admin'))[6]).toBe('Etkin');
      expect(document.activeElement).toBe(buttonIn(rowOf(fixture, 'Ada Admin'), 'Kapat'));
    });

    it('says in its own words that nobody closes their own account', async () => {
      const fixture = await render(IN_REAL_USE, { demo: false });

      click(fixture, buttonIn(rowOf(fixture, 'Ada Admin'), 'Kapat'));
      await answer(call('POST', `${USERS}/a-ada/close`), { reason: 'OWN_ACCOUNT', detail: 'An admin cannot close their own account.', status: 409 }, CONFLICT);
      fixture.detectChanges();

      expect(alerts(el(fixture))).toEqual(['Ada Admin: Kendi hesabınızı kapatamazsınız.']);
    });

    it('says only that the action failed when the server names no reason it knows, and never repeats its English', async () => {
      const fixture = await render();

      click(fixture, buttonIn(rowOf(fixture, 'Ayşe Şahin'), 'Kapat'));
      await answer(call('POST', `${USERS}/u-ayse/close`), { reason: 'SOMETHING_NEW', detail: 'Something new happened.', status: 409 }, CONFLICT);
      fixture.detectChanges();

      expect(alerts(el(fixture))).toEqual(['Ayşe Şahin: İşlem yapılamadı.']);
      expect(text(el(fixture))).not.toContain('Something new happened.');
    });

    it('takes the message away when the next action starts', async () => {
      const fixture = await render();
      click(fixture, buttonIn(rowOf(fixture, 'Ayşe Şahin'), 'Kapat'));
      await answer(call('POST', `${USERS}/u-ayse/close`), null, FAILED);
      fixture.detectChanges();
      expect(alerts(el(fixture))).toHaveLength(1);

      click(fixture, buttonIn(rowOf(fixture, 'Ayşe Şahin'), 'Kapat'));

      expect(alerts(el(fixture))).toEqual([]);
      await answer(call('POST', `${USERS}/u-ayse/close`), null);
      await reload(fixture, IN_DEMO);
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

    it('labels each box, and keeps the browser from filling in the admin\'s own details', async () => {
      const fixture = await render();
      click(fixture, buttonIn(el(fixture), 'Kullanıcı ekle'));

      for (const label of Array.from(panel(fixture)!.querySelectorAll('label'))) {
        const box = el(fixture).querySelector('#' + label.htmlFor) as HTMLInputElement;
        expect(box, text(label)).not.toBeNull();
        expect(box.getAttribute('autocomplete') ?? 'off', text(label)).toBe('off');
      }
      expect(field(fixture, 'uf-email').type).toBe('email');
      expect(field(fixture, 'uf-phone').type).toBe('tel');
    });

    it('offers the four roles, and asks for a choice before any is taken', async () => {
      const fixture = await render();
      click(fixture, buttonIn(el(fixture), 'Kullanıcı ekle'));

      const options = Array.from(field(fixture, 'uf-role').options).map(option => [option.value, text(option)]);

      expect(options).toEqual([['', 'Seçin'], ['TRADER', 'Yatırımcı'], ['REQUESTER', 'Talep sahibi'], ['APPROVER', 'Onaycı'], ['ADMIN', 'Yönetici']]);
      expect(field(fixture, 'uf-role').value).toBe('');
    });

    it('asks for a level only of an approver, from the lowest level to the highest one that has a rule', async () => {
      const fixture = await render();
      click(fixture, buttonIn(el(fixture), 'Kullanıcı ekle'));
      expect(field(fixture, 'uf-level')).toBeNull();

      pick(fixture, 'uf-role', 'APPROVER');

      expect(labelsIn(panel(fixture))).toEqual(['Ad', 'Kullanıcı adı', 'E-posta', 'Telefon', 'Rol', 'Seviye']);
      expect(Array.from(field(fixture, 'uf-level').options).map(option => text(option)))
        .toEqual(['Seçin', '1 Çok düşük', '2 Düşük', '3 Orta', '4 Yüksek', '5 Kritik']);

      pick(fixture, 'uf-role', 'ADMIN');
      expect(field(fixture, 'uf-level')).toBeNull();
    });

    it('stops at the highest level the rules define', async () => {
      const fixture = await render(IN_DEMO, { levels: [0, 1, 2, 3].map(policy) });
      click(fixture, buttonIn(el(fixture), 'Kullanıcı ekle'));

      pick(fixture, 'uf-role', 'APPROVER');

      expect(Array.from(field(fixture, 'uf-level').options).map(option => option.value)).toEqual(['', '1', '2', '3']);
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

    it('posts anyone else without a level', async () => {
      const fixture = await render();
      fillAdd(fixture, { name: 'Burak Kaya', username: 'burak', email: 'burak@sirket.com', phone: '+905550000002', role: 'TRADER' });

      click(fixture, submit(fixture));

      const sent = call('POST', USERS);
      expect(sent.request.body).toEqual({ displayName: 'Burak Kaya', username: 'burak', email: 'burak@sirket.com', phoneNumber: '+905550000002', role: 'TRADER' });
      expect(Object.keys(sent.request.body as object)).not.toContain('approvalLevel');
      await answer(sent, { user: burak, oneTimePassword: null }, CREATED);
      await reload(fixture, IN_DEMO);
    });

    it('does not send the level of an approver that the admin then made someone else', async () => {
      const fixture = await render();
      fillAdd(fixture);
      pick(fixture, 'uf-role', 'REQUESTER');

      click(fixture, submit(fixture));

      const sent = call('POST', USERS);
      expect(Object.keys(sent.request.body as object)).not.toContain('approvalLevel');
      await answer(sent, { user: burak, oneTimePassword: null }, CREATED);
      await reload(fixture, IN_DEMO);
    });

    it('sends what was typed without the spaces around it', async () => {
      const fixture = await render();
      fillAdd(fixture, { name: '  Ayşe Şahin ', username: ' ayse.sahin ', email: ' ayse.sahin@sirket.com ', phone: ' +905551234567 ' });

      click(fixture, submit(fixture));

      const sent = call('POST', USERS);
      expect(sent.request.body).toEqual({
        displayName: 'Ayşe Şahin', username: 'ayse.sahin', email: 'ayse.sahin@sirket.com', phoneNumber: '+905551234567', role: 'APPROVER', approvalLevel: 3
      });
      await answer(sent, { user: ayse, oneTimePassword: null }, CREATED);
      await reload(fixture, IN_DEMO);
    });

    it('sends nothing twice while the first is on its way', async () => {
      const fixture = await render();
      fillAdd(fixture);

      // both presses come before the screen has drawn the first one's effect
      submit(fixture).click();
      submit(fixture).click();
      fixture.detectChanges();

      expect(submit(fixture).disabled).toBe(true);
      const sent = backend.match(r => r.method === 'POST' && r.url === USERS);
      expect(sent).toHaveLength(1);
      sent[0].flush({ user: ayse, oneTimePassword: null }, CREATED);
      await settle();
      await reload(fixture, IN_DEMO);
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
        expect(buttonsIn(panel(fixture)!)).toEqual(['Kopyala', 'Kapat']);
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
        expect(buttonsIn(panel(fixture)!)).toEqual(['Kopyalandı', 'Kapat']);
        expect(text(panel(fixture)!.querySelector('.sr-only[aria-live="polite"]'))).toBe('Kopyalandı');
      });

      it('goes on without a word where the browser lets nothing be copied', async () => {
        const writeText = vi.fn().mockRejectedValue(new Error('denied'));
        Object.defineProperty(navigator, 'clipboard', { configurable: true, value: { writeText } });
        const fixture = await addAyse();

        click(fixture, buttonIn(panel(fixture), 'Kopyala'));
        await settle();
        fixture.detectChanges();

        expect(buttonsIn(panel(fixture)!)).toEqual(['Kopyala', 'Kapat']);
        expect(text(panel(fixture)!.querySelector('.secret'))).toContain(ONE_TIME);
      });

      it('goes on without a word where the browser has no clipboard at all', async () => {
        const fixture = await addAyse();

        click(fixture, buttonIn(panel(fixture), 'Kopyala'));
        await settle();
        fixture.detectChanges();

        expect(buttonsIn(panel(fixture)!)).toEqual(['Kopyala', 'Kapat']);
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

    describe('checking what is typed', () => {
      it('turns an empty form back with a message under each field, and the cursor in the first', async () => {
        const fixture = await render();
        click(fixture, buttonIn(el(fixture), 'Kullanıcı ekle'));

        click(fixture, submit(fixture));

        backend.expectNone(r => r.method === 'POST');
        expect(messagesIn(panel(fixture))).toEqual([
          'Ad girin (en fazla 80 karakter).',
          'Kullanıcı adı 3 ile 32 karakter olmalı, harf ya da rakamla başlamalı: küçük harf, rakam, nokta, alt çizgi, tire (ör. ayse.sahin).',
          'Geçerli bir e-posta adresi girin (ör. ayse@sirket.com).',
          'Telefon uluslararası biçimde olmalı (ör. +905551234567).',
          'Rol seçin.'
        ]);
        expect(document.activeElement).toBe(field(fixture, 'uf-name'));
      });

      it('shows no message before the first try', async () => {
        const fixture = await render();
        click(fixture, buttonIn(el(fixture), 'Kullanıcı ekle'));

        type(fixture, 'uf-username', 'X');

        expect(messagesIn(panel(fixture))).toEqual([]);
        expect(field(fixture, 'uf-username').getAttribute('aria-invalid')).toBeNull();
      });

      it('marks each field that is wrong and points it at its message', async () => {
        const fixture = await render();
        fillAdd(fixture, { name: '', username: 'X', email: 'nope', phone: '1', role: 'APPROVER', level: '' });

        click(fixture, submit(fixture));

        for (const id of ['name', 'username', 'email', 'phone', 'level']) {
          const box = field(fixture, 'uf-' + id);
          expect(box.getAttribute('aria-invalid'), id).toBe('true');
          const message = el(fixture).querySelector('#' + box.getAttribute('aria-describedby'));
          expect(message?.tagName, id).toBe('SMALL');
        }
        expect(text(el(fixture).querySelector('#uf-level-err'))).toBe('Seviye seçin.');
      });

      it('takes the message away from a field as soon as it is right', async () => {
        const fixture = await render();
        fillAdd(fixture, { email: 'nope' });
        click(fixture, submit(fixture));
        expect(field(fixture, 'uf-email').getAttribute('aria-invalid')).toBe('true');

        type(fixture, 'uf-email', 'ayse.sahin@sirket.com');

        expect(field(fixture, 'uf-email').getAttribute('aria-invalid')).toBeNull();
        expect(field(fixture, 'uf-email').getAttribute('aria-describedby')).toBeNull();
        expect(el(fixture).querySelector('#uf-email-err')).toBeNull();
      });

      it.each([
        ['a user name of two characters', 'username', 'ab'],
        ['a user name of 33 characters', 'username', 'a'.repeat(33)],
        ['a user name with a capital', 'username', 'Ayse'],
        ['a user name with a letter outside ASCII', 'username', 'ayşe'],
        ['a user name that starts with a dot', 'username', '.ayse'],
        ['a user name with a space', 'username', 'ayse sahin'],
        ['a name of 81 characters', 'name', 'n'.repeat(81)],
        ['an address without an at sign', 'email', 'ayse.sirket.com'],
        ['an address with two dots in a row', 'email', 'a..b@sirket.com'],
        ['an address with a dot at the end of the first part', 'email', 'ayse.@sirket.com'],
        ['an address whose domain starts with a hyphen', 'email', 'ayse@-sirket.com'],
        ['an address with one label for a domain', 'email', 'ayse@localhost'],
        ['an address with a letter outside ASCII', 'email', 'ayşe@sirket.com'],
        ['an address with a space in it', 'email', 'ay se@sirket.com'],
        ['an address of 121 characters', 'email', `${'a'.repeat(100)}@${'b'.repeat(16)}.com`],
        ['a phone without a plus', 'phone', '905551234567'],
        ['a phone in the national form', 'phone', '05551234567'],
        ['a phone with a zero after the plus', 'phone', '+05551234567'],
        ['a phone of seven digits', 'phone', '+9055512'],
        ['a phone of sixteen digits', 'phone', '+9055512345678901'],
        ['a phone with spaces', 'phone', '+90 555 123 45 67']
      ])('turns back %s', async (_, id, typed) => {
        const fixture = await render();
        fillAdd(fixture);
        type(fixture, 'uf-' + id, typed);

        click(fixture, submit(fixture));

        backend.expectNone(r => r.method === 'POST');
        expect(field(fixture, 'uf-' + id).getAttribute('aria-invalid')).toBe('true');
        expect(messagesIn(panel(fixture))).toHaveLength(1);
      });

      it.each([
        ['a user name of three characters', 'username', 'username', 'ab1'],
        ['a user name of 32 characters', 'username', 'username', 'a'.repeat(32)],
        ['a user name with dots, underscores and hyphens', 'username', 'username', 'a.b_c-d'],
        ['a name of 80 characters', 'name', 'displayName', 'n'.repeat(80)],
        ['a name with letters outside ASCII', 'name', 'displayName', 'Çağlar Öztürk'],
        ['an address with the symbols of an atom', 'email', 'email', "o'brien+gate@mail-1.example.com"],
        ['an address with a long domain', 'email', 'email', 'ayse@a.b.c.example.com'],
        ['an address of 120 characters', 'email', 'email', `${'a'.repeat(99)}@${'b'.repeat(16)}.com`],
        ['a phone of eight digits', 'phone', 'phoneNumber', '+90555123'],
        ['a phone of fifteen digits', 'phone', 'phoneNumber', '+905551234567890']
      ])('lets through %s', async (_, id, key, typed) => {
        const fixture = await render();
        fillAdd(fixture);
        type(fixture, 'uf-' + id, typed);

        click(fixture, submit(fixture));

        const sent = call('POST', USERS);
        expect(sent.request.body).toMatchObject({ [key]: typed });
        expect(messagesIn(panel(fixture))).toEqual([]);
        await answer(sent, { user: ayse, oneTimePassword: null }, CREATED);
        await reload(fixture, IN_DEMO);
      });
    });

    describe('when the server turns it down', () => {
      it('says in its own words that the user name is taken, under the user name, and not in the server\'s', async () => {
        const fixture = await render();
        fillAdd(fixture);

        click(fixture, submit(fixture));
        await answer(call('POST', USERS), { reason: 'USERNAME_TAKEN', detail: 'This username is taken.', status: 409 }, CONFLICT);
        fixture.detectChanges();

        const box = field(fixture, 'uf-username');
        expect(text(el(fixture).querySelector('#uf-username-err'))).toBe('Bu kullanıcı adı kullanılıyor.');
        expect(box.getAttribute('aria-invalid')).toBe('true');
        expect(box.getAttribute('aria-describedby')).toBe('uf-username-err');
        expect(document.activeElement).toBe(box);
        expect(text(el(fixture))).not.toContain('This username is taken.');
        // the form stays open, filled, for another try
        expect(box.value).toBe('ayse.sahin');
        expect(submit(fixture).disabled).toBe(false);
      });

      it('lets the admin try another user name, and takes the message away', async () => {
        const fixture = await render();
        fillAdd(fixture);
        click(fixture, submit(fixture));
        await answer(call('POST', USERS), { reason: 'USERNAME_TAKEN', status: 409 }, CONFLICT);
        fixture.detectChanges();

        type(fixture, 'uf-username', 'ayse.sahin2');

        expect(el(fixture).querySelector('#uf-username-err')).toBeNull();
        click(fixture, submit(fixture));
        const sent = call('POST', USERS);
        expect(sent.request.body).toMatchObject({ username: 'ayse.sahin2' });
        await answer(sent, { user: ayse, oneTimePassword: null }, CREATED);
        await reload(fixture, IN_DEMO);
      });

      it('says only that the user could not be saved for a 400, and never repeats the server\'s English', async () => {
        const fixture = await render();
        fillAdd(fixture);

        click(fixture, submit(fixture));
        await answer(call('POST', USERS), { detail: 'An approver needs a level from 1 to 5.', status: 400 }, BAD_REQUEST);
        fixture.detectChanges();

        expect(alerts(panel(fixture))).toEqual(['Kullanıcı kaydedilemedi.']);
        expect(text(el(fixture))).not.toContain('An approver needs a level');
        expect(submit(fixture).disabled).toBe(false);
      });

      it('says the same for a 409 whose reason it does not know', async () => {
        const fixture = await render();
        fillAdd(fixture);

        click(fixture, submit(fixture));
        await answer(call('POST', USERS), { reason: 'SOMETHING_NEW', detail: 'Something new happened.', status: 409 }, CONFLICT);
        fixture.detectChanges();

        expect(alerts(panel(fixture))).toEqual(['Kullanıcı kaydedilemedi.']);
        expect(text(el(fixture))).not.toContain('Something new happened.');
      });

      it('says the same when the server cannot be reached, and takes it away at the next try', async () => {
        const fixture = await render();
        fillAdd(fixture);
        click(fixture, submit(fixture));
        call('POST', USERS).error(new ProgressEvent('error'));
        await settle();
        fixture.detectChanges();
        expect(alerts(panel(fixture))).toEqual(['Kullanıcı kaydedilemedi.']);

        click(fixture, submit(fixture));

        expect(alerts(panel(fixture))).toEqual([]);
        await answer(call('POST', USERS), { user: ayse, oneTimePassword: null }, CREATED);
        await reload(fixture, IN_DEMO);
      });

      it('loads nothing again, as nothing changed', async () => {
        const fixture = await render();
        fillAdd(fixture);

        click(fixture, submit(fixture));
        await answer(call('POST', USERS), { reason: 'USERNAME_TAKEN', status: 409 }, CONFLICT);

        backend.expectNone(r => r.method === 'GET');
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
    it('opens the fields of a change with what the user has, and tells the user name and the role without a box', async () => {
      const fixture = await render();

      click(fixture, buttonIn(rowOf(fixture, 'Ayşe Şahin'), 'Düzenle'));

      expect(text(panel(fixture)!.querySelector('h2'))).toBe('Kullanıcıyı düzenle');
      expect(labelsIn(panel(fixture))).toEqual(['Ad', 'E-posta', 'Telefon', 'Seviye']);
      expect(field(fixture, 'uf-name').value).toBe('Ayşe Şahin');
      expect(field(fixture, 'uf-email').value).toBe('ayse.sahin@sirket.com');
      expect(field(fixture, 'uf-phone').value).toBe('+905551234567');
      expect(field(fixture, 'uf-level').value).toBe('3');
      // the user name and the role never change: they are told, and cannot be typed
      expect(field(fixture, 'uf-username')).toBeNull();
      expect(field(fixture, 'uf-role')).toBeNull();
      expect(factsIn(panel(fixture))).toEqual({ 'Kullanıcı adı': 'ayse.sahin', 'Rol': 'Onaycı' });
      expect(document.activeElement).toBe(field(fixture, 'uf-name'));
      expect(text(submit(fixture))).toBe('Kaydet');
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

    it('puts no level for anyone who is not an approver, and shows none', async () => {
      const fixture = await render(IN_REAL_USE, { demo: false });
      click(fixture, buttonIn(rowOf(fixture, 'Burak Kaya'), 'Düzenle'));
      expect(labelsIn(panel(fixture))).toEqual(['Ad', 'E-posta', 'Telefon']);
      type(fixture, 'uf-email', 'burak.kaya@sirket.com');

      click(fixture, submit(fixture));

      const sent = call('PUT', `${USERS}/a-burak`);
      expect(sent.request.body).toEqual({ displayName: 'Burak Kaya', email: 'burak.kaya@sirket.com', phoneNumber: '+905550000002' });
      expect(Object.keys(sent.request.body as object)).not.toContain('approvalLevel');
      await answer(sent, burak);
      await reload(fixture, IN_REAL_USE);
    });

    it('checks what is typed as it does for a new user', async () => {
      const fixture = await render();
      click(fixture, buttonIn(rowOf(fixture, 'Ayşe Şahin'), 'Düzenle'));
      type(fixture, 'uf-name', '');
      type(fixture, 'uf-phone', '0555');

      click(fixture, submit(fixture));

      backend.expectNone(r => r.method === 'PUT');
      expect(messagesIn(panel(fixture))).toEqual([
        'Ad girin (en fazla 80 karakter).', 'Telefon uluslararası biçimde olmalı (ör. +905551234567).'
      ]);
      expect(document.activeElement).toBe(field(fixture, 'uf-name'));
    });

    it('asks for the level of an approver whose level is gone from the rules', async () => {
      const fixture = await render([{ ...ayse, approvalLevel: 5 }], { levels: [0, 1, 2, 3].map(policy) });
      click(fixture, buttonIn(rowOf(fixture, 'Ayşe Şahin'), 'Düzenle'));

      click(fixture, submit(fixture));

      backend.expectNone(r => r.method === 'PUT');
      expect(messagesIn(panel(fixture))).toEqual(['Seviye seçin.']);
    });

    it('says in its own words what the server turned it down for, in the form', async () => {
      const fixture = await render(IN_REAL_USE, { demo: false });
      click(fixture, buttonIn(rowOf(fixture, 'Burak Kaya'), 'Düzenle'));

      click(fixture, submit(fixture));
      await answer(call('PUT', `${USERS}/a-burak`), { reason: 'DEMO_DATA', detail: 'Not available with the demo data.', status: 409 }, CONFLICT);
      fixture.detectChanges();

      expect(alerts(panel(fixture))).toEqual(['Demo verisi açıkken bu işlem yapılamaz.']);
      expect(text(el(fixture))).not.toContain('Not available with the demo data.');
      expect(panel(fixture)!.querySelector('form')).not.toBeNull();
    });

    it('says only that the user could not be saved for a 400', async () => {
      const fixture = await render();
      click(fixture, buttonIn(rowOf(fixture, 'Ayşe Şahin'), 'Düzenle'));

      click(fixture, submit(fixture));
      await answer(call('PUT', `${USERS}/u-ayse`), { detail: 'An approver needs a level from 1 to 5.', status: 400 }, BAD_REQUEST);
      fixture.detectChanges();

      expect(alerts(panel(fixture))).toEqual(['Kullanıcı kaydedilemedi.']);
      expect(text(el(fixture))).not.toContain('An approver needs a level');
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
    it('offers Şifreyi sıfırla to everyone, and Kodu sıfırla to the people who have a phone linked', async () => {
      const fixture = await render(IN_REAL_USE, { demo: false });

      expect(buttonsIn(rowOf(fixture, 'Ada Admin'))).toEqual(['Düzenle Ada Admin', 'Kapat Ada Admin', 'Şifreyi sıfırla Ada Admin', 'Kodu sıfırla Ada Admin']);
      expect(buttonsIn(rowOf(fixture, 'Burak Kaya'))).toEqual(['Düzenle Burak Kaya', 'Kapat Burak Kaya', 'Şifreyi sıfırla Burak Kaya']);
      expect(buttonsIn(rowOf(fixture, 'Cem Özer'))).toEqual(['Düzenle Cem Özer', 'Kapat Cem Özer', 'Şifreyi sıfırla Cem Özer', 'Kodu sıfırla Cem Özer']);
    });

    it('shows the new one-time password after Şifreyi sıfırla, and no longer once the panel is closed', async () => {
      const fixture = await render(IN_REAL_USE, { demo: false });

      click(fixture, buttonIn(rowOf(fixture, 'Burak Kaya'), 'Şifreyi sıfırla'));
      const sent = call('POST', `${USERS}/a-burak/reset-password`);
      expect(sent.request.body).toBeNull();
      await answer(sent, { oneTimePassword: ONE_TIME });
      await reload(fixture, IN_REAL_USE);

      expect(text(panel(fixture)!.querySelector('h2'))).toBe('Şifre sıfırlandı');
      expect(factsIn(panel(fixture))).toEqual({ 'Ad': 'Burak Kaya', 'Kullanıcı adı': 'burak' });
      expect(text(panel(fixture)!.querySelector('.secret'))).toContain(`Tek seferlik şifre: ${ONE_TIME}`);
      expect(buttonsIn(panel(fixture)!)).toEqual(['Kopyala', 'Kapat']);
      expect(document.activeElement).toBe(panel(fixture));

      click(fixture, buttonIn(panel(fixture), 'Kapat'));

      expect(panel(fixture)).toBeNull();
      expect(el(fixture).innerHTML).not.toContain(ONE_TIME);
      expect(JSON.stringify(fixture.debugElement.injector.get(UsersStore).users())).not.toContain(ONE_TIME);
      expect(document.activeElement).toBe(buttonIn(rowOf(fixture, 'Burak Kaya'), 'Şifreyi sıfırla'));
    });

    it('copies the new password as it copies a first one', async () => {
      const writeText = vi.fn().mockResolvedValue(undefined);
      Object.defineProperty(navigator, 'clipboard', { configurable: true, value: { writeText } });
      const fixture = await render(IN_REAL_USE, { demo: false });
      click(fixture, buttonIn(rowOf(fixture, 'Burak Kaya'), 'Şifreyi sıfırla'));
      await answer(call('POST', `${USERS}/a-burak/reset-password`), { oneTimePassword: ONE_TIME });
      await reload(fixture, IN_REAL_USE);

      click(fixture, buttonIn(panel(fixture), 'Kopyala'));

      expect(writeText).toHaveBeenCalledExactlyOnceWith(ONE_TIME);
    });

    it('takes Kodu sıfırla to the server, and the row waits for the phone again', async () => {
      const fixture = await render(IN_REAL_USE, { demo: false });

      click(fixture, buttonIn(rowOf(fixture, 'Ayşe Şahin'), 'Kodu sıfırla'));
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

      click(fixture, buttonIn(rowOf(fixture, 'Cem Özer'), 'Kodu sıfırla'));
      await answer(call('POST', `${USERS}/a-cem/reset-code`), { reason: 'NO_PHONE_FOR_ROLE', detail: 'Only approvers and admins have a phone linked.', status: 409 }, CONFLICT);
      fixture.detectChanges();

      expect(alerts(el(fixture))).toEqual(['Cem Özer: Bu rolün bağlı telefonu yok.']);
      expect(text(el(fixture))).not.toContain('Only approvers');
    });

    it('shows no panel when the reset of a password fails', async () => {
      const fixture = await render(IN_REAL_USE, { demo: false });

      click(fixture, buttonIn(rowOf(fixture, 'Burak Kaya'), 'Şifreyi sıfırla'));
      await answer(call('POST', `${USERS}/a-burak/reset-password`), null, FAILED);
      fixture.detectChanges();

      expect(panel(fixture)).toBeNull();
      expect(alerts(el(fixture))).toEqual(['Burak Kaya: İşlem yapılamadı.']);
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

    it('closes an account from the list as from the table', async () => {
      screen(true);
      const fixture = await render();

      click(fixture, buttonIn(items(fixture)[0], 'Kapat'));
      await answer(call('POST', `${USERS}/u-ayse/close`), null);
      await reload(fixture, [{ ...ayse, active: false }, deniz, elif, umut]);

      expect(partsOf(items(fixture)[0]).slice(0, 2)).toEqual(['Ayşe Şahin', 'Kapalı']);
      expect(buttonsIn(items(fixture)[0])).toEqual(['Düzenle Ayşe Şahin', 'Yeniden aç Ayşe Şahin']);
      expect(document.activeElement).toBe(buttonIn(items(fixture)[0], 'Yeniden aç'));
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

    it('speaks it in the form, in what it checks and in what it says of a refusal', async () => {
      const fixture = await render();
      click(fixture, buttonIn(el(fixture), 'Add user'));
      expect(text(panel(fixture)!.querySelector('h2'))).toBe('Add user');
      expect(labelsIn(panel(fixture))).toEqual(['Name', 'Username', 'Email', 'Phone', 'Role']);
      expect(Array.from(field(fixture, 'uf-role').options).map(option => text(option))).toEqual(['Select', 'Trader', 'Requester', 'Approver', 'Admin']);

      click(fixture, submit(fixture));
      expect(messagesIn(panel(fixture))).toEqual([
        'Enter a name (at most 80 characters).',
        'Use 3 to 32 characters, starting with a letter or digit: lower-case letters, digits, dots, underscores, hyphens (for example ayse.sahin).',
        'Enter a valid email address (for example ayse@company.com).',
        'Use the international form, such as +905551234567.',
        'Select a role.'
      ]);

      fillAdd(fixture);
      click(fixture, submit(fixture));
      await answer(call('POST', USERS), { reason: 'USERNAME_TAKEN', detail: 'Bu kullanıcı adı kullanılıyor.', status: 409 }, CONFLICT);
      fixture.detectChanges();
      expect(text(el(fixture).querySelector('#uf-username-err'))).toBe('This username is taken.');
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
      click(fixture, buttonIn(rowOf(fixture, 'Burak Kaya'), 'Reset password'));
      await answer(call('POST', `${USERS}/a-burak/reset-password`), { oneTimePassword: ONE_TIME });
      await reload(fixture, IN_REAL_USE);

      expect(text(panel(fixture)!.querySelector('h2'))).toBe('Password reset');
      expect(text(panel(fixture)!.querySelector('.secret'))).toContain(`One-time password: ${ONE_TIME}`);
      expect(text(panel(fixture)!.querySelector('.note'))).toBe('This password is not shown again.');
      expect(buttonsIn(panel(fixture)!)).toEqual(['Copy', 'Close']);
    });
  });
});
