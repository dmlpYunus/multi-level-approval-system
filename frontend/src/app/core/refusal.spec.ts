import { HttpErrorResponse } from '@angular/common/http';
import { describe, expect, it } from 'vitest';

import { en } from './i18n/en';
import { tr } from './i18n/tr';
import { REFUSAL_TEXT, reasonOf, refusalText } from './refusal';

const failed = (status: number, body?: unknown) => new HttpErrorResponse({ status, statusText: 'x', error: body });

describe('reasonOf', () => {
  it('reads the reason a problem names', () => {
    expect(reasonOf(failed(409, { reason: 'USERNAME_TAKEN', detail: 'This username is taken.' }))).toBe('USERNAME_TAKEN');
    expect(reasonOf(failed(409, { reason: 'LAST_ADMIN' }))).toBe('LAST_ADMIN');
    expect(reasonOf(failed(409, { reason: 'DEMO_DATA' }))).toBe('DEMO_DATA');
    expect(reasonOf(failed(409, { reason: 'CODE_TAKEN', detail: 'A system with this code exists.' }))).toBe('CODE_TAKEN');
    // a 400 that names a reason: a private webhook address
    expect(reasonOf(failed(400, { reason: 'WEBHOOK_PRIVATE', detail: 'The webhook address must not be a private address' }))).toBe('WEBHOOK_PRIVATE');
  });

  it('reads the reasons of the first login that a screen words', () => {
    expect(reasonOf(failed(403, { reason: 'WRONG_PASSWORD', detail: 'The current password is wrong.' }))).toBe('WRONG_PASSWORD');
    expect(reasonOf(failed(409, { reason: 'CODE_LINKED' }))).toBe('CODE_LINKED');
    expect(reasonOf(failed(409, { reason: 'CODE_NOT_FOR_ROLE' }))).toBe('CODE_NOT_FOR_ROLE');
    expect(reasonOf(failed(409, { reason: 'CODE_SETUP_RACE' }))).toBe('CODE_SETUP_RACE');
  });

  it('reads none from the reasons that are worded elsewhere or never shown: a code the field words, a session that ends', () => {
    // code-problem.ts words CODE_REFUSED, CODE_USED and CODE_LOCKED beside the code field; a 401 (NO_ACCOUNT) ends the session, and the login page says so
    expect(reasonOf(failed(403, { reason: 'CODE_REFUSED' }))).toBeNull();
    expect(reasonOf(failed(403, { reason: 'CODE_USED' }))).toBeNull();
    expect(reasonOf(failed(429, { reason: 'CODE_LOCKED' }))).toBeNull();
    expect(reasonOf(failed(401, { reason: 'NO_ACCOUNT' }))).toBeNull();
  });

  it('reads none from a 400 that names no reason, whatever its detail says', () => {
    expect(reasonOf(failed(400, { detail: 'An approver needs a level from 1 to 5.' }))).toBeNull();
  });

  it('reads none from a reason the app has no text for', () => {
    expect(reasonOf(failed(409, { reason: 'SOMETHING_NEW' }))).toBeNull();
    expect(reasonOf(failed(409, { reason: 'toString' }))).toBeNull();
    expect(reasonOf(failed(409, { reason: 7 }))).toBeNull();
  });

  it('reads none from an answer that is no problem', () => {
    for (const body of ['Conflict', null, undefined, 3, ['USERNAME_TAKEN']]) {
      expect(reasonOf(failed(409, body)), String(body)).toBeNull();
    }
    expect(reasonOf(failed(0))).toBeNull();
  });

  it('reads none from what is not a failed call', () => {
    for (const thrown of [new Error('USERNAME_TAKEN'), 'USERNAME_TAKEN', { error: { reason: 'USERNAME_TAKEN' } }, null, undefined]) {
      expect(reasonOf(thrown)).toBeNull();
    }
  });
});

describe('refusalText', () => {
  it('gives the text of the reason a refusal names', () => {
    expect(refusalText(failed(409, { reason: 'OWN_ACCOUNT' }), 'users.actionFailed')).toBe('refusal.OWN_ACCOUNT');
  });

  it('gives the general text for a 400, for a reason it does not know, and for any other failure', () => {
    expect(refusalText(failed(400, { detail: 'English' }), 'users.saveFailed')).toBe('users.saveFailed');
    expect(refusalText(failed(409, { reason: 'SOMETHING_NEW', detail: 'English' }), 'users.saveFailed')).toBe('users.saveFailed');
    expect(refusalText(failed(500), 'users.saveFailed')).toBe('users.saveFailed');
    expect(refusalText(new Error('x'), 'users.saveFailed')).toBe('users.saveFailed');
  });
});

