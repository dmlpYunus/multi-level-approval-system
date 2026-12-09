import { describe, expect, it } from 'vitest';
import { en } from './en';
import { tr } from './tr';

describe('dictionaries', () => {
  it('have the same keys in both languages', () => {
    expect(Object.keys(en).sort()).toEqual(Object.keys(tr).sort());
  });

  it('use the same placeholders in both languages', () => {
    const holes = (s: string) => (s.match(/\{\w+\}/g) ?? []).sort();
    for (const key of Object.keys(tr) as (keyof typeof tr)[]) {
      expect(holes(en[key]), key).toEqual(holes(tr[key]));
    }
  });

  it('name the levels 1 to 5 alike in both languages, from the lowest', () => {
    expect([1, 2, 3, 4, 5].map(n => en[`level.${n}` as keyof typeof en])).toEqual(['Very low', 'Low', 'Medium', 'High', 'Critical']);
    expect([1, 2, 3, 4, 5].map(n => tr[`level.${n}` as keyof typeof tr])).toEqual(['Çok düşük', 'Düşük', 'Orta', 'Yüksek', 'Kritik']);
  });

  it('say the verdict of a decision as a past tense in English, as the status chips do', () => {
    expect([en['today.approve'], en['today.reject']]).toEqual(['Approved', 'Rejected']);
  });

  it('use one word for the deadline in Turkish, and one for the orders of the trader', () => {
    expect([tr['alerts.deadline'], tr['leaf.deadline'], tr['audit.deadline']].every(t => /[Ss]on tarih/.test(t))).toBe(true);
    expect(tr['trader.recent']).toBe('Son 10 emriniz');
    expect(tr['leaf.submitted']).toBe('Gönderim saati');
    expect(tr['admin.eligible']).toBe('Yetkili onaycılar');
  });
});
