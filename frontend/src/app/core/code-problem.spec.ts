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

  it('reads a 403 about anything else as no problem of the code', () => {
    expect(codeProblemOf(failed(403, { violation: 'NOT_ELIGIBLE' }))).toBeNull();
    expect(codeProblemOf(failed(403, { violation: 'OWN_REQUEST' }))).toBeNull();
    expect(codeProblemOf(failed(403, {}))).toBeNull();
    expect(codeProblemOf(failed(403, 'Forbidden'))).toBeNull();
    expect(codeProblemOf(failed(403))).toBeNull();
  });

  it('reads a 429 as code entry closed for a while, whatever it says', () => {
    expect(codeProblemOf(failed(429, { violation: 'CODE_LOCKED' }))).toBe('locked');
    expect(codeProblemOf(failed(429))).toBe('locked');
  });

  it('reads any other failure as no problem of the code', () => {
    for (const status of [0, 400, 401, 404, 409, 500, 503]) {
      expect(codeProblemOf(failed(status, { violation: 'CODE_REFUSED' })), String(status)).toBeNull();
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
    expect(CODE_PROBLEM_TEXT.refused).not.toBe(CODE_PROBLEM_TEXT.locked);
    expect(tr[CODE_PROBLEM_TEXT.refused]).toBe('Kod kabul edilmedi.');
    expect(tr[CODE_PROBLEM_TEXT.locked]).toBe('Çok sayıda hatalı kod girildi. 5 dakika sonra yeniden deneyin.');
    expect(en[CODE_PROBLEM_TEXT.refused]).toBe('The code was not accepted.');
    expect(en[CODE_PROBLEM_TEXT.locked]).toBe('Too many wrong codes. Try again in 5 minutes.');
  });
});
