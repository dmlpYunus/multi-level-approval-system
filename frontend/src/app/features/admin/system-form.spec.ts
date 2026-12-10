import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { AddedSystem, AdminSystem } from '../../api/models';
import { AppConfig } from '../../core/app-config';
import { I18n } from '../../core/i18n/i18n.service';
import { RequestTypes } from '../../core/request-types';
import { alerts, answer, buttonIn, click as press, el, factsIn, field, labelsIn, messagesIn, onBackend, settle, text, type } from '../../ui/page.testing';
import { SystemForm } from './system-form';
import { SystemsStore } from './systems.store';

const SYSTEMS = '/api/admin/systems';
const CREATED = { status: 201, statusText: 'Created' };
const CONFLICT = { status: 409, statusText: 'Conflict' };
const BAD_REQUEST = { status: 400, statusText: 'Bad Request' };
const FAILED = { status: 500, statusText: 'Internal Server Error' };
const FORBIDDEN = { status: 403, statusText: 'Forbidden' };
const LOCKED = { status: 429, statusText: 'Too Many Requests' };
const DEMO_CODE = '/api/auth/code/demo';
const KEY = 'mlas_7Hk2VnQx9TzLp4RwB1cEa8YdUo3JfGm6SiXe0NtAqPw';
const SECRET = 'whsec_Zk3mV8qT1xRwN5pLc7YbHd2JfUe4SaGo9iXt6AuQnBE=';

const system = (fields: Partial<AdminSystem> = {}): AdminSystem => ({
  id: 's1', name: 'Müşteri sistemi', requestTypeTr: 'Kredi limiti', requestTypeEn: 'Credit limit', code: 'credit-limit', webhookUrl: null, active: true,
  createdAt: '2026-11-05T09:00:00Z', demo: false, ...fields
});

/** A system an admin connected, with a webhook, and one without. */
const crm = system({ id: 's-crm', webhookUrl: 'https://crm.sirket.com/hooks/approval' });
const portal = system({ id: 's-portal', name: 'Portal', requestTypeTr: 'Erişim talebi', requestTypeEn: 'Access request', code: 'access-request' });

/**
 * The form on its own: the fields of a new system, or of one that is there, what it checks, what it sends, and what it
 * says when the server turns it down. The page, which holds the panel and the list, has its own spec.
 */
