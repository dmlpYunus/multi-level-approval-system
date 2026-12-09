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

  it('says it the same in Turkish, which has no plural to follow', () => {
    expect(counts('tr', 0, 1)).toBe('0 / 1 onay, 0 ret');
    expect(counts('tr', 1, 2)).toBe('1 / 2 onay, 0 ret');
  });
});
