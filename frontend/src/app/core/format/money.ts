export type Lang = 'tr' | 'en';

const LOCALES: Record<Lang, string> = { tr: 'tr-TR', en: 'en-GB' };
const cache = new Map<string, Intl.NumberFormat>();

function format(key: string, make: () => Intl.NumberFormat): Intl.NumberFormat {
  let f = cache.get(key);
  if (!f) {
    f = make();
    cache.set(key, f);
  }
  return f;
}

export function localeOf(lang: Lang): string {
  return LOCALES[lang];
}

/** An amount with its currency's symbol: ₺1.427.500,00, $1.250,00, €980,00. */
export function money(amount: number, currency = 'TRY', lang: Lang = 'tr'): string {
  return format(`m:${currency}:${lang}`, () =>
    new Intl.NumberFormat(LOCALES[lang], { style: 'currency', currency, currencyDisplay: 'narrowSymbol' })
  ).format(amount);
}

/** The currency's symbol alone, for labels such as "Fiyat (₺)". */
export function currencySymbol(currency = 'TRY', lang: Lang = 'tr'): string {
  return money(0, currency, lang).replace(/[\d.,\s ]/g, '');
}

export function number(value: number, digits = 0, lang: Lang = 'tr'): string {
  return format(`n:${digits}:${lang}`, () =>
    new Intl.NumberFormat(LOCALES[lang], { minimumFractionDigits: digits, maximumFractionDigits: digits })
  ).format(value);
}
