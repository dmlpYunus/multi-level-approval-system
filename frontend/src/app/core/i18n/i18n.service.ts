import { Injectable, computed, signal } from '@angular/core';

import { Lang, currencySymbol, localeOf, money, number } from '../format/money';
import { amountInWords } from '../format/amount-words';
import { en } from './en';
import { MessageKey, tr } from './tr';

const STORAGE_KEY = 'mlas.lang';
const DICTIONARIES: Record<Lang, Record<MessageKey, string>> = { tr, en };

/** The interface language (English by default) and every formatter that depends on it. */
@Injectable({ providedIn: 'root' })
export class I18n {
  readonly lang = signal<Lang>(I18n.stored());
  readonly locale = computed(() => localeOf(this.lang()));

  setLang(lang: Lang): void {
    this.lang.set(lang);
    try { localStorage.setItem(STORAGE_KEY, lang); } catch { /* private mode */ }
    document.documentElement.lang = lang;
  }

  t(key: MessageKey, params?: Record<string, string | number>): string {
    const text = DICTIONARIES[this.lang()][key];
    return params ? text.replace(/\{(\w+)\}/g, (_, name) => String(params[name] ?? `{${name}}`)) : text;
  }

  money(amount: number, currency = 'TRY'): string {
    return money(amount, currency, this.lang());
  }

  symbol(currency = 'TRY'): string {
    return currencySymbol(currency, this.lang());
  }

  number(value: number, digits = 0): string {
    return number(value, digits, this.lang());
  }

  words(amount: number): string {
    return amountInWords(amount, this.lang());
  }

  /** 14:08 */
  time(iso: string | number | Date): string {
    return new Intl.DateTimeFormat(this.locale(), { hour: '2-digit', minute: '2-digit' }).format(new Date(iso));
  }

  /** 14:08:05, for records that need the second */
  timeSeconds(iso: string | number | Date): string {
    return new Intl.DateTimeFormat(this.locale(), { hour: '2-digit', minute: '2-digit', second: '2-digit' }).format(new Date(iso));
  }

  /** 30 Eki / 30 Oct */
  day(iso: string | number | Date): string {
    return new Intl.DateTimeFormat(this.locale(), { day: 'numeric', month: 'short' }).format(new Date(iso));
  }

  /** Mart 2024 / March 2024 */
  month(iso: string | number | Date): string {
    return new Intl.DateTimeFormat(this.locale(), { month: 'long', year: 'numeric' }).format(new Date(iso));
  }

  private static stored(): Lang {
    try {
      const value = localStorage.getItem(STORAGE_KEY);
      return value === 'tr' || value === 'en' ? value : 'en';
    } catch {
      return 'en';
    }
  }
}
