import { TestBed } from '@angular/core/testing';
import { afterEach, describe, expect, it } from 'vitest';

import { I18n } from './i18n.service';

describe('I18n.counts', () => {
  afterEach(() => TestBed.resetTestingModule());

  const counts = (lang: 'tr' | 'en', approvals: number, requiredApprovals: number) => {
    localStorage.setItem('mlas.lang', lang);
    return TestBed.inject(I18n).counts({ approvals, requiredApprovals, rejections: 0 });
  };

  it('says approval in the singular in English when one approval is all it needs', () => {
    expect(counts('en', 0, 1)).toBe('0 / 1 approval, 0 rejections');
    expect(counts('en', 1, 2)).toBe('1 / 2 approvals, 0 rejections');
  });

  it('says rejection in the singular in English when there is one', () => {
    localStorage.setItem('mlas.lang', 'en');
    const i18n = TestBed.inject(I18n);
    expect(i18n.counts({ approvals: 0, requiredApprovals: 3, rejections: 1 })).toBe('0 / 3 approvals, 1 rejection');
    expect(i18n.counts({ approvals: 0, requiredApprovals: 1, rejections: 1 })).toBe('0 / 1 approval, 1 rejection');
    expect(i18n.counts({ approvals: 0, requiredApprovals: 3, rejections: 2 })).toBe('0 / 3 approvals, 2 rejections');
  });

  it('says it the same in Turkish, which has no plural to follow', () => {
    expect(counts('tr', 0, 1)).toBe('0 / 1 onay, 0 ret');
    expect(counts('tr', 1, 2)).toBe('1 / 2 onay, 0 ret');
  });
});
