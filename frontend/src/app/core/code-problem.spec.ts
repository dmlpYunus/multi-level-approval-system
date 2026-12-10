import { HttpErrorResponse } from '@angular/common/http';
import { TestBed } from '@angular/core/testing';
import { afterEach, describe, expect, it } from 'vitest';

import { CODE_PROBLEM_TEXT, codeProblemOf, codeRefusalOf, codeRefusalText } from './code-problem';
import { en } from './i18n/en';
import { I18n } from './i18n/i18n.service';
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
    expect(tr[CODE_PROBLEM_TEXT.locked]).toBe('Çok sayıda hatalı kod girildi. Bir süre sonra yeniden deneyin.');
    expect(en[CODE_PROBLEM_TEXT.refused]).toBe('The code was not accepted.');
    expect(en[CODE_PROBLEM_TEXT.used]).toBe('This code was used. Enter the next one.');
    expect(en[CODE_PROBLEM_TEXT.locked]).toBe('Too many wrong codes. Try again later.');
  });
});

describe('codeRefusalOf', () => {
  it('reads, with a closed code entry, the moment it opens again', () => {
    expect(codeRefusalOf(failed(429, { violation: 'CODE_LOCKED', lockedUntil: '2026-12-09T11:35:00Z' })))
      .toEqual({ problem: 'locked', until: '2026-12-09T11:35:00Z' });
    expect(codeRefusalOf(failed(429, { reason: 'CODE_LOCKED', lockedUntil: '2026-12-09T11:35:00.123456Z' })))
      .toEqual({ problem: 'locked', until: '2026-12-09T11:35:00.123456Z' });
  });

  it('reads no moment from a 429 that has none, or one that is no time', () => {
    expect(codeRefusalOf(failed(429, { violation: 'CODE_LOCKED' }))).toEqual({ problem: 'locked', until: null });
    expect(codeRefusalOf(failed(429))).toEqual({ problem: 'locked', until: null });
    for (const lockedUntil of ['soon', 17, null, ['2026-12-09T11:35:00Z']]) {
      expect(codeRefusalOf(failed(429, { violation: 'CODE_LOCKED', lockedUntil }))?.until, String(lockedUntil)).toBeNull();
    }
  });

  it('reads the other problems as codeProblemOf does, with no moment, and no problem as none', () => {
    expect(codeRefusalOf(failed(403, { violation: 'CODE_REFUSED', lockedUntil: '2026-12-09T11:35:00Z' }))).toEqual({ problem: 'refused', until: null });
    expect(codeRefusalOf(failed(403, { reason: 'CODE_USED' }))).toEqual({ problem: 'used', until: null });
    expect(codeRefusalOf(failed(409, { violation: 'NOT_PENDING' }))).toBeNull();
    expect(codeRefusalOf(new Error('CODE_LOCKED'))).toBeNull();
  });
});

describe('codeRefusalText', () => {
  afterEach(() => {
    localStorage.removeItem('mlas.lang');
    TestBed.resetTestingModule();
  });

  /** The words, in a language, on a day: the moments are local, as a person reads them. */
  const words = (lang: 'tr' | 'en', until: Date | null, problem: 'refused' | 'used' | 'locked' = 'locked') => {
    const i18n = TestBed.inject(I18n);
    i18n.setLang(lang);
    return codeRefusalText(i18n, { problem, until: until?.toISOString() ?? null }, new Date(2026, 11, 9, 14, 10));
  };

  it('says until what time code entry is closed, the same day', () => {
    expect(words('tr', new Date(2026, 11, 9, 14, 35))).toBe('Kod girişi kapalı. Açılış saati: 14:35.');
    expect(words('en', new Date(2026, 11, 9, 14, 35))).toBe('Code entry is closed until 14:35.');
  });

  it('says the day too when that is not today, as a lock of up to a day can end tomorrow', () => {
    expect(words('tr', new Date(2026, 11, 10, 9, 5))).toBe('Kod girişi kapalı. Açılış saati: yarın 09:05.');
    expect(words('en', new Date(2026, 11, 10, 9, 5))).toBe('Code entry is closed until tomorrow 09:05.');
    expect(words('en', new Date(2026, 11, 12, 9, 5))).toBe('Code entry is closed until 12 Dec 09:05.');
  });

  it('says only that it is closed for a while when the answer did not say until when', () => {
    expect(words('tr', null)).toBe('Çok sayıda hatalı kod girildi. Bir süre sonra yeniden deneyin.');
    expect(words('en', null)).toBe('Too many wrong codes. Try again later.');
  });

  it('says the other problems in their own words', () => {
    expect(words('tr', null, 'refused')).toBe('Kod kabul edilmedi.');
    expect(words('en', null, 'used')).toBe('This code was used. Enter the next one.');
  });
});
