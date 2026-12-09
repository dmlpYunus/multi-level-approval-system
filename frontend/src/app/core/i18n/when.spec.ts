import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { Clock } from '../clock.service';
import { I18n } from './i18n.service';

/** The day a time limit lands on is named: today bare, tomorrow by word, later by date. */
describe('I18n.when', () => {
  beforeEach(() => vi.useFakeTimers());
  afterEach(() => vi.useRealTimers());

  function at(local: string, lang: 'tr' | 'en'): { i18n: I18n; clock: Clock } {
    vi.setSystemTime(new Date(local));
    const i18n = TestBed.inject(I18n);
    i18n.setLang(lang);
    return { i18n, clock: TestBed.inject(Clock) };
  }

  it('shows a time today as the time alone', () => {
    const { i18n } = at('2026-12-09T10:00:00', 'en');
    expect(i18n.when(new Date('2026-12-09T23:30:00'))).toBe(i18n.time(new Date('2026-12-09T23:30:00')));
  });

  it('puts the word for tomorrow before a time tomorrow, in each language', () => {
    const next = new Date('2026-12-10T00:05:00');
    const en = at('2026-12-09T23:50:00', 'en').i18n;
    expect(en.when(next)).toBe(`Tomorrow ${en.time(next)}`);
    en.setLang('tr');
    expect(en.when(next)).toBe(`Yarın ${en.time(next)}`);
  });

  it('puts the date before a time further away', () => {
    const { i18n } = at('2026-12-09T10:00:00', 'en');
    const later = new Date('2026-12-12T09:15:00');
    expect(i18n.when(later)).toBe(`${i18n.day(later)} ${i18n.time(later)}`);
  });

  it('follows the clock across midnight', () => {
    const { i18n, clock } = at('2026-12-09T23:59:58', 'en');
    const target = new Date('2026-12-10T08:00:00');
    expect(i18n.when(target)).toBe(`Tomorrow ${i18n.time(target)}`);
    vi.advanceTimersByTime(3000);
    expect(clock.now()).toBeGreaterThanOrEqual(new Date('2026-12-10T00:00:00').getTime());
    expect(i18n.when(target)).toBe(i18n.time(target));
  });

  it('writes the word for tomorrow in lower case inside a sentence, and leaves a time or a date as it is', () => {
    const { i18n } = at('2026-12-09T10:00:00', 'en');
    const next = new Date('2026-12-10T14:08:00');
    const later = new Date('2026-12-12T09:15:00');
    expect(i18n.when(next, undefined, true)).toBe(`tomorrow ${i18n.time(next)}`);
    expect(i18n.when(later, undefined, true)).toBe(i18n.when(later));
    i18n.setLang('tr');
    expect(i18n.when(next, undefined, true)).toBe(`yarın ${i18n.time(next)}`);
  });
});
