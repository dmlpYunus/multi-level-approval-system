import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { PolicyView, QuorumRule } from '../../api/models';
import { AppConfig } from '../../core/app-config';
import { alerts, answer, buttonIn, click as press, el, field, labelsIn, messagesIn, onBackend, pick, settle, text, tick, type } from '../../ui/page.testing';
import { PoliciesStore } from './policies.store';
import { PolicyForm } from './policy-form';

const POLICIES = '/api/policies';
const rule = (level: number) => `/api/admin/policies/${level}`;
const BAD_REQUEST = { status: 400, statusText: 'Bad Request' };
const NOT_FOUND = { status: 404, statusText: 'Not Found' };
const CONFLICT = { status: 409, statusText: 'Conflict' };
const FAILED = { status: 500, statusText: 'Internal Server Error' };
const FORBIDDEN = { status: 403, statusText: 'Forbidden' };
const LOCKED = { status: 429, statusText: 'Too Many Requests' };
const DEMO_CODE = '/api/auth/code/demo';

const level = (n: number, quorum: QuorumRule, timeout: string, otpRequired = false, smsEnabled = false): PolicyView => ({
  level: n, name: `Level ${n}`, policy: { quorum, timeout, otpRequired, smsEnabled }
});
const LEVEL_3 = level(3, { type: 'COUNT', approvals: 2 }, 'PT30M');
const LEVEL_4 = level(4, { type: 'MAJORITY' }, 'PT15M', true, true);
const LEVEL_5 = level(5, { type: 'ALL' }, 'PT10M', true, true);

/**
 * The form on its own: the fields of a level's rule, what it checks, what it sends, and what it says when the server turns
 * it down. The page, which holds the table and the row that is a form, has its own spec.
 */
