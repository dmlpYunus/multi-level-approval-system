import { describe, expect, it } from 'vitest';
import { amountInWords } from './amount-words';

describe('amountInWords', () => {
  it('writes a Turkish cheque amount', () => {
    expect(amountInWords(1427500, 'tr')).toBe('Yalnız bir milyon dört yüz yirmi yedi bin beş yüz Türk lirası');
  });

  it('says "bin", not "bir bin", and "yüz", not "bir yüz"', () => {
    expect(amountInWords(1100, 'tr')).toBe('Yalnız bin yüz Türk lirası');
  });

  it('adds kuruş', () => {
    expect(amountInWords(72300.5, 'tr')).toBe('Yalnız yetmiş iki bin üç yüz Türk lirası elli kuruş');
  });

  it('writes an English cheque amount', () => {
    expect(amountInWords(1427500, 'en')).toBe('One million four hundred twenty-seven thousand five hundred Turkish lira only');
    expect(amountInWords(72300.5, 'en')).toBe('Seventy-two thousand three hundred Turkish lira and fifty kuruş only');
  });
});
