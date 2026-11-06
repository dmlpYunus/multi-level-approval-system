import { HttpErrorResponse } from '@angular/common/http';
import { describe, expect, it } from 'vitest';

import { CODE_PROBLEM_TEXT, codeProblemOf } from './code-problem';
import { en } from './i18n/en';
import { tr } from './i18n/tr';

const failed = (status: number, body?: unknown) => new HttpErrorResponse({ status, statusText: 'x', error: body });

describe('codeProblemOf', () => {
  it('reads a 403 with the violation CODE_REFUSED as a code that was not accepted', () => {
    expect(codeProblemOf(failed(403, { violation: 'CODE_REFUSED' }))).toBe('refused');
  });

  it('reads a 403 with the reason CODE_REFUSED, which the confirmation of a phone names, the same way', () => {
    expect(codeProblemOf(failed(403, { reason: 'CODE_REFUSED', detail: 'The one-time code was not accepted' }))).toBe('refused');
  });

  it('reads a 403 with CODE_USED, as a decision names it and as the confirmation of a phone does, as a code that was used', () => {
    expect(codeProblemOf(failed(403, { violation: 'CODE_USED' }))).toBe('used');
    expect(codeProblemOf(failed(403, { reason: 'CODE_USED', detail: 'The one-time code was used already: the next one is needed' }))).toBe('used');
  });

  it('reads a 403 about anything else as no problem of the code', () => {
    expect(codeProblemOf(failed(403, { violation: 'NOT_ELIGIBLE' }))).toBeNull();
    expect(codeProblemOf(failed(403, { violation: 'OWN_REQUEST' }))).toBeNull();
    expect(codeProblemOf(failed(403, { reason: 'WRONG_PASSWORD' }))).toBeNull();
    expect(codeProblemOf(failed(403, {}))).toBeNull();
    expect(codeProblemOf(failed(403, 'Forbidden'))).toBeNull();
    expect(codeProblemOf(failed(403))).toBeNull();
  });

  it('reads a 429 as code entry closed for a while, whatever it says', () => {
    expect(codeProblemOf(failed(429, { violation: 'CODE_LOCKED' }))).toBe('locked');
    expect(codeProblemOf(failed(429, { reason: 'CODE_LOCKED', detail: 'Too many wrong one-time codes in a row' }))).toBe('locked');
    expect(codeProblemOf(failed(429))).toBe('locked');
  });

  it('reads any other failure as no problem of the code', () => {
    for (const status of [0, 400, 401, 404, 409, 500, 503]) {
      expect(codeProblemOf(failed(status, { violation: 'CODE_REFUSED' })), String(status)).toBeNull();
      expect(codeProblemOf(failed(status, { reason: 'CODE_REFUSED' })), String(status)).toBeNull();
      expect(codeProblemOf(failed(status, { violation: 'CODE_USED' })), String(status)).toBeNull();
    }
  });

  it('reads what is not a failed call as none', () => {
    for (const thrown of [new Error('CODE_REFUSED'), 'CODE_REFUSED', { status: 429 }, null, undefined]) {
      expect(codeProblemOf(thrown)).toBeNull();
    }
  });
});

describe('CODE_PROBLEM_TEXT', () => {
  it('gives each problem its own text, in both languages', () => {
    expect(new Set(Object.values(CODE_PROBLEM_TEXT)).size).toBe(3);
    expect(tr[CODE_PROBLEM_TEXT.refused]).toBe('Kod kabul edilmedi.');
    expect(tr[CODE_PROBLEM_TEXT.used]).toBe('Bu kod kullanıldı. Sıradaki kodu girin.');
    expect(tr[CODE_PROBLEM_TEXT.locked]).toBe('Çok sayıda hatalı kod girildi. 5 dakika sonra yeniden deneyin.');
    expect(en[CODE_PROBLEM_TEXT.refused]).toBe('The code was not accepted.');
    expect(en[CODE_PROBLEM_TEXT.used]).toBe('This code was used. Enter the next one.');
    expect(en[CODE_PROBLEM_TEXT.locked]).toBe('Too many wrong codes. Try again in 5 minutes.');
  });
});