/**
 * The names are kept in step with the server's by hand: the other half is `RefusalReasonsTest` in the backend, which pins
 * every reason that the server can send. A new reason needs both of them, and its text here, in `tr.ts` and in `en.ts`
 * (the `refusal.*` keys); neither test fails for what only the other one pins. Four reasons of the first login are in the
 * backend's list and not in this one, for what each is: CODE_REFUSED, CODE_USED and CODE_LOCKED are worded by
 * `code-problem.ts`, beside the field that holds the code, and NO_ACCOUNT is a 401, which ends the session before any screen
 * could word it.
 */
describe('REFUSAL_TEXT', () => {
  it('words every reason in the app\'s own voice, in both languages, and never as an apology', () => {
    expect(Object.keys(REFUSAL_TEXT).sort()).toEqual([
      'CODE_LINKED', 'CODE_NOT_FOR_ROLE', 'CODE_SETUP_RACE', 'CODE_TAKEN', 'DEMO_DATA', 'LAST_ADMIN', 'NO_PHONE_FOR_ROLE', 'OWN_ACCOUNT',
      'USERNAME_TAKEN', 'WEBHOOK_PRIVATE', 'WRONG_PASSWORD'
    ]);
    expect(tr[REFUSAL_TEXT.USERNAME_TAKEN]).toBe('Bu kullanıcı adı kullanılıyor.');
    expect(tr[REFUSAL_TEXT.OWN_ACCOUNT]).toBe('Kendi hesabınızı kapatamazsınız.');
    expect(tr[REFUSAL_TEXT.LAST_ADMIN]).toBe('Son etkin yönetici kapatılamaz.');
    expect(tr[REFUSAL_TEXT.NO_PHONE_FOR_ROLE]).toBe('Bu rolün bağlı telefonu yok.');
    expect(tr[REFUSAL_TEXT.DEMO_DATA]).toBe('Demo verisi açıkken bu işlem yapılamaz.');
    expect(tr[REFUSAL_TEXT.CODE_TAKEN]).toBe('Bu kod kullanılıyor.');
    expect(tr[REFUSAL_TEXT.WRONG_PASSWORD]).toBe('Mevcut şifre hatalı.');
    expect(tr[REFUSAL_TEXT.CODE_LINKED]).toBe('Telefonunuz zaten bağlı. Yeniden giriş yapın.');
    expect(tr[REFUSAL_TEXT.CODE_SETUP_RACE]).toBe('Kurulum başka bir yerde başlatıldı.');
    expect(tr[REFUSAL_TEXT.CODE_NOT_FOR_ROLE]).toBe('Bu rol için telefon bağlanmaz.');
    expect(tr[REFUSAL_TEXT.WEBHOOK_PRIVATE]).toBe('Webhook adresi yerel ya da özel ağ adresi olamaz.');
    expect(en[REFUSAL_TEXT.USERNAME_TAKEN]).toBe('This username is taken.');
    expect(en[REFUSAL_TEXT.OWN_ACCOUNT]).toBe('You cannot close your own account.');
    expect(en[REFUSAL_TEXT.LAST_ADMIN]).toBe('The last active admin cannot be closed.');
    expect(en[REFUSAL_TEXT.NO_PHONE_FOR_ROLE]).toBe('This role has no linked phone.');
    expect(en[REFUSAL_TEXT.DEMO_DATA]).toBe('This is not available with the demo data.');
    expect(en[REFUSAL_TEXT.CODE_TAKEN]).toBe('This code is taken.');
    expect(en[REFUSAL_TEXT.WRONG_PASSWORD]).toBe('The current password is wrong.');
    expect(en[REFUSAL_TEXT.CODE_LINKED]).toBe('Your phone is already linked. Log in again.');
    expect(en[REFUSAL_TEXT.CODE_SETUP_RACE]).toBe('The setup was started elsewhere.');
    expect(en[REFUSAL_TEXT.CODE_NOT_FOR_ROLE]).toBe('This role does not link a phone.');
    expect(en[REFUSAL_TEXT.WEBHOOK_PRIVATE]).toBe('The webhook address cannot be a local or private network address.');
    // the admin's Kodu sıfırla and the person's own setup are two different refusals, and each has its own words
    expect(REFUSAL_TEXT.CODE_NOT_FOR_ROLE).not.toBe(REFUSAL_TEXT.NO_PHONE_FOR_ROLE);
    for (const key of Object.values(REFUSAL_TEXT)) {
      expect(tr[key], key).not.toMatch(/özür|üzgünüz/i);
      expect(en[key], key).not.toMatch(/sorry|apolog|unfortunately/i);
    }
  });
});