describe('SystemForm', () => {
  let backend: HttpTestingController;

  beforeEach(() => {
    localStorage.setItem('mlas.lang', 'tr');
    // the store's reload of the request types has its own spec: here it must not add a call to the ones a test expects
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(), SystemsStore, { provide: RequestTypes, useValue: { refresh: () => Promise.resolve() } }]
    });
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
  type Told = { added: AddedSystem[]; saved: number; closed: number };

  /** The form, with the store behind it done with its first load of the systems. */
  async function render(options: { system?: AdminSystem } = {}): Promise<{ fixture: ComponentFixture<SystemForm>; told: Told }> {
    TestBed.inject(SystemsStore);
    backend.expectOne(SYSTEMS).flush([]);
    await settle();
    const fixture = TestBed.createComponent(SystemForm);
    if (options.system) fixture.componentRef.setInput('system', options.system);
    const told: Told = { added: [], saved: 0, closed: 0 };
    fixture.componentInstance.added.subscribe(added => told.added.push(added));
    fixture.componentInstance.saved.subscribe(() => told.saved++);
    fixture.componentInstance.closed.subscribe(() => told.closed++);
    fixture.detectChanges();
    return { fixture, told };
  }

  const submit = (fixture: ComponentFixture<unknown>) => el(fixture).querySelector('button[type="submit"]') as HTMLButtonElement;

  const NEW_SYSTEM = {
    name: 'Müşteri sistemi', requestTypeTr: 'Kredi limiti', requestTypeEn: 'Credit limit', code: 'credit-limit', webhook: 'https://crm.sirket.com/hooks/approval', adminCode: '482913'
  };

  /** Fills the fields of a new system as an admin would, the admin's code last. */
  function fillAdd(fixture: ComponentFixture<unknown>, values: Partial<typeof NEW_SYSTEM> = {}): void {
    const v = { ...NEW_SYSTEM, ...values };
    type(fixture, 'sf-name', v.name);
    type(fixture, 'sf-type-tr', v.requestTypeTr);
    type(fixture, 'sf-type-en', v.requestTypeEn);
    type(fixture, 'sf-code', v.code);
    type(fixture, 'sf-webhook', v.webhook);
    type(fixture, 'sf-admin-code', v.adminCode);
  }

  /** The list that the store loads again after a change, which the server answers with nothing of interest here. */
  async function reload(): Promise<void> {
    await settle();
    call('GET', SYSTEMS).flush([]);
    await settle();
  }

  const added = (fields: Partial<AdminSystem> = {}): AddedSystem => ({ system: system(fields), key: KEY, webhookSecret: SECRET });

  describe('a new system', () => {
    it('has the fields of a new system, each labelled, the webhook marked as optional, and the cursor in the first', async () => {
      const { fixture } = await render();

      expect(labelsIn(el(fixture))).toEqual(['Ad', 'Talep türü (Türkçe)', 'Talep türü (İngilizce)', 'Kod', 'Webhook adresi (isteğe bağlı)', 'Doğrulama kodu']);
      expect(document.activeElement).toBe(field(fixture, 'sf-name'));
      expect(text(submit(fixture))).toBe('Bağla');
      expect(text(buttonIn(el(fixture), 'Vazgeç'))).toBe('Vazgeç');
    });

    it('labels each box, and keeps the browser from filling in the admin\'s own details', async () => {
      const { fixture } = await render();

      for (const label of Array.from(el(fixture).querySelectorAll('label'))) {
        const box = el(fixture).querySelector('#' + label.htmlFor) as HTMLInputElement;
        expect(box, text(label)).not.toBeNull();
        // the admin's own code is the one box the browser may fill in, from a message it was sent
        expect(box.getAttribute('autocomplete') ?? 'off', text(label)).toBe(box.id === 'sf-admin-code' ? 'one-time-code' : 'off');
      }
      expect(field(fixture, 'sf-webhook').type).toBe('url');
      expect(field(fixture, 'sf-code').getAttribute('autocapitalize')).toBe('none');
    });

    it('posts the fields of a system with a webhook, and hands the answer, key and secret and all, to its owner', async () => {
      const { fixture, told } = await render();
      fillAdd(fixture);

      press(fixture, submit(fixture));
      const sent = call('POST', SYSTEMS);
      expect(sent.request.body).toEqual({
        name: 'Müşteri sistemi', requestTypeTr: 'Kredi limiti', requestTypeEn: 'Credit limit', code: 'credit-limit', webhookUrl: 'https://crm.sirket.com/hooks/approval'
      });
      await answer(sent, added({ webhookUrl: 'https://crm.sirket.com/hooks/approval' }), CREATED);
      await reload();

      expect(told.added).toEqual([added({ webhookUrl: 'https://crm.sirket.com/hooks/approval' })]);
      expect(told.saved).toBe(0);
    });

    it('has a Turkish and an English field for the request type, each of at most 60 characters', async () => {
      const { fixture } = await render();

      expect(text(el(fixture).querySelector('label[for="sf-type-tr"]'))).toBe('Talep türü (Türkçe)');
      expect(text(el(fixture).querySelector('label[for="sf-type-en"]'))).toBe('Talep türü (İngilizce)');
      expect(field(fixture, 'sf-type-tr').maxLength).toBe(60);
      expect(field(fixture, 'sf-type-en').maxLength).toBe(60);
    });

    it('turns back both request types empty, with the message under the Turkish field only', async () => {
      const { fixture } = await render();
      fillAdd(fixture, { requestTypeTr: ' ', requestTypeEn: '' });

      press(fixture, submit(fixture));

      backend.expectNone(r => r.method === 'POST');
      expect(text(el(fixture).querySelector('#sf-type-tr-err'))).toBe('Talep türünü Türkçe, İngilizce ya da iki dilde girin (her biri en çok 60 karakter).');
      expect(field(fixture, 'sf-type-tr').getAttribute('aria-describedby')).toBe('sf-type-tr-err');
      expect(el(fixture).querySelector('#sf-type-en-err')).toBeNull();
      expect(field(fixture, 'sf-type-en').getAttribute('aria-invalid')).toBeNull();
    });

    it('puts the message of a name that is too long under that field only, when the other is fine', async () => {
      const { fixture } = await render();
      fillAdd(fixture, { requestTypeTr: 'Kredi limiti', requestTypeEn: 't'.repeat(61) });

      press(fixture, submit(fixture));

      backend.expectNone(r => r.method === 'POST');
      expect(el(fixture).querySelector('#sf-type-tr-err')).toBeNull();
      expect(text(el(fixture).querySelector('#sf-type-en-err'))).toContain('en çok 60 karakter');
      expect(field(fixture, 'sf-type-en').getAttribute('aria-invalid')).toBe('true');
    });

    it('sends the one name that was given, and null for the other', async () => {
      const { fixture } = await render();
      fillAdd(fixture, { requestTypeTr: '', requestTypeEn: 'Price change' });

      press(fixture, submit(fixture));

      const sent = call('POST', SYSTEMS);
      expect(sent.request.body).toEqual({
        name: 'Müşteri sistemi', requestTypeTr: null, requestTypeEn: 'Price change', code: 'credit-limit', webhookUrl: 'https://crm.sirket.com/hooks/approval'
      });
      await answer(sent, added(), CREATED);
      await reload();
    });

    it('sends a blank webhook as null, the server refuses an empty one', async () => {
      const { fixture } = await render();
      fillAdd(fixture, { webhook: '' });

      press(fixture, submit(fixture));

      const sent = call('POST', SYSTEMS);
      expect(sent.request.body).toEqual({ name: 'Müşteri sistemi', requestTypeTr: 'Kredi limiti', requestTypeEn: 'Credit limit', code: 'credit-limit', webhookUrl: null });
      await answer(sent, added(), CREATED);
      await reload();
    });

    it('sends what was typed without the spaces around it, and a webhook of spaces as none', async () => {
      const { fixture } = await render();
      fillAdd(fixture, { name: '  Müşteri sistemi ', requestTypeTr: ' Kredi limiti  ', requestTypeEn: ' Credit limit ', code: ' credit-limit ', webhook: '   ' });

      press(fixture, submit(fixture));

      const sent = call('POST', SYSTEMS);
      expect(sent.request.body).toEqual({ name: 'Müşteri sistemi', requestTypeTr: 'Kredi limiti', requestTypeEn: 'Credit limit', code: 'credit-limit', webhookUrl: null });
      await answer(sent, added(), CREATED);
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
      const sent = backend.match(r => r.method === 'POST' && r.url === SYSTEMS);
      expect(sent).toHaveLength(1);
      sent[0].flush(added(), CREATED);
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

    it('cannot be given up while the add is on its way, so that the answer, key and secret and all, finds it there', async () => {
      const { fixture, told } = await render();
      fillAdd(fixture);

      // the second press comes before the screen has drawn the first one's effect
      submit(fixture).click();
      buttonIn(el(fixture), 'Vazgeç')!.click();
      fixture.detectChanges();

      expect(buttonIn(el(fixture), 'Vazgeç')!.disabled).toBe(true);
      expect(submit(fixture).disabled).toBe(true);
      expect(told.closed).toBe(0);
      await answer(call('POST', SYSTEMS), added(), CREATED);
      expect(told.added).toEqual([added()]);
      await reload();
    });

    it('cannot be given up, or sent, while something else of the screen is being changed, however fast it is pressed', async () => {
      const { fixture, told } = await render();
      fillAdd(fixture);
      const store = TestBed.inject(SystemsStore);
      // the buttons are taken before the screen has drawn that the other change is on its way: they are still on, and only the guards of the code stand in the way
      const giveUp = buttonIn(el(fixture), 'Vazgeç')!;
      const send = submit(fixture);

      void store.close('s-other');
      giveUp.click();
      send.click();
      fixture.detectChanges();

      expect(buttonIn(el(fixture), 'Vazgeç')!.disabled).toBe(true);
      expect(submit(fixture).disabled).toBe(true);
      expect(told.closed).toBe(0);
      const sent = backend.match(r => r.method !== 'GET');
      expect(sent.map(r => `${r.request.method} ${r.request.url}`)).toEqual([`POST ${SYSTEMS}/s-other/close`]);
      sent[0].flush(null);
      await settle();
      await reload();
      fixture.detectChanges();
      expect(buttonIn(el(fixture), 'Vazgeç')!.disabled).toBe(false);
    });

    describe('checking what is typed', () => {
      it('turns an empty form back with a message under each field that needs one, and the cursor in the first', async () => {
        const { fixture } = await render();

        press(fixture, submit(fixture));

        backend.expectNone(r => r.method === 'POST');
        // the webhook is optional, so an empty one is no mistake
        expect(messagesIn(el(fixture))).toEqual([
          'Ad girin (en fazla 60 karakter).',
          'Talep türünü Türkçe, İngilizce ya da iki dilde girin (her biri en çok 60 karakter).',
          'Kod 2 ile 40 karakter olmalı, harfle başlamalı: küçük harf, rakam, tire (ör. price-change).',
          'Altı haneli kodu girin.'
        ]);
        expect(document.activeElement).toBe(field(fixture, 'sf-name'));
      });

      it('shows no message before the first try', async () => {
        const { fixture } = await render();

        type(fixture, 'sf-code', 'X');

        expect(messagesIn(el(fixture))).toEqual([]);
        expect(field(fixture, 'sf-code').getAttribute('aria-invalid')).toBeNull();
      });

      it('marks each field that is wrong and points it at its message', async () => {
        const { fixture } = await render();
        fillAdd(fixture, { name: '', requestTypeTr: '', requestTypeEn: '', code: 'X', webhook: 'nope' });

        press(fixture, submit(fixture));

        for (const id of ['name', 'type-tr', 'code', 'webhook']) {
          const box = field(fixture, 'sf-' + id);
          expect(box.getAttribute('aria-invalid'), id).toBe('true');
          const message = el(fixture).querySelector('#' + box.getAttribute('aria-describedby'));
          expect(message?.tagName, id).toBe('SMALL');
        }
        expect(text(el(fixture).querySelector('#sf-webhook-err'))).toBe('http ya da https ile başlayan geçerli bir adres girin (ör. https://sistem.sirket.com/webhook).');
      });

      it('takes the message away from a field as soon as it is right', async () => {
        const { fixture } = await render();
        fillAdd(fixture, { code: 'Credit Limit' });
        press(fixture, submit(fixture));
        expect(field(fixture, 'sf-code').getAttribute('aria-invalid')).toBe('true');

        type(fixture, 'sf-code', 'credit-limit');

        expect(field(fixture, 'sf-code').getAttribute('aria-invalid')).toBeNull();
        expect(field(fixture, 'sf-code').getAttribute('aria-describedby')).toBeNull();
        expect(el(fixture).querySelector('#sf-code-err')).toBeNull();
      });

      it('puts the cursor in the first field that is wrong, whichever it is', async () => {
        const { fixture } = await render();
        fillAdd(fixture, { code: 'X', webhook: 'nope' });

        press(fixture, submit(fixture));

        expect(document.activeElement).toBe(field(fixture, 'sf-code'));
      });

      it.each([
        ['a name of 61 characters', 'name', 'n'.repeat(61)],
        ['a name of spaces', 'name', '   '],
        ['a Turkish request type of 61 characters', 'type-tr', 't'.repeat(61)],
        ['an English request type of 61 characters', 'type-en', 't'.repeat(61)],
        ['a code of one character', 'code', 'a'],
        ['a code of 41 characters', 'code', `a${'b'.repeat(40)}`],
        ['a code with a capital', 'code', 'Price-change'],
        ['a code that starts with a digit', 'code', '1price'],
        ['a code that starts with a hyphen', 'code', '-price'],
        ['a code with an underscore', 'code', 'price_change'],
        ['a code with a letter outside ASCII', 'code', 'fiyat-değişikliği'],
        ['a code with a space in it', 'code', 'price change'],
        ['a webhook without a scheme', 'webhook', 'shop.example.com/hook'],
        ['a webhook that is no web address', 'webhook', 'ftp://shop.example.com/hook'],
        ['a webhook of a scheme and no host', 'webhook', 'https:///hook'],
        ['a webhook without the slashes', 'webhook', 'http:shop.example.com'],
        ['a webhook with one slash', 'webhook', 'http:/hooks'],
        ['a webhook with a space in the host', 'webhook', 'http://shop example.com/hook'],
        ['a webhook with a space in the path', 'webhook', 'https://shop.example.com/a hook'],
        ['a webhook whose host has an underscore, which the server cannot read as a host', 'webhook', 'http://shop_api:8080/hooks'],
        ['a webhook whose host starts with a hyphen', 'webhook', 'http://-shop.example.com/hook'],
        ['a webhook whose host ends with a hyphen', 'webhook', 'http://shop-.example.com/hook'],
        ['a webhook whose host has a letter outside ASCII', 'webhook', 'http://mağaza.example.com/hook'],
        ['a webhook with a port that is no number', 'webhook', 'http://shop.example.com:abc/hook'],
        ['a webhook with a character the server cannot read in its path', 'webhook', 'https://shop.example.com/<hook>'],
        ['a webhook with a broken escape', 'webhook', 'https://shop.example.com/hook%zz'],
        ['a webhook with an unclosed bracket for an address', 'webhook', 'http://[::1/hook'],
        ['a webhook with a whole pair of brackets in its path', 'webhook', 'http://a.b/[1]'],
        ['a webhook with an opening bracket in its path', 'webhook', 'http://a.b/a['],
        ['a webhook with a closing bracket in its path', 'webhook', 'http://a.b/a]'],
        ['a webhook with a broken escape in the user', 'webhook', 'http://a%zz@a.b/hook'],
        ['a webhook with a bracket in the user', 'webhook', 'http://a[b@a.b/hook'],
        ['a webhook with a second hash in its fragment', 'webhook', 'https://shop.example.com/hook#a#b'],
        ['a webhook with a bracket in a path that has a query', 'webhook', 'https://shop.example.com/a[1]?ids[]=1'],
        ['a webhook with a no-break space in it, which is a space', 'webhook', `https://shop.example.com/a${String.fromCharCode(0xa0)}b`],
        ['a webhook with a control character from beyond ASCII in it', 'webhook', `https://shop.example.com/a${String.fromCharCode(0x85)}b`],
        ['a webhook on an IPv6 address whose zone has a hyphen, which the server cannot read', 'webhook', 'http://[fe80::1%eth-0]/hook'],
        ['a webhook on an IPv6 address with a percent sign and no zone after it', 'webhook', 'http://[fe80::1%]/hook'],
        ['a webhook on an IPv6 address that has no brackets', 'webhook', 'http://fe80::1/hook']
      ])('turns back %s', async (_, id, typed) => {
        const { fixture } = await render();
        fillAdd(fixture);
        type(fixture, 'sf-' + id, typed);

        press(fixture, submit(fixture));

        backend.expectNone(r => r.method === 'POST');
        expect(field(fixture, 'sf-' + id).getAttribute('aria-invalid')).toBe('true');
        expect(messagesIn(el(fixture))).toHaveLength(1);
      });

      it.each([
        ['a name of 60 characters', 'name', 'name', 'n'.repeat(60)],
        ['a name with letters outside ASCII', 'name', 'name', 'Çağlar Öztürk Sistemi'],
        ['a Turkish request type of 60 characters', 'type-tr', 'requestTypeTr', 't'.repeat(60)],
        ['an English request type of 60 characters', 'type-en', 'requestTypeEn', 't'.repeat(60)],
        ['a request type with letters outside ASCII', 'type-tr', 'requestTypeTr', 'Şikâyet çözümü'],
        ['a code of two characters', 'code', 'code', 'ab'],
        ['a code of 40 characters', 'code', 'code', `a${'b'.repeat(39)}`],
        ['a code with digits and hyphens', 'code', 'code', 'price-change-2'],
        ['a code that ends with a hyphen, which the server takes', 'code', 'code', 'price-'],
        ['a webhook on the web', 'webhook', 'webhookUrl', 'https://shop.example.com/hooks/approval'],
        ['a webhook on a name inside the network', 'webhook', 'webhookUrl', 'http://localhost:8080/hook'],
        ['a webhook on a private address', 'webhook', 'webhookUrl', 'http://10.0.0.5/hook'],
        ['a webhook on a service name with a hyphen', 'webhook', 'webhookUrl', 'http://shop-api:8080/hooks'],
        ['a webhook with capitals in the scheme and the host', 'webhook', 'webhookUrl', 'HTTPS://Shop.Example.com/Hook'],
        ['a webhook on an address in brackets', 'webhook', 'webhookUrl', 'https://[::1]:8443/hook'],
        ['a webhook with a query and a fragment', 'webhook', 'webhookUrl', 'https://shop.example.com/hook?team=a#top'],
        ['a webhook with a letter outside ASCII in the path', 'webhook', 'webhookUrl', 'https://shop.example.com/onay/ünlü'],
        ['a webhook with an escape in the path', 'webhook', 'webhookUrl', 'https://shop.example.com/a%20hook'],
        ['a webhook of a host alone', 'webhook', 'webhookUrl', 'https://shop.example.com'],
        ['a webhook with brackets in its query and its fragment, which the server takes', 'webhook', 'webhookUrl', 'https://shop.example.com/hook?ids[]=1&ids[]=2#part[1]'],
        ['a webhook with a zero-width no-break space in its path, which the server takes as a character beyond ASCII that is no space', 'webhook', 'webhookUrl', `https://shop.example.com/a${String.fromCharCode(0xfeff)}b`],
        ['a webhook on an IPv6 address with a zone that is written as an escape of the percent sign', 'webhook', 'webhookUrl', 'http://[fe80::1%25eth0]/hook'],
        ['a webhook on an IPv6 address with a zone, and a port', 'webhook', 'webhookUrl', 'http://[fe80::1%eth0]:8080/x'],
        ['a webhook on an IPv6 address with a zone of one digit', 'webhook', 'webhookUrl', 'http://[::1%1]/'],
        ['a webhook on an IPv6 address with a zone that has an underscore and a dot', 'webhook', 'webhookUrl', 'http://[fe80::1%en_0.1]/hook']
      ])('lets through %s', async (_, id, key, typed) => {
        const { fixture } = await render();
        fillAdd(fixture);
        type(fixture, 'sf-' + id, typed);

        press(fixture, submit(fixture));

        const sent = call('POST', SYSTEMS);
        expect(sent.request.body).toMatchObject({ [key]: typed });
        expect(messagesIn(el(fixture))).toEqual([]);
        await answer(sent, added(), CREATED);
        await reload();
      });

      /** The gate sends no user name or password from an address, and the list and the audit trail would show them: the server refuses them, and the form says so in its own words. */
      it.each([
        ['a user and a password', 'http://hook:s3cret@shop.example.com/hook'],
        ['a user alone', 'http://hook@shop.example.com/hook'],
        ['a password alone', 'http://:s3cret@shop.example.com/hook'],
        ['an @ with nothing before it, which is an empty user', 'http://@shop.example.com/hook'],
        ['a user with an escape and the signs a user may have', 'http://hook%40team:s3cret!~*\'();&=+$,@shop.example.com/hook'],
        ['a user and a password on an address in brackets, with a port', 'https://user:pass@[::1]:8443/hook'],
        ['a user and a password, with capitals in the scheme', 'HTTPS://svc:S3cret@hooks.example.com/x']
      ])('turns back a webhook with %s, and says that an address holds no user name or password', async (_, typed) => {
        const { fixture } = await render();
        fillAdd(fixture, { webhook: typed });

        press(fixture, submit(fixture));

        backend.expectNone(r => r.method === 'POST');
        expect(field(fixture, 'sf-webhook').getAttribute('aria-invalid')).toBe('true');
        expect(messagesIn(el(fixture))).toEqual(['Webhook adresi kullanıcı adı ya da şifre içeremez.']);
        expect(field(fixture, 'sf-webhook').getAttribute('aria-describedby')).toBe('sf-webhook-err');
      });

      it('says it in English', async () => {
        const { fixture } = await render();
        TestBed.inject(I18n).setLang('en');
        fillAdd(fixture, { webhook: 'https://svc:S3cret@hooks.example.com/x' });

        press(fixture, submit(fixture));

        expect(messagesIn(el(fixture))).toEqual(['The webhook address cannot contain a user name or password.']);
      });

      it('lets through an @ in the path, the query or the fragment, which is no user', async () => {
        const { fixture } = await render();
        fillAdd(fixture, { webhook: 'https://shop.example.com/team@a/hook?to=ops@sirket.com#by@gate' });

        press(fixture, submit(fixture));

        const sent = call('POST', SYSTEMS);
        expect(sent.request.body).toMatchObject({ webhookUrl: 'https://shop.example.com/team@a/hook?to=ops@sirket.com#by@gate' });
        expect(messagesIn(el(fixture))).toEqual([]);
        await answer(sent, added(), CREATED);
        await reload();
      });

      /** The places where the rule is a little more open than the server (the comment of the rule lists them): the server answers, and the form says only that the system could not be saved. */
      it.each([
        ['a host whose last label starts with a digit', 'http://a.1b/hook'],
        ['a host of three numbers', 'http://1.2.3/hook'],
        ['four numbers that are no address', 'http://256.1.1.1/hook'],
        ['brackets round what is no IPv6 address', 'http://[1:2:3]/hook'],
        ['a port beyond what the server reads as a port', 'https://shop.example.com:2147483648/hook']
      ])('leaves %s to the server, which refuses it', async (_, typed) => {
        const { fixture } = await render();
        fillAdd(fixture, { webhook: typed });

        press(fixture, submit(fixture));
        const sent = call('POST', SYSTEMS);
        expect(sent.request.body).toMatchObject({ webhookUrl: typed });
        await answer(sent, { detail: 'The webhook address must be an absolute http or https address with a host', status: 400 }, BAD_REQUEST);
        fixture.detectChanges();

        expect(messagesIn(el(fixture))).toEqual([]);
        expect(alerts(el(fixture))).toEqual(['Sistem kaydedilemedi.']);
      });

      it('says in its own words that trade-order is reserved, under the code, and sends nothing', async () => {
        const { fixture } = await render();
        fillAdd(fixture, { code: 'trade-order' });

        press(fixture, submit(fixture));

        backend.expectNone(r => r.method === 'POST');
        expect(messagesIn(el(fixture))).toEqual(['Bu kod ayrılmış.']);
        expect(field(fixture, 'sf-code').getAttribute('aria-invalid')).toBe('true');
        expect(field(fixture, 'sf-code').getAttribute('aria-describedby')).toBe('sf-code-err');
        expect(document.activeElement).toBe(field(fixture, 'sf-code'));
      });

      it('lets through a code that only starts like the reserved one', async () => {
        const { fixture } = await render();
        fillAdd(fixture, { code: 'trade-orders' });

        press(fixture, submit(fixture));

        await answer(call('POST', SYSTEMS), added(), CREATED);
        await reload();
      });
    });

    describe('when the server turns it down', () => {
      it('says in its own words that the code is taken, under the code, and not in the server\'s', async () => {
        const { fixture } = await render();
        fillAdd(fixture);

        press(fixture, submit(fixture));
        await answer(call('POST', SYSTEMS), { reason: 'CODE_TAKEN', detail: 'Another system has this code.', status: 409 }, CONFLICT);
        fixture.detectChanges();

        const box = field(fixture, 'sf-code');
        expect(text(el(fixture).querySelector('#sf-code-err'))).toBe('Bu kod kullanılıyor.');
        expect(box.getAttribute('aria-invalid')).toBe('true');
        expect(box.getAttribute('aria-describedby')).toBe('sf-code-err');
        expect(document.activeElement).toBe(box);
        expect(text(el(fixture))).not.toContain('Another system has this code.');
        // the form stays open, filled, for another try
        expect(box.value).toBe('credit-limit');
        expect(submit(fixture).disabled).toBe(false);
        expect(alerts(el(fixture))).toEqual([]);
      });

      it('lets the admin try another code, and takes the message away', async () => {
        const { fixture } = await render();
        fillAdd(fixture);
        press(fixture, submit(fixture));
        await answer(call('POST', SYSTEMS), { reason: 'CODE_TAKEN', status: 409 }, CONFLICT);
        fixture.detectChanges();

        type(fixture, 'sf-code', 'credit-limit-2');

        expect(el(fixture).querySelector('#sf-code-err')).toBeNull();
        press(fixture, submit(fixture));
        const sent = call('POST', SYSTEMS);
        expect(sent.request.body).toMatchObject({ code: 'credit-limit-2' });
        await answer(sent, added({ code: 'credit-limit-2' }), CREATED);
        await reload();
      });

      it('keeps the code that was taken wrong, also when it is typed again with spaces around it', async () => {
        const { fixture } = await render();
        fillAdd(fixture);
        press(fixture, submit(fixture));
        await answer(call('POST', SYSTEMS), { reason: 'CODE_TAKEN', status: 409 }, CONFLICT);
        fixture.detectChanges();

        type(fixture, 'sf-code', ' credit-limit ');

        expect(text(el(fixture).querySelector('#sf-code-err'))).toBe('Bu kod kullanılıyor.');
      });

      it('says at the webhook that a private address is not taken, in its own words, with the cursor there', async () => {
        const { fixture } = await render();
        fillAdd(fixture, { webhook: 'http://10.1.2.3:9000/approval' });

        press(fixture, submit(fixture));
        await answer(call('POST', SYSTEMS), { reason: 'WEBHOOK_PRIVATE', detail: 'The webhook address must not be a private address', status: 400 }, BAD_REQUEST);
        fixture.detectChanges();

        const box = field(fixture, 'sf-webhook');
        expect(text(el(fixture).querySelector('#sf-webhook-err'))).toBe('Webhook adresi yerel ya da özel ağ adresi olamaz.');
        expect(box.getAttribute('aria-invalid')).toBe('true');
        expect(box.getAttribute('aria-describedby')).toBe('sf-webhook-err');
        expect(document.activeElement).toBe(box);
        expect(text(el(fixture))).not.toContain('must not be a private address');
        expect(alerts(el(fixture))).toEqual([]);

        // another address takes the message away, and goes
        type(fixture, 'sf-webhook', 'https://crm.sirket.com/hooks/approval');
        expect(el(fixture).querySelector('#sf-webhook-err')).toBeNull();
        type(fixture, 'sf-admin-code', '482913');
        press(fixture, submit(fixture));
        await answer(call('POST', SYSTEMS), added(), CREATED);
        await reload();
      });

      it('says only that the system could not be saved for a 400, and never repeats the server\'s English', async () => {
        const { fixture } = await render();
        fillAdd(fixture);

        press(fixture, submit(fixture));
        await answer(call('POST', SYSTEMS), { detail: 'The code trade-order is reserved for the trading demo', status: 400 }, BAD_REQUEST);
        fixture.detectChanges();

        expect(alerts(el(fixture))).toEqual(['Sistem kaydedilemedi.']);
        expect(text(el(fixture))).not.toContain('reserved for the trading demo');
        expect(submit(fixture).disabled).toBe(false);
      });

      it('says the same for a 409 whose reason it does not know', async () => {
        const { fixture } = await render();
        fillAdd(fixture);

        press(fixture, submit(fixture));
        await answer(call('POST', SYSTEMS), { reason: 'SOMETHING_NEW', detail: 'Something new happened.', status: 409 }, CONFLICT);
        fixture.detectChanges();

        expect(alerts(el(fixture))).toEqual(['Sistem kaydedilemedi.']);
        expect(text(el(fixture))).not.toContain('Something new happened.');
      });

      it('says in its own words what the server turned the add down for, when it is not the code', async () => {
        const { fixture } = await render();
        fillAdd(fixture);

        press(fixture, submit(fixture));
        await answer(call('POST', SYSTEMS), { reason: 'DEMO_DATA', detail: 'Not available with the demo data.', status: 409 }, CONFLICT);
        fixture.detectChanges();

        expect(alerts(el(fixture))).toEqual(['Demo verisi açıkken bu işlem yapılamaz.']);
        expect(text(el(fixture))).not.toContain('Not available with the demo data.');
        expect(messagesIn(el(fixture))).toEqual([]);
      });

      it('says the same when the server cannot be reached, and takes it away at the next try', async () => {
        const { fixture } = await render();
        fillAdd(fixture);
        press(fixture, submit(fixture));
        call('POST', SYSTEMS).error(new ProgressEvent('error'));
        await settle();
        fixture.detectChanges();
        expect(alerts(el(fixture))).toEqual(['Sistem kaydedilemedi.']);

        press(fixture, submit(fixture));

        expect(alerts(el(fixture))).toEqual([]);
        await answer(call('POST', SYSTEMS), added(), CREATED);
        await reload();
      });

      it('loads nothing again, as nothing changed, and tells its owner of nothing', async () => {
        const { fixture, told } = await render();
        fillAdd(fixture);

        press(fixture, submit(fixture));
        await answer(call('POST', SYSTEMS), { reason: 'CODE_TAKEN', status: 409 }, CONFLICT);

        backend.expectNone(r => r.method === 'GET');
        expect(told).toEqual({ added: [], saved: 0, closed: 0 });
      });
    });
  });

  describe('the admin\'s code', () => {
    const codeBox = (fixture: ComponentFixture<unknown>) => field(fixture, 'sf-admin-code');

    it('goes in the header of the connection, and not in the body', async () => {
      const { fixture } = await render();
      fillAdd(fixture, { adminCode: '135 790' });

      press(fixture, submit(fixture));

      const sent = call('POST', SYSTEMS);
      expect(sent.request.headers.get('X-One-Time-Code')).toBe('135790');
      expect(sent.request.body).toEqual({
        name: 'Müşteri sistemi', requestTypeTr: 'Kredi limiti', requestTypeEn: 'Credit limit', code: 'credit-limit', webhookUrl: 'https://crm.sirket.com/hooks/approval'
      });
      await answer(sent, added(), CREATED);
      await reload();
    });

    it('is not asked for to change a system that is there', async () => {
      const { fixture } = await render({ system: crm });

      expect(codeBox(fixture)).toBeNull();
      press(fixture, submit(fixture));
      const sent = call('PUT', `${SYSTEMS}/s-crm`);
      expect(sent.request.headers.get('X-One-Time-Code')).toBeNull();
      await answer(sent, crm);
      await reload();
    });

    it('turns a code that is not six digits back, under the field, and sends nothing', async () => {
      const { fixture } = await render();
      fillAdd(fixture, { adminCode: '4829' });

      press(fixture, submit(fixture));

      backend.expectNone(r => r.method === 'POST');
      expect(messagesIn(el(fixture))).toEqual(['Altı haneli kodu girin.']);
      expect(codeBox(fixture).getAttribute('aria-describedby')).toBe('sf-admin-code-err');
      expect(document.activeElement).toBe(codeBox(fixture));
    });

    it.each([
      ['not accepted', { violation: 'CODE_REFUSED' }, FORBIDDEN, 'Kod kabul edilmedi.', ''],
      ['used before', { violation: 'CODE_USED' }, FORBIDDEN, 'Bu kod kullanıldı. Sıradaki kodu girin.', ''],
      ['turned down while code entry is closed', { violation: 'CODE_LOCKED' }, LOCKED, 'Çok sayıda hatalı kod girildi. Bir süre sonra yeniden deneyin.', '482913']
    ])('keeps the form open for a code that was %s, says so under the field, and puts the cursor there', async (_, body, status, said, left) => {
      const { fixture, told } = await render();
      fillAdd(fixture);

      press(fixture, submit(fixture));
      await answer(call('POST', SYSTEMS), body, status);
      fixture.detectChanges();

      expect(alerts(el(fixture))).toEqual([said]);
      expect(text(el(fixture).querySelector('#sf-admin-code-err'))).toBe(said);
      expect(codeBox(fixture).value).toBe(left);
      expect(codeBox(fixture).getAttribute('aria-invalid')).toBe('true');
      expect(document.activeElement).toBe(codeBox(fixture));
      expect(field(fixture, 'sf-code').value).toBe('credit-limit');
      expect(told).toEqual({ added: [], saved: 0, closed: 0 });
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

  describe('a system that is there', () => {
    it('has what the system has, and tells the code without a box', async () => {
      const { fixture } = await render({ system: crm });

      expect(labelsIn(el(fixture))).toEqual(['Ad', 'Talep türü (Türkçe)', 'Talep türü (İngilizce)', 'Webhook adresi (isteğe bağlı)']);
      expect(field(fixture, 'sf-name').value).toBe('Müşteri sistemi');
      expect(field(fixture, 'sf-type-tr').value).toBe('Kredi limiti');
      expect(field(fixture, 'sf-type-en').value).toBe('Credit limit');
      expect(field(fixture, 'sf-webhook').value).toBe('https://crm.sirket.com/hooks/approval');
      // the code never changes: it is told, and cannot be typed
      expect(field(fixture, 'sf-code')).toBeNull();
      expect(factsIn(el(fixture))).toEqual({ 'Kod': 'credit-limit' });
      expect(document.activeElement).toBe(field(fixture, 'sf-name'));
      expect(text(submit(fixture))).toBe('Kaydet');
    });

    it('puts null for a name that was emptied', async () => {
      const { fixture } = await render({ system: portal });
      type(fixture, 'sf-type-en', '');

      press(fixture, submit(fixture));

      const sent = call('PUT', `${SYSTEMS}/s-portal`);
      expect(sent.request.body).toEqual({ name: 'Portal', requestTypeTr: 'Erişim talebi', requestTypeEn: null, webhookUrl: null });
      await answer(sent, portal);
      await reload();
    });

    it('has an empty field for the name a system lacks', async () => {
      const { fixture } = await render({ system: system({ requestTypeTr: null }) });

      expect(field(fixture, 'sf-type-tr').value).toBe('');
      expect(field(fixture, 'sf-type-en').value).toBe('Credit limit');
    });

    it('has an empty webhook for a system that has none', async () => {
      const { fixture } = await render({ system: portal });

      expect(field(fixture, 'sf-webhook').value).toBe('');
    });

    it('puts what was changed, without the code, and tells its owner that it was saved', async () => {
      const { fixture, told } = await render({ system: crm });
      type(fixture, 'sf-name', 'Müşteri portalı');
      type(fixture, 'sf-type-tr', 'Limit artışı');
      type(fixture, 'sf-type-en', 'Limit increase');
      type(fixture, 'sf-webhook', 'https://crm.sirket.com/hooks/v2');

      press(fixture, submit(fixture));
      const sent = call('PUT', `${SYSTEMS}/s-crm`);
      expect(sent.request.body).toEqual({ name: 'Müşteri portalı', requestTypeTr: 'Limit artışı', requestTypeEn: 'Limit increase', webhookUrl: 'https://crm.sirket.com/hooks/v2' });
      expect(Object.keys(sent.request.body as object)).not.toContain('code');
      await answer(sent, { ...crm, name: 'Müşteri portalı' });
      await reload();

      expect(told).toEqual({ added: [], saved: 1, closed: 0 });
    });

    it('takes the webhook away when it is emptied: it puts null', async () => {
      const { fixture } = await render({ system: crm });
      type(fixture, 'sf-webhook', '');

      press(fixture, submit(fixture));

      const sent = call('PUT', `${SYSTEMS}/s-crm`);
      expect(sent.request.body).toEqual({ name: 'Müşteri sistemi', requestTypeTr: 'Kredi limiti', requestTypeEn: 'Credit limit', webhookUrl: null });
      await answer(sent, { ...crm, webhookUrl: null });
      await reload();
    });

    it('puts a system without a webhook as it is, with null for one', async () => {
      const { fixture } = await render({ system: portal });

      press(fixture, submit(fixture));

      const sent = call('PUT', `${SYSTEMS}/s-portal`);
      expect(sent.request.body).toEqual({ name: 'Portal', requestTypeTr: 'Erişim talebi', requestTypeEn: 'Access request', webhookUrl: null });
      await answer(sent, portal);
      await reload();
    });

    it('checks what is typed as it does for a new system', async () => {
      const { fixture } = await render({ system: crm });
      type(fixture, 'sf-name', '');
      type(fixture, 'sf-webhook', 'crm.sirket.com');

      press(fixture, submit(fixture));

      backend.expectNone(r => r.method === 'PUT');
      expect(messagesIn(el(fixture))).toEqual([
        'Ad girin (en fazla 60 karakter).',
        'http ya da https ile başlayan geçerli bir adres girin (ör. https://sistem.sirket.com/webhook).'
      ]);
      expect(document.activeElement).toBe(field(fixture, 'sf-name'));
    });

    it('says in its own words what the server turned it down for', async () => {
      const { fixture, told } = await render({ system: crm });

      press(fixture, submit(fixture));
      await answer(call('PUT', `${SYSTEMS}/s-crm`), { reason: 'DEMO_DATA', detail: 'Not available with the demo data.', status: 409 }, CONFLICT);
      fixture.detectChanges();

      expect(alerts(el(fixture))).toEqual(['Demo verisi açıkken bu işlem yapılamaz.']);
      expect(text(el(fixture))).not.toContain('Not available with the demo data.');
      expect(el(fixture).querySelector('form')).not.toBeNull();
      expect(told.saved).toBe(0);
    });

    it('says at the webhook that a private address is not taken, when a change gives one', async () => {
      const { fixture, told } = await render({ system: crm });
      type(fixture, 'sf-webhook', 'http://127.0.0.1:9000/hook');

      press(fixture, submit(fixture));
      await answer(call('PUT', `${SYSTEMS}/s-crm`), { reason: 'WEBHOOK_PRIVATE', status: 400 }, BAD_REQUEST);
      fixture.detectChanges();

      expect(text(el(fixture).querySelector('#sf-webhook-err'))).toBe('Webhook adresi yerel ya da özel ağ adresi olamaz.');
      expect(document.activeElement).toBe(field(fixture, 'sf-webhook'));
      expect(alerts(el(fixture))).toEqual([]);
      expect(told.saved).toBe(0);
    });

    it('says only that the system could not be saved for a 400', async () => {
      const { fixture } = await render({ system: crm });

      press(fixture, submit(fixture));
      await answer(call('PUT', `${SYSTEMS}/s-crm`), { detail: 'The webhook address must be an absolute http or https address with a host', status: 400 }, BAD_REQUEST);
      fixture.detectChanges();

      expect(alerts(el(fixture))).toEqual(['Sistem kaydedilemedi.']);
      expect(text(el(fixture))).not.toContain('must be an absolute');
    });

    it('says the same when the server fails', async () => {
      const { fixture } = await render({ system: crm });

      press(fixture, submit(fixture));
      await answer(call('PUT', `${SYSTEMS}/s-crm`), null, FAILED);
      fixture.detectChanges();

      expect(alerts(el(fixture))).toEqual(['Sistem kaydedilemedi.']);
    });
  });

  describe('in English', () => {
    beforeEach(() => localStorage.setItem('mlas.lang', 'en'));

    it('speaks it in the labels, in what it checks and in what it says of a refusal', async () => {
      const { fixture } = await render();
      expect(labelsIn(el(fixture))).toEqual(['Name', 'Request type (Turkish)', 'Request type (English)', 'Code', 'Webhook URL (optional)', 'One-time code']);
      expect(text(submit(fixture))).toBe('Connect');
      expect(text(buttonIn(el(fixture), 'Back'))).toBe('Back');

      press(fixture, submit(fixture));
      expect(messagesIn(el(fixture))).toEqual([
        'Enter a name (at most 60 characters).',
        'Enter the request type in Turkish, in English or both (at most 60 characters each).',
        'Use 2 to 40 characters, starting with a letter: lower-case letters, digits, hyphens (for example price-change).',
        'Enter the six-digit code.'
      ]);

      fillAdd(fixture, { code: 'trade-order', webhook: 'nope' });
      press(fixture, submit(fixture));
      expect(messagesIn(el(fixture))).toEqual([
        'This code is reserved.',
        'Enter an address that starts with http or https (for example https://system.company.com/webhook).'
      ]);

      fillAdd(fixture);
      press(fixture, submit(fixture));
      await answer(call('POST', SYSTEMS), { reason: 'CODE_TAKEN', detail: 'Bu kod kullanılıyor.', status: 409 }, CONFLICT);
      fixture.detectChanges();
      expect(text(el(fixture).querySelector('#sf-code-err'))).toBe('This code is taken.');

      fillAdd(fixture, { code: 'credit-limit-2', webhook: 'http://localhost:8080/hook' });
      press(fixture, submit(fixture));
      await answer(call('POST', SYSTEMS), { reason: 'WEBHOOK_PRIVATE', status: 400 }, BAD_REQUEST);
      fixture.detectChanges();
      expect(text(el(fixture).querySelector('#sf-webhook-err'))).toBe('The webhook address cannot be a local or private network address.');
    });

    it('speaks it when a save fails for no reason it knows, and for a person who is there', async () => {
      const { fixture } = await render({ system: crm });
      expect(text(submit(fixture))).toBe('Save');
      expect(factsIn(el(fixture))).toEqual({ 'Code': 'credit-limit' });

      press(fixture, submit(fixture));
      await answer(call('PUT', `${SYSTEMS}/s-crm`), null, FAILED);
      fixture.detectChanges();

      expect(alerts(el(fixture))).toEqual(['The system could not be saved.']);
    });
  });
});
