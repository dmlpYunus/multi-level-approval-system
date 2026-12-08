import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { AuditChange } from '../../api/models';
import { I18n } from '../../core/i18n/i18n.service';
import { AdminAction, adminActionText, changesText, isAdminChange, targetText } from './audit-changes';

/** What an admin's change says on the audit trail, in the language of the screen: the action, what it was about, and the values before and after. */
describe('audit-changes', () => {
  let i18n: I18n;

  beforeEach(() => {
    localStorage.setItem('mlas.lang', 'tr');
    i18n = TestBed.inject(I18n);
  });

  afterEach(() => TestBed.resetTestingModule());

  const english = () => i18n.setLang('en');
  const change = (field: string, before: string | null, after: string | null): AuditChange => ({ field, before, after });
  const said = (action: string, ...changes: AuditChange[]) => changesText(i18n, { action, changes });

  describe('the action', () => {
    const NAMES: [AdminAction, string, string][] = [
      ['USER_ADDED', 'Kullanıcı eklendi', 'User added'],
      ['USER_CHANGED', 'Kullanıcı değiştirildi', 'User changed'],
      ['USER_CLOSED', 'Kullanıcı kapatıldı', 'User closed'],
      ['USER_REOPENED', 'Kullanıcı yeniden açıldı', 'User reopened'],
      ['PASSWORD_RESET', 'Şifre sıfırlandı', 'Password reset'],
      ['CODE_RESET', 'Kod sıfırlandı', 'Code reset'],
      ['ADMIN_CREATED', 'Yönetici oluşturuldu', 'Admin created'],
      ['ADMIN_RECOVERED', 'Yönetici kurtarıldı', 'Admin recovered'],
      ['PASSWORD_CHANGED', 'Şifre değiştirildi', 'Password changed'],
      ['CODE_LINKED', 'Telefon bağlandı', 'Phone linked'],
      ['CODE_LOCKED', 'Kod girişi kilitlendi', 'Code entry locked'],
      ['RULE_CHANGED', 'Kural değiştirildi', 'Rule changed'],
      ['SYSTEM_ADDED', 'Sistem bağlandı', 'System connected'],
      ['SYSTEM_CHANGED', 'Sistem değiştirildi', 'System changed'],
      ['SYSTEM_KEY_RENEWED', 'Anahtar yenilendi', 'Key renewed'],
      ['SYSTEM_CLOSED', 'Sistem kapatıldı', 'System closed'],
      ['SYSTEM_REOPENED', 'Sistem yeniden açıldı', 'System reopened']
    ];

    it('is named for each of the seventeen things an admin or an account does', () => {
      expect(NAMES).toHaveLength(17);
      for (const [action, turkish] of NAMES) expect(adminActionText(i18n, action), action).toBe(turkish);
    });

    it('is named in English as well', () => {
      english();

      for (const [action, , english] of NAMES) expect(adminActionText(i18n, action), action).toBe(english);
    });

    it('is given as it was recorded when this screen has no words for it, whatever the name', () => {
      expect(adminActionText(i18n, 'SOMETHING_NEW')).toBe('SOMETHING_NEW');
      expect(adminActionText(i18n, 'toString')).toBe('toString');
      expect(adminActionText(i18n, 'constructor')).toBe('constructor');
    });

    it('is told from a step of a request by concerning no request, whatever its action, so that an action this screen does not know yet is still no request', () => {
      expect(isAdminChange({ requestId: null })).toBe(true);
      expect(isAdminChange({ requestId: 'e602aa4b-a9f1-42cb-ad8e-c1bfda84fb0b' })).toBe(false);
    });
  });

  describe('what it was about', () => {
    const about = (type: string, id: string, title: string | null) => targetText(i18n, { subject: { type, id }, title });

    it('is a user or a system by its name, as label: value', () => {
      expect(about('user', 'u-ayse', 'Ayşe Şahin')).toBe('Kullanıcı: Ayşe Şahin');
      expect(about('system', 's-shop', 'Online mağaza')).toBe('Sistem: Online mağaza');
    });

    it('is a level by its number, and not by the name it is recorded with, which is English', () => {
      expect(about('level', '4', 'High')).toBe('Seviye 4');
      expect(about('level', '3', null)).toBe('Seviye 3');
    });

    it('is the id when the name was not recorded', () => {
      expect(about('user', 'u-ayse', null)).toBe('Kullanıcı: u-ayse');
      expect(about('system', 's-shop', null)).toBe('Sistem: s-shop');
    });

    it('is as recorded for a kind of subject this screen has no words for', () => {
      expect(about('galaxy', 'g1', 'Andromeda')).toBe('galaxy: Andromeda');
      expect(about('galaxy', 'g1', null)).toBe('galaxy: g1');
      expect(about('toString', 'x', 'y')).toBe('toString: y');
    });

    it('is in English as well', () => {
      english();

      expect(about('user', 'u-ayse', 'Ayşe Şahin')).toBe('User: Ayşe Şahin');
      expect(about('system', 's-shop', 'Online mağaza')).toBe('System: Online mağaza');
      expect(about('level', '4', 'High')).toBe('Level 4');
    });

    it('keeps the name of a person as it was typed, even when it looks like a placeholder', () => {
      expect(about('user', 'u1', '{name} {level}')).toBe('Kullanıcı: {name} {level}');
    });
  });

  describe('the changes', () => {
    it('are label: before → after, in the order given and joined with a semicolon', () => {
      expect(said('RULE_CHANGED', change('quorum', 'COUNT 2', 'COUNT 3'), change('timeoutSeconds', '900', '1200')))
        .toBe('Kural: 2 onay → 3 onay; Süre: 15 dk → 20 dk');
    });

    it('say nothing when there are none', () => {
      expect(said('USER_CLOSED')).toBe('');
      expect(changesText(i18n, { action: 'SUBMITTED', changes: null })).toBe('');
    });

    it('name each field the way the column of the same name does, and the rule its own way', () => {
      const labels = (action: string, ...fields: string[]) => said(action, ...fields.map(field => change(field, 'a', 'b'))).split('; ').map(part => part.split(':')[0]);

      expect(labels('USER_CHANGED', 'displayName', 'username', 'email', 'phoneNumber', 'role', 'approvalLevel'))
        .toEqual(['Ad', 'Kullanıcı adı', 'E-posta', 'Telefon', 'Rol', 'Seviye']);
      expect(labels('SYSTEM_CHANGED', 'name', 'requestType', 'code', 'webhookUrl')).toEqual(['Ad', 'Talep türü', 'Kod', 'Webhook']);
      expect(labels('RULE_CHANGED', 'quorum', 'timeoutSeconds', 'otpRequired', 'smsEnabled')).toEqual(['Kural', 'Süre', 'Kod', 'SMS']);
    });

    it('name the request type of each language, and the one recorded before there were two', () => {
      const labels = (...fields: string[]) => said('SYSTEM_CHANGED', ...fields.map(field => change(field, 'a', 'b'))).split('; ').map(part => part.split(':')[0]);

      expect(labels('requestType', 'requestTypeTr', 'requestTypeEn')).toEqual(['Talep türü', 'Talep türü (Türkçe)', 'Talep türü (İngilizce)']);
      english();
      expect(labels('requestType', 'requestTypeTr', 'requestTypeEn')).toEqual(['Request type', 'Request type (Turkish)', 'Request type (English)']);
    });

    it('name each field in English as well', () => {
      english();
      const labels = (action: string, ...fields: string[]) => said(action, ...fields.map(field => change(field, 'a', 'b'))).split('; ').map(part => part.split(':')[0]);

      expect(labels('USER_CHANGED', 'displayName', 'username', 'email', 'phoneNumber', 'role', 'approvalLevel'))
        .toEqual(['Name', 'Username', 'Email', 'Phone', 'Role', 'Level']);
      expect(labels('SYSTEM_CHANGED', 'name', 'requestType', 'code', 'webhookUrl')).toEqual(['Name', 'Request type', 'Code', 'Webhook']);
      expect(labels('RULE_CHANGED', 'quorum', 'timeoutSeconds', 'otpRequired', 'smsEnabled')).toEqual(['Rule', 'Time limit', 'Code', 'SMS']);
    });

    it('show the text a person typed as it was typed', () => {
      expect(said('USER_CHANGED', change('displayName', 'Ayşe Şahin', 'Ayşe Şahin Kaya'), change('email', 'a@x.com', 'b@x.com'), change('phoneNumber', '+905551234567', '+905559876543')))
        .toBe('Ad: Ayşe Şahin → Ayşe Şahin Kaya; E-posta: a@x.com → b@x.com; Telefon: +905551234567 → +905559876543');
      expect(said('SYSTEM_CHANGED', change('webhookUrl', 'https://a.example/hook', 'https://b.example/hook'))).toBe('Webhook: https://a.example/hook → https://b.example/hook');
    });

    describe('word each value of the rule', () => {
      const quorum = (before: string | null, after: string | null) => said('RULE_CHANGED', change('quorum', before, after));

      it('as a number of approvals, a majority or all, and the automatic rule as the rest of the app words it', () => {
        expect(quorum('COUNT 3', 'COUNT 12')).toBe('Kural: 3 onay → 12 onay');
        expect(quorum('COUNT 1', 'MAJORITY')).toBe('Kural: 1 onay → Çoğunluk');
        expect(quorum('ALL', 'AUTO')).toBe('Kural: Hepsi → Onay gerekmez');
      });

      it('in English, with the singular where there is one approval', () => {
        english();

        expect(quorum('COUNT 1', 'COUNT 3')).toBe('Rule: 1 approval → 3 approvals');
        expect(quorum('MAJORITY', 'ALL')).toBe('Rule: Majority → All');
      });

      it('as recorded when it is none of these', () => {
        expect(quorum('SOME', 'COUNT x')).toBe('Kural: SOME → COUNT x');
        expect(quorum('COUNT 2 3', 'count 2')).toBe('Kural: COUNT 2 3 → count 2');
      });

      it('and the time limit in minutes, which the screens give it in', () => {
        const seconds = (before: string, after: string) => said('RULE_CHANGED', change('timeoutSeconds', before, after));

        expect(seconds('60', '86400')).toBe('Süre: 1 dk → 1440 dk');
        expect(seconds('1800', '3600')).toBe('Süre: 30 dk → 60 dk');
        english();
        expect(seconds('900', '1200')).toBe('Time limit: 15 min → 20 min');
      });

      it('and the time limit as recorded when it is no whole number of minutes, which only a call to the server can set', () => {
        const seconds = (before: string, after: string) => said('RULE_CHANGED', change('timeoutSeconds', before, after));

        expect(seconds('1800', '90')).toBe('Süre: 30 dk → 90');
        expect(seconds('soon', '1e3')).toBe('Süre: soon → 1e3');
      });

      it('and the code and the SMS as Evet or Hayır', () => {
        expect(said('RULE_CHANGED', change('otpRequired', 'false', 'true'), change('smsEnabled', 'true', 'false'))).toBe('Kod: Hayır → Evet; SMS: Evet → Hayır');
        english();
        expect(said('RULE_CHANGED', change('otpRequired', 'false', 'true'), change('smsEnabled', 'true', 'false'))).toBe('Code: No → Yes; SMS: Yes → No');
      });

      it('and a yes or a no that is neither as recorded', () => {
        expect(said('RULE_CHANGED', change('otpRequired', 'maybe', 'TRUE'))).toBe('Kod: maybe → TRUE');
      });
    });

    it('word a role as the rest of the app does, and any other as recorded', () => {
      const role = (...values: string[]) => values.map(value => said('USER_ADDED', change('role', null, value)));

      expect(role('TRADER', 'REQUESTER', 'APPROVER', 'ADMIN')).toEqual(['Rol: Yatırımcı', 'Rol: Talep sahibi', 'Rol: Onaycı', 'Rol: Yönetici']);
      expect(role('AUDITOR', 'toString')).toEqual(['Rol: AUDITOR', 'Rol: toString']);
      english();
      expect(role('APPROVER', 'ADMIN')).toEqual(['Role: Approver', 'Role: Admin']);
    });

    it('show a level as the number it was recorded with', () => {
      expect(said('USER_CHANGED', change('approvalLevel', '3', '4'))).toBe('Seviye: 3 → 4');
      expect(said('USER_CHANGED', change('approvalLevel', '3', null))).toBe('Seviye: 3 → –');
    });

    it('show a missing value as a dash, before or after', () => {
      expect(said('SYSTEM_CHANGED', change('webhookUrl', null, 'https://a.example/hook'))).toBe('Webhook: – → https://a.example/hook');
      expect(said('SYSTEM_CHANGED', change('webhookUrl', 'https://a.example/hook', null))).toBe('Webhook: https://a.example/hook → –');
      expect(said('RULE_CHANGED', change('quorum', null, null))).toBe('Kural: – → –');
    });

    describe('of what was added', () => {
      it('are the values it began with as label: value, with no arrow from nothing', () => {
        expect(said('USER_ADDED', change('displayName', null, 'Ayşe Şahin'), change('role', null, 'APPROVER'), change('approvalLevel', null, '3')))
          .toBe('Ad: Ayşe Şahin; Rol: Onaycı; Seviye: 3');
        expect(said('SYSTEM_ADDED', change('name', null, 'Online mağaza'), change('requestType', null, 'Fiyat değişikliği'), change('code', null, 'price-change'), change('webhookUrl', null, 'https://a.example/hook')))
          .toBe('Ad: Online mağaza; Talep türü: Fiyat değişikliği; Kod: price-change; Webhook: https://a.example/hook');
      });

      it('keep the arrow for a value that has a before, whatever the action', () => {
        expect(said('USER_ADDED', change('role', 'TRADER', 'APPROVER'))).toBe('Rol: Yatırımcı → Onaycı');
      });

      it('are the only ones to leave it out: a change that adds a value to what is there keeps the arrow from the dash', () => {
        expect(said('USER_CHANGED', change('approvalLevel', null, '4'))).toBe('Seviye: – → 4');
        expect(said('SYSTEM_CHANGED', change('webhookUrl', null, 'https://a.example/hook'))).toBe('Webhook: – → https://a.example/hook');
      });
    });

    describe('that this screen has no words for', () => {
      it('show the field and the values as recorded', () => {
        expect(said('RULE_CHANGED', change('brightness', '3', '4'))).toBe('brightness: 3 → 4');
        expect(said('RULE_CHANGED', change('brightness', null, null))).toBe('brightness: – → –');
        expect(said('USER_ADDED', change('brightness', null, '4'))).toBe('brightness: 4');
      });

      it('do not take a field for a property of the dictionary, or of any object', () => {
        expect(said('RULE_CHANGED', change('constructor', 'a', 'b'), change('toString', 'a', 'b'), change('__proto__', 'a', 'b')))
          .toBe('constructor: a → b; toString: a → b; __proto__: a → b');
      });
    });
  });
});
