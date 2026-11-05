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
  });

  it('reads none from a 400, which names no reason, whatever its detail says', () => {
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
 * (the `refusal.*` keys); neither test fails for what only the other one pins. The reasons of the first login (Task 13)
 * that this app does not word yet are in the backend's list and not in this one.
 */
describe('REFUSAL_TEXT', () => {
  it('words every reason in the app\'s own voice, in both languages, and never as an apology', () => {
    expect(Object.keys(REFUSAL_TEXT).sort()).toEqual(['CODE_TAKEN', 'DEMO_DATA', 'LAST_ADMIN', 'NO_PHONE_FOR_ROLE', 'OWN_ACCOUNT', 'USERNAME_TAKEN']);
    expect(tr[REFUSAL_TEXT.USERNAME_TAKEN]).toBe('Bu kullanıcı adı kullanılıyor.');
    expect(tr[REFUSAL_TEXT.OWN_ACCOUNT]).toBe('Kendi hesabınızı kapatamazsınız.');
    expect(tr[REFUSAL_TEXT.LAST_ADMIN]).toBe('Son etkin yönetici kapatılamaz.');
    expect(tr[REFUSAL_TEXT.NO_PHONE_FOR_ROLE]).toBe('Bu rolün bağlı telefonu yok.');
    expect(tr[REFUSAL_TEXT.DEMO_DATA]).toBe('Demo verisi açıkken bu işlem yapılamaz.');
    expect(tr[REFUSAL_TEXT.CODE_TAKEN]).toBe('Bu kod kullanılıyor.');
    expect(en[REFUSAL_TEXT.USERNAME_TAKEN]).toBe('This username is taken.');
    expect(en[REFUSAL_TEXT.OWN_ACCOUNT]).toBe('You cannot close your own account.');
    expect(en[REFUSAL_TEXT.LAST_ADMIN]).toBe('The last active admin cannot be closed.');
    expect(en[REFUSAL_TEXT.NO_PHONE_FOR_ROLE]).toBe('This role has no linked phone.');
    expect(en[REFUSAL_TEXT.DEMO_DATA]).toBe('This is not available with the demo data.');
    expect(en[REFUSAL_TEXT.CODE_TAKEN]).toBe('This code is taken.');
    for (const key of Object.values(REFUSAL_TEXT)) {
      expect(tr[key], key).not.toMatch(/özür|üzgünüz/i);
      expect(en[key], key).not.toMatch(/sorry|apolog|unfortunately/i);
    }
  });
});
