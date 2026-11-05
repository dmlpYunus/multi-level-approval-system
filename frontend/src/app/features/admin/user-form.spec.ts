import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { AddedUser, AdminUser, PolicyView } from '../../api/models';
import { UserForm } from './user-form';
import { UsersStore } from './users.store';

const USERS = '/api/admin/users';
const POLICIES = '/api/policies';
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

/** An approver, at level 3, and a trader who has a first login to finish. */
const ayse = user({ id: 'u-ayse', username: 'ayse.sahin', displayName: 'Ayşe Şahin', email: 'ayse.sahin@sirket.com', phoneNumber: '+905551234567', role: 'APPROVER', approvalLevel: 3 });
const burak = user({ id: 'a-burak', username: 'burak', displayName: 'Burak Kaya', email: 'burak@sirket.com', phoneNumber: '+905550000002', ready: false });

/**
 * The form on its own: the fields of a new user, or of a person who is there, what it checks, what it sends, and what
 * it says when the server turns it down. The page, which holds the panel and the list, has its own spec.
 */
describe('UserForm', () => {
  let backend: HttpTestingController;

  beforeEach(() => {
    localStorage.setItem('mlas.lang', 'tr');
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), UsersStore] });
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    try {
      backend.verify();
    } finally {
      // a test that left a call open fails once, and does not leave the module to fail the tests after it
      TestBed.resetTestingModule();
    }
  });

  const settle = () => new Promise(resolve => setTimeout(resolve));

  /** What the form told its owner. */
  type Told = { added: AddedUser[]; saved: number; closed: number };

  /** The form, with the store behind it done with its first load of the users and of the rules. */
  async function render(options: { person?: AdminUser; levels?: PolicyView[] } = {}): Promise<{ fixture: ComponentFixture<UserForm>; told: Told }> {
    TestBed.inject(UsersStore);
    backend.expectOne(USERS).flush([]);
    backend.expectOne(POLICIES).flush(options.levels ?? LEVELS_0_TO_5);
    await settle();
    const fixture = TestBed.createComponent(UserForm);
    if (options.person) fixture.componentRef.setInput('user', options.person);
    const told: Told = { added: [], saved: 0, closed: 0 };
    fixture.componentInstance.added.subscribe(added => told.added.push(added));
    fixture.componentInstance.saved.subscribe(() => told.saved++);
    fixture.componentInstance.closed.subscribe(() => told.closed++);
    fixture.detectChanges();
    return { fixture, told };
  }

  const el = (fixture: ComponentFixture<unknown>) => fixture.nativeElement as HTMLElement;
  const text = (node: Element | null | undefined) => node?.textContent?.replace(/\s+/g, ' ').trim() ?? '';
  const field = (fixture: ComponentFixture<unknown>, id: string) => el(fixture).querySelector('#' + id) as HTMLInputElement & HTMLSelectElement;
  const labelsIn = (scope: Element | null) => Array.from(scope?.querySelectorAll('label') ?? []).map(label => text(label));
  const alerts = (scope: Element | null) => Array.from(scope?.querySelectorAll('[role="alert"]') ?? []).map(alert => text(alert));
  const messagesIn = (scope: Element | null) => Array.from(scope?.querySelectorAll('small.err') ?? []).map(small => text(small));
  const factsIn = (scope: Element | null) =>
    Object.fromEntries(Array.from(scope?.querySelectorAll('dt') ?? []).map(dt => [text(dt), text(dt.nextElementSibling)]));
  const submit = (fixture: ComponentFixture<unknown>) => el(fixture).querySelector('button[type="submit"]') as HTMLButtonElement;
  const buttonIn = (scope: Element | null, label: string) =>
    Array.from(scope?.querySelectorAll('button') ?? []).find(button => text(button).startsWith(label)) as HTMLButtonElement | undefined;

  function press(fixture: ComponentFixture<unknown>, button: HTMLButtonElement | undefined): void {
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

  /** Fills the fields of a new user as an admin would. */
  function fillAdd(fixture: ComponentFixture<unknown>, values: Partial<typeof NEW_APPROVER> = {}): void {
    const v = { ...NEW_APPROVER, ...values };
    type(fixture, 'uf-name', v.name);
    type(fixture, 'uf-username', v.username);
    type(fixture, 'uf-email', v.email);
    type(fixture, 'uf-phone', v.phone);
    pick(fixture, 'uf-role', v.role);
    if (v.role === 'APPROVER') pick(fixture, 'uf-level', v.level);
  }

  /** The one call to {@code url} by {@code method} that the form has made. */
  const call = (method: string, url: string): TestRequest => backend.expectOne(r => r.method === method && r.url === url);

  /** Answers a call, and lets what follows from it happen. */
  async function answer(request: TestRequest, body: unknown, status?: { status: number; statusText: string }): Promise<void> {
    request.flush(body, status);
    await settle();
  }

  /** The list that the store loads again after a change, which the server answers with nothing of interest here. */
  async function reload(): Promise<void> {
    await settle();
    call('GET', USERS).flush([]);
    await settle();
  }

  describe('a new user', () => {
    it('has the fields of a new user, each labelled, and the cursor in the first', async () => {
      const { fixture } = await render();

      expect(labelsIn(el(fixture))).toEqual(['Ad', 'Kullanıcı adı', 'E-posta', 'Telefon', 'Rol']);
      expect(document.activeElement).toBe(field(fixture, 'uf-name'));
      expect(text(submit(fixture))).toBe('Ekle');
      expect(text(buttonIn(el(fixture), 'Vazgeç'))).toBe('Vazgeç');
    });

    it('labels each box, and keeps the browser from filling in the admin\'s own details', async () => {
      const { fixture } = await render();

      for (const label of Array.from(el(fixture).querySelectorAll('label'))) {
        const box = el(fixture).querySelector('#' + label.htmlFor) as HTMLInputElement;
        expect(box, text(label)).not.toBeNull();
        expect(box.getAttribute('autocomplete') ?? 'off', text(label)).toBe('off');
      }
      expect(field(fixture, 'uf-email').type).toBe('email');
      expect(field(fixture, 'uf-phone').type).toBe('tel');
    });

    it('offers the four roles, and asks for a choice before any is taken', async () => {
      const { fixture } = await render();

      const options = Array.from(field(fixture, 'uf-role').options).map(option => [option.value, text(option)]);

      expect(options).toEqual([['', 'Seçin'], ['TRADER', 'Yatırımcı'], ['REQUESTER', 'Talep sahibi'], ['APPROVER', 'Onaycı'], ['ADMIN', 'Yönetici']]);
      expect(field(fixture, 'uf-role').value).toBe('');
    });

    it('asks for a level only of an approver, from the lowest level to the highest one that has a rule', async () => {
      const { fixture } = await render();
      expect(field(fixture, 'uf-level')).toBeNull();

      pick(fixture, 'uf-role', 'APPROVER');

      expect(labelsIn(el(fixture))).toEqual(['Ad', 'Kullanıcı adı', 'E-posta', 'Telefon', 'Rol', 'Seviye']);
      expect(Array.from(field(fixture, 'uf-level').options).map(option => text(option)))
        .toEqual(['Seçin', '1 Çok düşük', '2 Düşük', '3 Orta', '4 Yüksek', '5 Kritik']);

      pick(fixture, 'uf-role', 'ADMIN');
      expect(field(fixture, 'uf-level')).toBeNull();
    });

    it('stops at the highest level the rules define', async () => {
      const { fixture } = await render({ levels: [0, 1, 2, 3].map(policy) });

      pick(fixture, 'uf-role', 'APPROVER');

      expect(Array.from(field(fixture, 'uf-level').options).map(option => option.value)).toEqual(['', '1', '2', '3']);
    });

    it('posts the fields of a level-3 approver, and hands the answer, one-time password and all, to its owner', async () => {
      const { fixture, told } = await render();
      fillAdd(fixture);

      press(fixture, submit(fixture));
      const sent = call('POST', USERS);
      expect(sent.request.body).toEqual({
        displayName: 'Ayşe Şahin', username: 'ayse.sahin', email: 'ayse.sahin@sirket.com', phoneNumber: '+905551234567', role: 'APPROVER', approvalLevel: 3
      });
      await answer(sent, { user: ayse, oneTimePassword: ONE_TIME }, CREATED);
      await reload();

      expect(told.added).toEqual([{ user: ayse, oneTimePassword: ONE_TIME }]);
      expect(told.saved).toBe(0);
    });

    it('posts anyone else without a level', async () => {
      const { fixture } = await render();
      fillAdd(fixture, { name: 'Burak Kaya', username: 'burak', email: 'burak@sirket.com', phone: '+905550000002', role: 'TRADER' });

      press(fixture, submit(fixture));

      const sent = call('POST', USERS);
      expect(sent.request.body).toEqual({ displayName: 'Burak Kaya', username: 'burak', email: 'burak@sirket.com', phoneNumber: '+905550000002', role: 'TRADER' });
      expect(Object.keys(sent.request.body as object)).not.toContain('approvalLevel');
      await answer(sent, { user: burak, oneTimePassword: null }, CREATED);
      await reload();
    });

    it('does not send the level of an approver that the admin then made someone else', async () => {
      const { fixture } = await render();
      fillAdd(fixture);
      pick(fixture, 'uf-role', 'REQUESTER');

      press(fixture, submit(fixture));

      const sent = call('POST', USERS);
      expect(Object.keys(sent.request.body as object)).not.toContain('approvalLevel');
      await answer(sent, { user: burak, oneTimePassword: null }, CREATED);
      await reload();
    });

    it('sends what was typed without the spaces around it', async () => {
      const { fixture } = await render();
      fillAdd(fixture, { name: '  Ayşe Şahin ', username: ' ayse.sahin ', email: ' ayse.sahin@sirket.com ', phone: ' +905551234567 ' });

      press(fixture, submit(fixture));

      const sent = call('POST', USERS);
      expect(sent.request.body).toEqual({
        displayName: 'Ayşe Şahin', username: 'ayse.sahin', email: 'ayse.sahin@sirket.com', phoneNumber: '+905551234567', role: 'APPROVER', approvalLevel: 3
      });
      await answer(sent, { user: ayse, oneTimePassword: null }, CREATED);
      await reload();
    });

    it('sends nothing twice while the first is on its way', async () => {
      const { fixture } = await render();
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
      await reload();
    });

    it('tells its owner that it was given up when Vazgeç is pressed, and sends nothing', async () => {
      const { fixture, told } = await render();
      fillAdd(fixture);

      press(fixture, buttonIn(el(fixture), 'Vazgeç'));

      backend.expectNone(r => r.method === 'POST');
      expect(told).toEqual({ added: [], saved: 0, closed: 1 });
    });

    it('cannot be given up while the add is on its way, so that the answer, one-time password and all, finds it there', async () => {
      const { fixture, told } = await render();
      fillAdd(fixture);

      // the second press comes before the screen has drawn the first one's effect
      submit(fixture).click();
      buttonIn(el(fixture), 'Vazgeç')!.click();
      fixture.detectChanges();

      expect(buttonIn(el(fixture), 'Vazgeç')!.disabled).toBe(true);
      expect(submit(fixture).disabled).toBe(true);
      expect(told.closed).toBe(0);
      await answer(call('POST', USERS), { user: ayse, oneTimePassword: ONE_TIME }, CREATED);
      expect(told.added).toEqual([{ user: ayse, oneTimePassword: ONE_TIME }]);
      await reload();
    });

    it('cannot be given up, or sent, while something else of the screen is being changed', async () => {
      const { fixture, told } = await render();
      fillAdd(fixture);
      const store = TestBed.inject(UsersStore);

      void store.close('u-other');
      fixture.detectChanges();
      expect(buttonIn(el(fixture), 'Vazgeç')!.disabled).toBe(true);
      expect(submit(fixture).disabled).toBe(true);
      buttonIn(el(fixture), 'Vazgeç')!.click();
      submit(fixture).click();

      expect(told.closed).toBe(0);
      const sent = backend.match(r => r.method !== 'GET');
      expect(sent.map(r => `${r.request.method} ${r.request.url}`)).toEqual([`POST ${USERS}/u-other/close`]);
      sent[0].flush(null);
      await settle();
      await reload();
      fixture.detectChanges();
      expect(buttonIn(el(fixture), 'Vazgeç')!.disabled).toBe(false);
    });

    describe('checking what is typed', () => {
      it('turns an empty form back with a message under each field, and the cursor in the first', async () => {
        const { fixture } = await render();

        press(fixture, submit(fixture));

        backend.expectNone(r => r.method === 'POST');
        expect(messagesIn(el(fixture))).toEqual([
          'Ad girin (en fazla 80 karakter).',
          'Kullanıcı adı 3 ile 32 karakter olmalı, harf ya da rakamla başlamalı: küçük harf, rakam, nokta, alt çizgi, tire (ör. ayse.sahin).',
          'Geçerli bir e-posta adresi girin (ör. ayse@sirket.com).',
          'Telefon uluslararası biçimde olmalı (ör. +905551234567).',
          'Rol seçin.'
        ]);
        expect(document.activeElement).toBe(field(fixture, 'uf-name'));
      });

      it('shows no message before the first try', async () => {
        const { fixture } = await render();

        type(fixture, 'uf-username', 'X');

        expect(messagesIn(el(fixture))).toEqual([]);
        expect(field(fixture, 'uf-username').getAttribute('aria-invalid')).toBeNull();
      });

      it('marks each field that is wrong and points it at its message', async () => {
        const { fixture } = await render();
        fillAdd(fixture, { name: '', username: 'X', email: 'nope', phone: '1', role: 'APPROVER', level: '' });

        press(fixture, submit(fixture));

        for (const id of ['name', 'username', 'email', 'phone', 'level']) {
          const box = field(fixture, 'uf-' + id);
          expect(box.getAttribute('aria-invalid'), id).toBe('true');
          const message = el(fixture).querySelector('#' + box.getAttribute('aria-describedby'));
          expect(message?.tagName, id).toBe('SMALL');
        }
        expect(text(el(fixture).querySelector('#uf-level-err'))).toBe('Seviye seçin.');
      });

      it('takes the message away from a field as soon as it is right', async () => {
        const { fixture } = await render();
        fillAdd(fixture, { email: 'nope' });
        press(fixture, submit(fixture));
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
        const { fixture } = await render();
        fillAdd(fixture);
        type(fixture, 'uf-' + id, typed);

        press(fixture, submit(fixture));

        backend.expectNone(r => r.method === 'POST');
        expect(field(fixture, 'uf-' + id).getAttribute('aria-invalid')).toBe('true');
        expect(messagesIn(el(fixture))).toHaveLength(1);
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
        const { fixture } = await render();
        fillAdd(fixture);
        type(fixture, 'uf-' + id, typed);

        press(fixture, submit(fixture));

        const sent = call('POST', USERS);
        expect(sent.request.body).toMatchObject({ [key]: typed });
        expect(messagesIn(el(fixture))).toEqual([]);
        await answer(sent, { user: ayse, oneTimePassword: null }, CREATED);
        await reload();
      });
    });

    describe('when the server turns it down', () => {
      it('says in its own words that the user name is taken, under the user name, and not in the server\'s', async () => {
        const { fixture } = await render();
        fillAdd(fixture);

        press(fixture, submit(fixture));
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
        const { fixture } = await render();
        fillAdd(fixture);
        press(fixture, submit(fixture));
        await answer(call('POST', USERS), { reason: 'USERNAME_TAKEN', status: 409 }, CONFLICT);
        fixture.detectChanges();

        type(fixture, 'uf-username', 'ayse.sahin2');

        expect(el(fixture).querySelector('#uf-username-err')).toBeNull();
        press(fixture, submit(fixture));
        const sent = call('POST', USERS);
        expect(sent.request.body).toMatchObject({ username: 'ayse.sahin2' });
        await answer(sent, { user: ayse, oneTimePassword: null }, CREATED);
        await reload();
      });

      it('says only that the user could not be saved for a 400, and never repeats the server\'s English', async () => {
        const { fixture } = await render();
        fillAdd(fixture);

        press(fixture, submit(fixture));
        await answer(call('POST', USERS), { detail: 'An approver needs a level from 1 to 5.', status: 400 }, BAD_REQUEST);
        fixture.detectChanges();

        expect(alerts(el(fixture))).toEqual(['Kullanıcı kaydedilemedi.']);
        expect(text(el(fixture))).not.toContain('An approver needs a level');
        expect(submit(fixture).disabled).toBe(false);
      });

      it('says the same for a 409 whose reason it does not know', async () => {
        const { fixture } = await render();
        fillAdd(fixture);

        press(fixture, submit(fixture));
        await answer(call('POST', USERS), { reason: 'SOMETHING_NEW', detail: 'Something new happened.', status: 409 }, CONFLICT);
        fixture.detectChanges();

        expect(alerts(el(fixture))).toEqual(['Kullanıcı kaydedilemedi.']);
        expect(text(el(fixture))).not.toContain('Something new happened.');
      });

      it('says the same when the server cannot be reached, and takes it away at the next try', async () => {
        const { fixture } = await render();
        fillAdd(fixture);
        press(fixture, submit(fixture));
        call('POST', USERS).error(new ProgressEvent('error'));
        await settle();
        fixture.detectChanges();
        expect(alerts(el(fixture))).toEqual(['Kullanıcı kaydedilemedi.']);

        press(fixture, submit(fixture));

        expect(alerts(el(fixture))).toEqual([]);
        await answer(call('POST', USERS), { user: ayse, oneTimePassword: null }, CREATED);
        await reload();
      });

      it('loads nothing again, as nothing changed, and tells its owner of nothing', async () => {
        const { fixture, told } = await render();
        fillAdd(fixture);

        press(fixture, submit(fixture));
        await answer(call('POST', USERS), { reason: 'USERNAME_TAKEN', status: 409 }, CONFLICT);

        backend.expectNone(r => r.method === 'GET');
        expect(told).toEqual({ added: [], saved: 0, closed: 0 });
      });
    });
  });

  describe('a person who is there', () => {
    it('has what the person has, and tells the user name and the role without a box', async () => {
      const { fixture } = await render({ person: ayse });

      expect(labelsIn(el(fixture))).toEqual(['Ad', 'E-posta', 'Telefon', 'Seviye']);
      expect(field(fixture, 'uf-name').value).toBe('Ayşe Şahin');
      expect(field(fixture, 'uf-email').value).toBe('ayse.sahin@sirket.com');
      expect(field(fixture, 'uf-phone').value).toBe('+905551234567');
      expect(field(fixture, 'uf-level').value).toBe('3');
      // the user name and the role never change: they are told, and cannot be typed
      expect(field(fixture, 'uf-username')).toBeNull();
      expect(field(fixture, 'uf-role')).toBeNull();
      expect(factsIn(el(fixture))).toEqual({ 'Kullanıcı adı': 'ayse.sahin', 'Rol': 'Onaycı' });
      expect(document.activeElement).toBe(field(fixture, 'uf-name'));
      expect(text(submit(fixture))).toBe('Kaydet');
    });

    it('puts what was changed, and tells its owner that it was saved', async () => {
      const { fixture, told } = await render({ person: ayse });
      type(fixture, 'uf-name', 'Ayşe Şahin Kaya');
      type(fixture, 'uf-phone', '+905559876543');
      pick(fixture, 'uf-level', '4');

      press(fixture, submit(fixture));
      const sent = call('PUT', `${USERS}/u-ayse`);
      expect(sent.request.body).toEqual({ displayName: 'Ayşe Şahin Kaya', email: 'ayse.sahin@sirket.com', phoneNumber: '+905559876543', approvalLevel: 4 });
      await answer(sent, { ...ayse, displayName: 'Ayşe Şahin Kaya' });
      await reload();

      expect(told).toEqual({ added: [], saved: 1, closed: 0 });
    });

    it('puts no level for anyone who is not an approver, and shows none', async () => {
      const { fixture } = await render({ person: burak });
      expect(labelsIn(el(fixture))).toEqual(['Ad', 'E-posta', 'Telefon']);
      type(fixture, 'uf-email', 'burak.kaya@sirket.com');

      press(fixture, submit(fixture));

      const sent = call('PUT', `${USERS}/a-burak`);
      expect(sent.request.body).toEqual({ displayName: 'Burak Kaya', email: 'burak.kaya@sirket.com', phoneNumber: '+905550000002' });
      expect(Object.keys(sent.request.body as object)).not.toContain('approvalLevel');
      await answer(sent, burak);
      await reload();
    });

    it('checks what is typed as it does for a new user', async () => {
      const { fixture } = await render({ person: ayse });
      type(fixture, 'uf-name', '');
      type(fixture, 'uf-phone', '0555');

      press(fixture, submit(fixture));

      backend.expectNone(r => r.method === 'PUT');
      expect(messagesIn(el(fixture))).toEqual([
        'Ad girin (en fazla 80 karakter).', 'Telefon uluslararası biçimde olmalı (ör. +905551234567).'
      ]);
      expect(document.activeElement).toBe(field(fixture, 'uf-name'));
    });

    it('asks for the level of an approver whose level is gone from the rules', async () => {
      const { fixture } = await render({ person: { ...ayse, approvalLevel: 5 }, levels: [0, 1, 2, 3].map(policy) });

      press(fixture, submit(fixture));

      backend.expectNone(r => r.method === 'PUT');
      expect(messagesIn(el(fixture))).toEqual(['Seviye seçin.']);
    });

    it('says in its own words what the server turned it down for', async () => {
      const { fixture, told } = await render({ person: burak });

      press(fixture, submit(fixture));
      await answer(call('PUT', `${USERS}/a-burak`), { reason: 'DEMO_DATA', detail: 'Not available with the demo data.', status: 409 }, CONFLICT);
      fixture.detectChanges();

      expect(alerts(el(fixture))).toEqual(['Demo verisi açıkken bu işlem yapılamaz.']);
      expect(text(el(fixture))).not.toContain('Not available with the demo data.');
      expect(el(fixture).querySelector('form')).not.toBeNull();
      expect(told.saved).toBe(0);
    });

    it('says only that the user could not be saved for a 400', async () => {
      const { fixture } = await render({ person: ayse });

      press(fixture, submit(fixture));
      await answer(call('PUT', `${USERS}/u-ayse`), { detail: 'An approver needs a level from 1 to 5.', status: 400 }, BAD_REQUEST);
      fixture.detectChanges();

      expect(alerts(el(fixture))).toEqual(['Kullanıcı kaydedilemedi.']);
      expect(text(el(fixture))).not.toContain('An approver needs a level');
    });
  });

  describe('in English', () => {
    beforeEach(() => localStorage.setItem('mlas.lang', 'en'));

    it('speaks it in the labels, in what it checks and in what it says of a refusal', async () => {
      const { fixture } = await render();
      expect(labelsIn(el(fixture))).toEqual(['Name', 'Username', 'Email', 'Phone', 'Role']);
      expect(Array.from(field(fixture, 'uf-role').options).map(option => text(option))).toEqual(['Select', 'Trader', 'Requester', 'Approver', 'Admin']);
      expect(text(submit(fixture))).toBe('Add');
      expect(text(buttonIn(el(fixture), 'Back'))).toBe('Back');

      press(fixture, submit(fixture));
      expect(messagesIn(el(fixture))).toEqual([
        'Enter a name (at most 80 characters).',
        'Use 3 to 32 characters, starting with a letter or digit: lower-case letters, digits, dots, underscores, hyphens (for example ayse.sahin).',
        'Enter a valid email address (for example ayse@company.com).',
        'Use the international form, such as +905551234567.',
        'Select a role.'
      ]);

      fillAdd(fixture);
      press(fixture, submit(fixture));
      await answer(call('POST', USERS), { reason: 'USERNAME_TAKEN', detail: 'Bu kullanıcı adı kullanılıyor.', status: 409 }, CONFLICT);
      fixture.detectChanges();
      expect(text(el(fixture).querySelector('#uf-username-err'))).toBe('This username is taken.');
    });

    it('speaks it when a save fails for no reason it knows', async () => {
      const { fixture } = await render({ person: ayse });

      press(fixture, submit(fixture));
      await answer(call('PUT', `${USERS}/u-ayse`), null, FAILED);
      fixture.detectChanges();

      expect(alerts(el(fixture))).toEqual(['The user could not be saved.']);
    });
  });
});
