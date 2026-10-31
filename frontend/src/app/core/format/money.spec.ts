import { describe, expect, it } from 'vitest';
import { money, number } from './money';

describe('money', () => {
  it('writes Turkish lira with its symbol, the tr-TR way', () => {
    expect(money(1427500, 'TRY', 'tr')).toBe('₺1.427.500,00');
  });

  it('takes the currency as a parameter', () => {
    expect(money(1250, 'USD', 'tr')).toBe('$1.250,00');
    expect(money(980, 'EUR', 'tr')).toBe('€980,00');
  });

  it('follows the interface language', () => {
    expect(money(1427500, 'TRY', 'en')).toBe('₺1,427,500.00');
  });

  it('writes plain numbers with the same grouping', () => {
    expect(number(5000, 0, 'tr')).toBe('5.000');
    expect(number(285.5, 2, 'tr')).toBe('285,50');
  });
});