describe('PolicyForm', () => {
  let backend: HttpTestingController;

  beforeEach(() => {
    localStorage.setItem('mlas.lang', 'tr');
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), PoliciesStore] });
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

  const { call } = onBackend(() => backend);

  /** What the form told its owner. */
  type Told = { saved: number; closed: number };

  /**
   * The form of a level, with the store behind it done with its first load of the rules, and the admin's code typed in
   * it, which every save asks for ({@code code} of null leaves the box empty).
   */
  async function render(policy: PolicyView = LEVEL_3, code: string | null = '482913'): Promise<{ fixture: ComponentFixture<PolicyForm>; told: Told }> {
    TestBed.inject(PoliciesStore);
    backend.expectOne(POLICIES).flush([LEVEL_3, LEVEL_4, LEVEL_5]);
    await settle();
    const fixture = TestBed.createComponent(PolicyForm);
    fixture.componentRef.setInput('policy', policy);
    const told: Told = { saved: 0, closed: 0 };
    fixture.componentInstance.saved.subscribe(() => told.saved++);
    fixture.componentInstance.closed.subscribe(() => told.closed++);
    fixture.detectChanges();
    if (code !== null) type(fixture, 'pf-admin-code', code);
    return { fixture, told };
  }

  const save = (fixture: ComponentFixture<unknown>) => el(fixture).querySelector('button[type="submit"]') as HTMLButtonElement;
  const sendsOf = (request: { request: { body: unknown } }) => request.request.body as { quorum: { type: string; approvals?: number }; timeoutSeconds: number; otpRequired: boolean; smsEnabled: boolean };

  /** Fills the form of level 3 as an admin would, and presses Kaydet. */
  function fill(fixture: ComponentFixture<unknown>, values: { approvals?: string; minutes?: string } = {}): void {
    if (values.approvals !== undefined) type(fixture, 'pf-approvals', values.approvals);
    if (values.minutes !== undefined) type(fixture, 'pf-minutes', values.minutes);
    press(fixture, save(fixture));
  }

  describe('the fields', () => {
    it('are those of a rule, each labelled, with the cursor in the first', async () => {
      const { fixture } = await render();

      expect(labelsIn(el(fixture))).toEqual(['Kural', 'Süre (dakika)', 'Kod', 'SMS', 'Doğrulama kodu']);
      expect(document.activeElement).toBe(field(fixture, 'pf-kind'));
      expect(text(save(fixture))).toBe('Kaydet');
      expect(text(buttonIn(el(fixture), 'Vazgeç'))).toBe('Vazgeç');
    });

    it('are all reached by a label or a name of their own, and the browser keeps out of them', async () => {
      const { fixture } = await render();

      // a label points at its box, or holds it
      for (const label of Array.from(el(fixture).querySelectorAll('label'))) {
        const box = label.htmlFor ? el(fixture).querySelector('#' + label.htmlFor) : label.querySelector('input');
        expect(box, text(label)).not.toBeNull();
      }
      const approvals = field(fixture, 'pf-approvals');
      expect(approvals.getAttribute('aria-label')).toBe('Onay sayısı');
      // text boxes with a numeric keypad: a number input's own state for what is not a number reads as empty, and the screen
      // wiped what was typed (a decimal point emptied the box); a text box keeps it, and the check says what is wrong
      for (const id of ['pf-approvals', 'pf-minutes']) {
        expect([field(fixture, id).type, field(fixture, id).getAttribute('inputmode'), field(fixture, id).getAttribute('autocomplete')], id).toEqual(['text', 'numeric', 'off']);
      }
      expect([field(fixture, 'pf-otp').type, field(fixture, 'pf-sms').type]).toEqual(['checkbox', 'checkbox']);
    });

    it('offer the three rules a level above 0 can have, and never the one that asks for no approval', async () => {
      const { fixture } = await render();

      const options = Array.from(field(fixture, 'pf-kind').options).map(option => [option.value, text(option)]);

      expect(options).toEqual([['COUNT', 'n onay'], ['MAJORITY', 'Çoğunluk'], ['ALL', 'Hepsi']]);
    });

    it('ask for a number of approvals with n onay only', async () => {
      const { fixture } = await render();
      expect(field(fixture, 'pf-approvals')).not.toBeNull();

      pick(fixture, 'pf-kind', 'MAJORITY');
      expect(field(fixture, 'pf-approvals')).toBeNull();

      pick(fixture, 'pf-kind', 'ALL');
      expect(field(fixture, 'pf-approvals')).toBeNull();

      pick(fixture, 'pf-kind', 'COUNT');
      expect(field(fixture, 'pf-approvals')).not.toBeNull();
    });

    it('start as the level has them: a number of approvals, a majority, or all, with the code and the SMS as they are', async () => {
      const count = await render(LEVEL_3);
      expect([field(count.fixture, 'pf-kind').value, field(count.fixture, 'pf-approvals').value, field(count.fixture, 'pf-minutes').value, field(count.fixture, 'pf-otp').checked, field(count.fixture, 'pf-sms').checked])
        .toEqual(['COUNT', '2', '30', false, false]);
      TestBed.resetTestingModule();

      TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), PoliciesStore] });
      backend = TestBed.inject(HttpTestingController);
      const majority = await render(LEVEL_4);
      expect([field(majority.fixture, 'pf-kind').value, field(majority.fixture, 'pf-approvals'), field(majority.fixture, 'pf-minutes').value, field(majority.fixture, 'pf-otp').checked, field(majority.fixture, 'pf-sms').checked])
        .toEqual(['MAJORITY', null, '15', true, true]);
    });

    it('start as n onay with no number for a rule that asks for no approval, which only level 0 has and has no form', async () => {
      const { fixture } = await render(level(2, { type: 'AUTO' }, 'PT45M'));

      expect(field(fixture, 'pf-kind').value).toBe('COUNT');
      expect(field(fixture, 'pf-approvals').value).toBe('');
    });

    it('give the time limit in minutes, from the hours and minutes it is sent in', async () => {
      const minutesOf = async (timeout: string) => {
        TestBed.resetTestingModule();
        TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), PoliciesStore] });
        backend = TestBed.inject(HttpTestingController);
        const { fixture } = await render(level(3, { type: 'COUNT', approvals: 2 }, timeout));
        return field(fixture, 'pf-minutes').value;
      };

      expect(await minutesOf('PT45M')).toBe('45');
      expect(await minutesOf('PT1H')).toBe('60');
      expect(await minutesOf('PT24H')).toBe('1440');
      expect(await minutesOf('PT1H30M')).toBe('90');
      expect(await minutesOf('PT1M')).toBe('1');
    });

    it('give a time limit that is no whole number of minutes as it is, so that it is told and never cut short without a word', async () => {
      // only a call to the server can set one: PT1M30S is 1.5 minutes, and saving it as 1 would change the rule unseen
      const { fixture } = await render(level(3, { type: 'COUNT', approvals: 2 }, 'PT1M30S'));
      expect(field(fixture, 'pf-minutes').value).toBe('1.5');

      press(fixture, save(fixture));

      backend.expectNone(r => r.method !== 'GET');
      expect(messagesIn(el(fixture))).toEqual(['Süre girin (1 ile 1440 dakika, tam sayı).']);
    });
  });

  describe('checking what is typed', () => {
    it('turns a number of approvals below 1, or none, back with a message under the field, and the cursor in it', async () => {
      const { fixture } = await render();

      for (const approvals of ['', '0', '-1']) {
        fill(fixture, { approvals });

        backend.expectNone(r => r.method !== 'GET');
        expect(messagesIn(el(fixture)), approvals).toEqual(['Onay sayısı girin (tam sayı, en az 1).']);
        expect(field(fixture, 'pf-approvals').getAttribute('aria-invalid'), approvals).toBe('true');
        expect(document.activeElement, approvals).toBe(field(fixture, 'pf-approvals'));
      }
    });

    it('turns a number of approvals that is not whole back, or one the server could not hold, which is a Java int', async () => {
      const { fixture } = await render();

      for (const approvals of ['1.5', '2147483648', '99999999999', '9'.repeat(400)]) {
        fill(fixture, { approvals });

        backend.expectNone(r => r.method !== 'GET');
        expect(messagesIn(el(fixture)), approvals).toEqual(['Onay sayısı girin (tam sayı, en az 1).']);
      }
    });

    it('turns back what is no number in digits: letters, a sign, an exponent, a hexadecimal number, a comma', async () => {
      const { fixture } = await render();

      for (const approvals of ['abc', '+5', '-1', '1e3', '0x10', '3,5', '１２']) {
        fill(fixture, { approvals });

        backend.expectNone(r => r.method !== 'GET');
        expect(messagesIn(el(fixture)), approvals).toEqual(['Onay sayısı girin (tam sayı, en az 1).']);
      }
    });

    it('takes any whole number of approvals from 1 up to what the server holds, with spaces around it or zeros before it', async () => {
      for (const [approvals, sent] of [['1', 1], ['7', 7], ['2147483647', 2147483647], [' 12 ', 12], ['007', 7]] as const) {
        TestBed.resetTestingModule();
        TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), PoliciesStore] });
        backend = TestBed.inject(HttpTestingController);
        const { fixture } = await render();

        fill(fixture, { approvals });

        const request = call('PUT', rule(3));
        expect(sendsOf(request).quorum, approvals).toEqual({ type: 'COUNT', approvals: sent });
        request.flush(LEVEL_3);
        await settle();
      }
    });

    it('turns a time limit of none, below 1 minute, above 24 hours, or part of a minute back', async () => {
      const { fixture } = await render();

      for (const minutes of ['', '0', '-5', '1441', '99999', '20.5', 'ten', '1e2', '0x20']) {
        fill(fixture, { minutes });

        backend.expectNone(r => r.method !== 'GET');
        expect(messagesIn(el(fixture)), minutes).toEqual(['Süre girin (1 ile 1440 dakika, tam sayı).']);
        expect(field(fixture, 'pf-minutes').getAttribute('aria-invalid'), minutes).toBe('true');
        expect(document.activeElement, minutes).toBe(field(fixture, 'pf-minutes'));
      }
    });

    it('takes a time limit of 1 minute to 24 hours, as seconds from 60 to 86,400', async () => {
      for (const [minutes, seconds] of [['1', 60], ['59', 3540], ['60', 3600], ['1440', 86_400], [' 20 ', 1200]] as const) {
        TestBed.resetTestingModule();
        TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), PoliciesStore] });
        backend = TestBed.inject(HttpTestingController);
        const { fixture } = await render();

        fill(fixture, { minutes });

        const sent = call('PUT', rule(3));
        expect(sendsOf(sent).timeoutSeconds, minutes).toBe(seconds);
        sent.flush(LEVEL_3);
        await settle();
      }
    });

    it('shows no message before the first try, however wrong', async () => {
      const { fixture } = await render();

      type(fixture, 'pf-approvals', '0');
      type(fixture, 'pf-minutes', '0');

      expect(messagesIn(el(fixture))).toEqual([]);
      expect(field(fixture, 'pf-approvals').getAttribute('aria-invalid')).toBeNull();
      expect(field(fixture, 'pf-minutes').getAttribute('aria-invalid')).toBeNull();
    });

    it('marks each box that is wrong and points it at its message', async () => {
      const { fixture } = await render();

      fill(fixture, { approvals: '0', minutes: '0' });

      for (const id of ['approvals', 'minutes']) {
        const box = field(fixture, 'pf-' + id);
        expect(box.getAttribute('aria-invalid'), id).toBe('true');
        const message = el(fixture).querySelector('#' + box.getAttribute('aria-describedby'));
        expect(message?.tagName, id).toBe('SMALL');
        expect(message?.classList.contains('err'), id).toBe(true);
      }
    });

    it('puts the cursor in the first box that is wrong, and in the next once the first is right', async () => {
      const { fixture } = await render();
      fill(fixture, { approvals: '0', minutes: '0' });
      expect(document.activeElement).toBe(field(fixture, 'pf-approvals'));

      type(fixture, 'pf-approvals', '3');
      press(fixture, save(fixture));

      expect(document.activeElement).toBe(field(fixture, 'pf-minutes'));
    });

    it('takes the message away from a box as soon as it is right', async () => {
      const { fixture } = await render();
      fill(fixture, { minutes: '0' });
      expect(field(fixture, 'pf-minutes').getAttribute('aria-invalid')).toBe('true');

      type(fixture, 'pf-minutes', '20');

      expect(messagesIn(el(fixture))).toEqual([]);
      expect(field(fixture, 'pf-minutes').getAttribute('aria-invalid')).toBeNull();
      expect(field(fixture, 'pf-minutes').getAttribute('aria-describedby')).toBeNull();
    });

    it('does not check the number of approvals when the rule is a majority or all, whatever its box held', async () => {
      const { fixture } = await render();
      type(fixture, 'pf-approvals', '0');
      pick(fixture, 'pf-kind', 'MAJORITY');

      press(fixture, save(fixture));

      expect(messagesIn(el(fixture))).toEqual([]);
      const sent = call('PUT', rule(3));
      expect(sendsOf(sent).quorum).toEqual({ type: 'MAJORITY' });
      sent.flush(LEVEL_4);
      await settle();
    });

    it('asks again for the number when n onay is chosen again, and the box still holds what was typed', async () => {
      const { fixture } = await render();
      type(fixture, 'pf-approvals', '5');
      pick(fixture, 'pf-kind', 'ALL');

      pick(fixture, 'pf-kind', 'COUNT');

      expect(field(fixture, 'pf-approvals').value).toBe('5');
    });
  });

  describe('what it sends', () => {
    it('is a number of approvals, the time limit in seconds, and the code and the SMS as they are ticked', async () => {
      const { fixture } = await render();
      tick(fixture, 'pf-otp', true);
      tick(fixture, 'pf-sms', true);

      fill(fixture, { approvals: '3', minutes: '20' });

      const sent = call('PUT', rule(3));
      expect(sent.request.body).toEqual({ quorum: { type: 'COUNT', approvals: 3 }, timeoutSeconds: 1200, otpRequired: true, smsEnabled: true });
      sent.flush(LEVEL_3);
      await settle();
    });

    it('says the code and the SMS either way: a body that left one out would switch it off', async () => {
      const { fixture } = await render(LEVEL_4);
      tick(fixture, 'pf-otp', false);

      press(fixture, save(fixture));

      const sent = call('PUT', rule(4));
      expect(Object.keys(sent.request.body as object)).toEqual(['quorum', 'timeoutSeconds', 'otpRequired', 'smsEnabled']);
      expect(sent.request.body).toEqual({ quorum: { type: 'MAJORITY' }, timeoutSeconds: 900, otpRequired: false, smsEnabled: true });
      sent.flush(LEVEL_4);
      await settle();
    });

    it('is for the level the form was made for, and for no other', async () => {
      const { fixture } = await render(LEVEL_5);

      press(fixture, save(fixture));

      const sent = call('PUT', rule(5));
      expect(sendsOf(sent).quorum).toEqual({ type: 'ALL' });
      sent.flush(LEVEL_5);
      await settle();
    });

    it('is nothing but the rule: no approvals with a majority, however it was typed before', async () => {
      const { fixture } = await render();
      type(fixture, 'pf-approvals', '4');
      pick(fixture, 'pf-kind', 'ALL');

      press(fixture, save(fixture));

      const sent = call('PUT', rule(3));
      expect(Object.keys(sendsOf(sent).quorum)).toEqual(['type']);
      sent.flush(LEVEL_5);
      await settle();
    });

    it('tells its owner that it was saved once the server has answered, and not before', async () => {
      const { fixture, told } = await render();

      press(fixture, save(fixture));
      const sent = call('PUT', rule(3));
      expect(told.saved).toBe(0);
      await answer(sent, LEVEL_3);

      expect(told).toEqual({ saved: 1, closed: 0 });
    });

    it('puts the answer in the rules the store holds, which the screen shows', async () => {
      const { fixture } = await render();
      const store = TestBed.inject(PoliciesStore);

      press(fixture, save(fixture));
      await answer(call('PUT', rule(3)), level(3, { type: 'COUNT', approvals: 3 }, 'PT20M'));

      expect(store.policies().find(p => p.level === 3)!.policy).toEqual({ quorum: { type: 'COUNT', approvals: 3 }, timeout: 'PT20M', otpRequired: false, smsEnabled: false });
      expect(store.policies().find(p => p.level === 4)).toEqual(LEVEL_4);
    });
  });

  describe('the admin\'s code', () => {
    const codeBox = (fixture: ComponentFixture<unknown>) => field(fixture, 'pf-admin-code');

    it('goes in the header of every save, and not in the body', async () => {
      const { fixture } = await render(LEVEL_3, '135 790');

      press(fixture, save(fixture));

      const sent = call('PUT', rule(3));
      expect(sent.request.headers.get('X-One-Time-Code')).toBe('135790');
      expect(Object.keys(sent.request.body as object)).not.toContain('code');
      await answer(sent, LEVEL_3);
    });

    it('is asked for with the other fields: none, or one that is not six digits, is turned back under its field', async () => {
      const { fixture } = await render(LEVEL_3, null);

      press(fixture, save(fixture));
      expect(messagesIn(el(fixture))).toEqual(['Altı haneli kodu girin.']);
      expect(codeBox(fixture).getAttribute('aria-invalid')).toBe('true');
      expect(codeBox(fixture).getAttribute('aria-describedby')).toBe('pf-admin-code-err');
      expect(document.activeElement).toBe(codeBox(fixture));

      type(fixture, 'pf-admin-code', '48291');
      press(fixture, save(fixture));
      backend.expectNone(r => r.method === 'PUT');
      expect(messagesIn(el(fixture))).toEqual(['Altı haneli kodu girin.']);
    });

    it('says to enter the code, not that it was not accepted, when it is saved again with the box empty after a refusal', async () => {
      const { fixture } = await render();
      fill(fixture, { minutes: '20' });
      await answer(call('PUT', rule(3)), { violation: 'CODE_REFUSED' }, FORBIDDEN);
      fixture.detectChanges();
      expect(alerts(el(fixture))).toEqual(['Kod kabul edilmedi.']);

      press(fixture, save(fixture));

      expect(messagesIn(el(fixture))).toEqual(['Altı haneli kodu girin.']);
    });

    it.each([
      ['not accepted', { violation: 'CODE_REFUSED' }, FORBIDDEN, 'Kod kabul edilmedi.', ''],
      ['used before', { violation: 'CODE_USED' }, FORBIDDEN, 'Bu kod kullanıldı. Sıradaki kodu girin.', ''],
      ['turned down while code entry is closed', { violation: 'CODE_LOCKED' }, LOCKED, 'Çok sayıda hatalı kod girildi. Bir süre sonra yeniden deneyin.', '482913']
    ])('keeps the form open for a code that was %s, says so under the field, and puts the cursor there', async (_, body, status, said, left) => {
      const { fixture, told } = await render();
      fill(fixture, { minutes: '20' });

      await answer(call('PUT', rule(3)), body, status);
      fixture.detectChanges();

      expect(alerts(el(fixture))).toEqual([said]);
      expect(text(el(fixture).querySelector('#pf-admin-code-err'))).toBe(said);
      expect(codeBox(fixture).value).toBe(left);
      expect(codeBox(fixture).getAttribute('aria-invalid')).toBe('true');
      expect(document.activeElement).toBe(codeBox(fixture));
      expect(field(fixture, 'pf-minutes').value).toBe('20');
      expect(told).toEqual({ saved: 0, closed: 0 });
    });

    it('shows the admin\'s code beside the field in the demo', async () => {
      const loaded = TestBed.inject(AppConfig).load();
      backend.expectOne('/api/config').flush({ demo: true });
      await loaded;
      const { fixture } = await render();

      backend.expectOne(DEMO_CODE).flush({ code: '482913', validUntil: new Date(Date.now() + 20_000).toISOString() });
      fixture.detectChanges();

      expect(text(el(fixture).querySelector('g-code-field .demo'))).toBe('Demo kodu: 482 913');
    });
  });

  describe('giving it up and sending it twice', () => {
    it('tells its owner that it was given up when Vazgeç is pressed, and sends nothing', async () => {
      const { fixture, told } = await render();
      fill(fixture, { minutes: '0' });

      press(fixture, buttonIn(el(fixture), 'Vazgeç'));

      backend.expectNone(r => r.method !== 'GET');
      expect(told).toEqual({ saved: 0, closed: 1 });
    });

    it('sends nothing twice while the first is on its way', async () => {
      const { fixture } = await render();

      // both presses come before the screen has drawn the first one's effect
      save(fixture).click();
      save(fixture).click();
      fixture.detectChanges();

      expect(save(fixture).disabled).toBe(true);
      expect(save(fixture).getAttribute('aria-busy')).toBe('true');
      const sent = backend.match(r => r.method === 'PUT');
      expect(sent).toHaveLength(1);
      sent[0].flush(LEVEL_3);
      await settle();
    });

    it('cannot be given up while the save is on its way, so that the answer finds it there', async () => {
      const { fixture, told } = await render();

      // the second press comes before the screen has drawn the first one's effect
      save(fixture).click();
      buttonIn(el(fixture), 'Vazgeç')!.click();
      fixture.detectChanges();

      expect(buttonIn(el(fixture), 'Vazgeç')!.disabled).toBe(true);
      expect(told.closed).toBe(0);
      await answer(call('PUT', rule(3)), LEVEL_3);
      expect(told.saved).toBe(1);
    });

    it('cannot be given up or sent while something else of the screen is being changed, however fast it is pressed', async () => {
      const { fixture, told } = await render();
      const store = TestBed.inject(PoliciesStore);
      // the buttons are taken before the screen has drawn that the other save is on its way: they are still on, and only the guards of the code stand in the way
      const giveUp = buttonIn(el(fixture), 'Vazgeç')!;
      const send = save(fixture);

      void store.change(5, { quorum: { type: 'ALL' }, timeoutSeconds: 600, otpRequired: true, smsEnabled: true }, '482913');
      giveUp.click();
      send.click();
      fixture.detectChanges();

      expect(buttonIn(el(fixture), 'Vazgeç')!.disabled).toBe(true);
      expect(save(fixture).disabled).toBe(true);
      expect(told).toEqual({ saved: 0, closed: 0 });
      const sent = backend.match(r => r.method !== 'GET');
      expect(sent.map(r => `${r.request.method} ${r.request.url}`)).toEqual([`PUT ${rule(5)}`]);
      sent[0].flush(LEVEL_5);
      await settle();
      fixture.detectChanges();
      expect(buttonIn(el(fixture), 'Vazgeç')!.disabled).toBe(false);
    });
  });

  describe('when the server turns it down', () => {
    /** The way the server words a refusal: in English, in `detail`, never to be shown on a Turkish screen. */
    const problem = (status: number, detail: string) => ({ type: 'about:blank', title: 'x', status, detail });

    async function refusedWith(status: { status: number; statusText: string }, detail: string) {
      const rendered = await render();
      fill(rendered.fixture, { minutes: '20' });
      await answer(call('PUT', rule(3)), problem(status.status, detail), status);
      rendered.fixture.detectChanges();
      return rendered;
    }

    it('says Kural kaydedilemedi. for a 400, above the buttons and as an alert, in the words of this app', async () => {
      const { fixture, told } = await refusedWith(BAD_REQUEST, 'The time limit must be from 60 to 86400 seconds.');

      expect(alerts(el(fixture))).toEqual(['Kural kaydedilemedi.']);
      expect(el(fixture).querySelector('p.error')?.getAttribute('role')).toBe('alert');
      expect(el(fixture).textContent).not.toContain('seconds');
      expect(told).toEqual({ saved: 0, closed: 0 });
    });

    it('says the same for a failure of the server', async () => {
      const { fixture } = await refusedWith(FAILED, 'Boom.');

      expect(alerts(el(fixture))).toEqual(['Kural kaydedilemedi.']);
      expect(el(fixture).textContent).not.toContain('Boom');
    });

    it('says the same when there is no answer at all', async () => {
      const { fixture } = await render();
      press(fixture, save(fixture));

      call('PUT', rule(3)).error(new ProgressEvent('error'));
      await settle();
      fixture.detectChanges();

      expect(alerts(el(fixture))).toEqual(['Kural kaydedilemedi.']);
    });

    it('says in its own words that the rule of this level cannot be changed, for a 409', async () => {
      const { fixture } = await refusedWith(CONFLICT, 'Level 0 always passes without approval.');

      expect(alerts(el(fixture))).toEqual(['Bu seviyenin kuralı değiştirilemez.']);
      expect(el(fixture).textContent).not.toContain('Level 0');
    });

    it('says in its own words that the level was not found, for a 404', async () => {
      const { fixture } = await refusedWith(NOT_FOUND, 'No policy for severity level 3');

      expect(alerts(el(fixture))).toEqual(['Seviye bulunamadı.']);
      expect(el(fixture).textContent).not.toContain('No policy');
    });

    it('keeps what was typed, and turns the buttons on again for the next try', async () => {
      const { fixture } = await refusedWith(BAD_REQUEST, 'English');

      expect(field(fixture, 'pf-minutes').value).toBe('20');
      expect(save(fixture).disabled).toBe(false);
      expect(buttonIn(el(fixture), 'Vazgeç')!.disabled).toBe(false);
    });

    it('takes the message away when the next try starts, and saves the next one that the server takes', async () => {
      const { fixture, told } = await refusedWith(BAD_REQUEST, 'English');

      press(fixture, save(fixture));
      expect(alerts(el(fixture))).toEqual([]);
      await answer(call('PUT', rule(3)), level(3, { type: 'COUNT', approvals: 2 }, 'PT20M'));

      expect(told.saved).toBe(1);
    });
  });

  describe('in English', () => {
    beforeEach(() => localStorage.setItem('mlas.lang', 'en'));

    const problem = () => ({ detail: 'English.' });

    it('speaks the language of the interface: the labels, the kinds, the buttons, and what is wrong', async () => {
      const { fixture } = await render();

      expect(labelsIn(el(fixture))).toEqual(['Rule', 'Time limit (minutes)', 'Code', 'SMS', 'One-time code']);
      expect(field(fixture, 'pf-approvals').getAttribute('aria-label')).toBe('Number of approvals');
      expect(Array.from(field(fixture, 'pf-kind').options).map(option => text(option))).toEqual(['n approvals', 'Majority', 'All']);
      expect(text(save(fixture))).toBe('Save');
      expect(text(buttonIn(el(fixture), 'Back'))).toBe('Back');

      fill(fixture, { approvals: '0', minutes: '0' });
      expect(messagesIn(el(fixture))).toEqual(['Enter the number of approvals (a whole number, at least 1).', 'Enter a time limit in whole minutes (1 to 1440).']);
    });

    it('says what the server turned down in English', async () => {
      const { fixture } = await render();
      press(fixture, save(fixture));
      await answer(call('PUT', rule(3)), problem(), BAD_REQUEST);
      fixture.detectChanges();
      expect(alerts(el(fixture))).toEqual(['The rule could not be saved.']);

      press(fixture, save(fixture));
      await answer(call('PUT', rule(3)), problem(), CONFLICT);
      fixture.detectChanges();
      expect(alerts(el(fixture))).toEqual(['The rule of this level cannot be changed.']);

      press(fixture, save(fixture));
      await answer(call('PUT', rule(3)), problem(), NOT_FOUND);
      fixture.detectChanges();
      expect(alerts(el(fixture))).toEqual(['The level was not found.']);
    });
  });
});
