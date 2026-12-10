import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Observable } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { PolicyChange } from '../api/models';
import { Api } from './api.service';

describe('Api', () => {
  let api: Api;
  let backend: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    api = TestBed.inject(Api);
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    backend.verify();
    TestBed.resetTestingModule();
  });

  /** Makes the call and says what the server was sent: the body, null for none. */
  function sent(call: Observable<unknown>, method: string, url: string): unknown {
    return made(call, method, url).body;
  }

  /** Makes the call and says which of the admin's codes went with it, in its header: null for none. */
  function codeSent(call: Observable<unknown>, method: string, url: string): string | null {
    return made(call, method, url).headers.get('X-One-Time-Code');
  }

  function made(call: Observable<unknown>, method: string, url: string) {
    call.subscribe();
    const request = backend.expectOne({ method, url });
    request.flush(null);
    return request.request;
  }

  describe('decisions', () => {
    it('approves with a reason and a code', () => {
      expect(sent(api.decide('a1', 'approve', '  Uygun  ', '482913'), 'POST', '/api/approvals/a1/approve'))
        .toEqual({ reason: 'Uygun', code: '482913' });
    });

    it('approves with a code alone', () => {
      expect(sent(api.decide('a1', 'approve', '', '482913'), 'POST', '/api/approvals/a1/approve')).toEqual({ code: '482913' });
    });

    it('sends nothing with a decision that has neither a reason nor a code', () => {
      expect(sent(api.decide('a1', 'approve', ' '), 'POST', '/api/approvals/a1/approve')).toBeNull();
      expect(sent(api.decide('a1', 'reject', ''), 'POST', '/api/approvals/a1/reject')).toBeNull();
    });

    it('rejects with a reason', () => {
      expect(sent(api.decide('a1', 'reject', 'Limit aşıldı'), 'POST', '/api/approvals/a1/reject')).toEqual({ reason: 'Limit aşıldı' });
    });

    it('bypasses with a reason and a code', () => {
      expect(sent(api.bypass('a1', 'Seviye 5 onaycısı izinde', '482913'), 'POST', '/api/approvals/a1/bypass'))
        .toEqual({ reason: 'Seviye 5 onaycısı izinde', code: '482913' });
    });
  });

  describe('the first login', () => {
    it('chooses a password', () => {
      expect(sent(api.changePassword('tek-seferlik', 'yeni-sifrem-2026'), 'POST', '/api/auth/password'))
        .toEqual({ current: 'tek-seferlik', password: 'yeni-sifrem-2026' });
    });

    it('starts linking a phone', () => {
      expect(sent(api.codeSetup(), 'POST', '/api/auth/code/setup')).toBeNull();
    });

    it('finishes linking a phone with a code', () => {
      expect(sent(api.confirmCode('482913'), 'POST', '/api/auth/code/confirm')).toEqual({ code: '482913' });
    });
  });

  describe('configuration and the demo code', () => {
    it('asks how the installation runs', () => {
      expect(sent(api.config(), 'GET', '/api/config')).toBeNull();
    });

    it('asks for the code to use now', () => {
      expect(sent(api.demoCode(), 'GET', '/api/auth/code/demo')).toBeNull();
    });

    it('asks for the demo people', () => {
      expect(sent(api.demoPeople(), 'GET', '/api/demo/users')).toBeNull();
    });
  });

  describe('users', () => {
    const person = { displayName: 'Ece Kara', email: 'ece@example.com', phoneNumber: '+905551234567' };

    it('lists them', () => {
      expect(sent(api.adminUsers(), 'GET', '/api/admin/users')).toBeNull();
    });

    it('adds one', () => {
      const user = { ...person, username: 'ece', role: 'APPROVER' as const, approvalLevel: 3 };

      expect(sent(api.addUser(user, '482913'), 'POST', '/api/admin/users')).toEqual(user);
    });

    it('adds an approver or an admin with the admin\'s code in the header, and anyone else without one', () => {
      const approver = { ...person, username: 'ece', role: 'APPROVER' as const, approvalLevel: 3 };
      const trader = { ...person, username: 'ece', role: 'TRADER' as const };

      expect(codeSent(api.addUser(approver, '482913'), 'POST', '/api/admin/users')).toBe('482913');
      expect(codeSent(api.addUser(trader), 'POST', '/api/admin/users')).toBeNull();
    });

    it('changes one', () => {
      expect(sent(api.changeUser('u1', { ...person, approvalLevel: 4 }), 'PUT', '/api/admin/users/u1'))
        .toEqual({ ...person, approvalLevel: 4 });
    });

    it('closes and reopens one', () => {
      expect(sent(api.closeUser('u1'), 'POST', '/api/admin/users/u1/close')).toBeNull();
      expect(sent(api.reopenUser('u1'), 'POST', '/api/admin/users/u1/reopen')).toBeNull();
    });

    it('reopens an approver or an admin with the admin\'s code in the header, and anyone else without one', () => {
      expect(codeSent(api.reopenUser('u1', '482913'), 'POST', '/api/admin/users/u1/reopen')).toBe('482913');
      expect(codeSent(api.reopenUser('u1'), 'POST', '/api/admin/users/u1/reopen')).toBeNull();
      expect(codeSent(api.closeUser('u1'), 'POST', '/api/admin/users/u1/close')).toBeNull();
    });

    it('gives one a new password or takes their phone away, with the admin\'s code in the header', () => {
      expect(sent(api.resetPassword('u1', '482913'), 'POST', '/api/admin/users/u1/reset-password')).toBeNull();
      expect(sent(api.resetCode('u1', '482913'), 'POST', '/api/admin/users/u1/reset-code')).toBeNull();
      expect(codeSent(api.resetPassword('u1', '482913'), 'POST', '/api/admin/users/u1/reset-password')).toBe('482913');
      expect(codeSent(api.resetCode('u1', '135790'), 'POST', '/api/admin/users/u1/reset-code')).toBe('135790');
    });

    it('sends no code with a change', () => {
      expect(codeSent(api.changeUser('u1', person), 'PUT', '/api/admin/users/u1')).toBeNull();
    });
  });

  describe('connected systems', () => {
    it('lists them', () => {
      expect(sent(api.adminSystems(), 'GET', '/api/admin/systems')).toBeNull();
    });

    it('connects one, with the webhook address if it has one', () => {
      const system = { name: 'Online mağaza', requestTypeTr: 'Fiyat değişikliği', requestTypeEn: 'Price change', code: 'price-change' };

      expect(sent(api.addSystem({ ...system, webhookUrl: 'https://shop.example.com/hook' }, '482913'), 'POST', '/api/admin/systems'))
        .toEqual({ ...system, webhookUrl: 'https://shop.example.com/hook' });
    });

    it('connects one with the admin\'s code in the header', () => {
      const system = { name: 'Online mağaza', requestTypeTr: 'Fiyat değişikliği', requestTypeEn: 'Price change', code: 'price-change' };

      expect(codeSent(api.addSystem(system, '482913'), 'POST', '/api/admin/systems')).toBe('482913');
    });

    it('sends null, never an empty text, for a webhook address left blank', () => {
      const system = { name: 'Online mağaza', requestTypeTr: 'Fiyat değişikliği', requestTypeEn: 'Price change', code: 'price-change' };

      expect(sent(api.addSystem({ ...system, webhookUrl: '  ' }, '482913'), 'POST', '/api/admin/systems')).toEqual({ ...system, webhookUrl: null });
      expect(sent(api.addSystem(system, '482913'), 'POST', '/api/admin/systems')).toEqual({ ...system, webhookUrl: null });
    });

    it('changes one, and a webhook address left blank takes the webhook away', () => {
      const change = { name: 'Online mağaza', requestTypeTr: 'Fiyat değişikliği', requestTypeEn: 'Price change' };

      expect(sent(api.changeSystem('s1', { ...change, webhookUrl: 'https://shop.example.com/hook' }), 'PUT', '/api/admin/systems/s1'))
        .toEqual({ ...change, webhookUrl: 'https://shop.example.com/hook' });
      expect(sent(api.changeSystem('s1', { ...change, webhookUrl: '' }), 'PUT', '/api/admin/systems/s1'))
        .toEqual({ ...change, webhookUrl: null });
    });

    it('gives one a new key, closes it and opens it again', () => {
      expect(sent(api.renewKey('s1', '482913'), 'POST', '/api/admin/systems/s1/renew-key')).toBeNull();
      expect(sent(api.closeSystem('s1'), 'POST', '/api/admin/systems/s1/close')).toBeNull();
      expect(sent(api.reopenSystem('s1', '482913'), 'POST', '/api/admin/systems/s1/reopen')).toBeNull();
    });

    it('gives one a new key and opens it again with the admin\'s code in the header, and closes it without one', () => {
      expect(codeSent(api.renewKey('s1', '482913'), 'POST', '/api/admin/systems/s1/renew-key')).toBe('482913');
      expect(codeSent(api.closeSystem('s1'), 'POST', '/api/admin/systems/s1/close')).toBeNull();
      expect(codeSent(api.reopenSystem('s1', '135790'), 'POST', '/api/admin/systems/s1/reopen')).toBe('135790');
    });
  });

  describe('level rules', () => {
    it('gives a level its rule', () => {
      const rule: PolicyChange = { quorum: { type: 'COUNT', approvals: 3 }, timeoutSeconds: 1200, otpRequired: true, smsEnabled: false };

      expect(sent(api.changePolicy(3, rule, '482913'), 'PUT', '/api/admin/policies/3')).toEqual(rule);
    });

    it('gives it with the admin\'s code in the header', () => {
      const rule: PolicyChange = { quorum: { type: 'MAJORITY' }, timeoutSeconds: 600, otpRequired: true, smsEnabled: true };

      expect(codeSent(api.changePolicy(5, rule, '482913'), 'PUT', '/api/admin/policies/5')).toBe('482913');
    });
  });

  describe('the test mailbox and phone', () => {
    it('asks for the messages of a box in a language and a time zone', () => {
      api.inbox('email', 'tr', 'Europe/Istanbul').subscribe();

      const request = backend.expectOne(r => r.method === 'GET' && r.url === '/api/inbox/email');
      expect(request.request.params.get('lang')).toBe('tr');
      expect(request.request.params.get('zone')).toBe('Europe/Istanbul');
      request.flush([]);
    });

    it('asks for the SMS box in the same way', () => {
      api.inbox('sms', 'en', 'UTC').subscribe();

      const request = backend.expectOne(r => r.method === 'GET' && r.url === '/api/inbox/sms');
      expect(request.request.params.get('lang')).toBe('en');
      expect(request.request.params.get('zone')).toBe('UTC');
      request.flush([]);
    });

    it('asks how many messages are not read', () => {
      expect(sent(api.unread(), 'GET', '/api/inbox/unread')).toBeNull();
    });

    it('marks an e-mail as read by its id', () => {
      expect(sent(api.readEmail('m1'), 'POST', '/api/inbox/email/m1/read')).toBeNull();
    });

    it('marks every SMS as read', () => {
      expect(sent(api.readSms(), 'POST', '/api/inbox/sms/read')).toBeNull();
    });
  });
});
