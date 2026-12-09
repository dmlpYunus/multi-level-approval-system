import { Injectable, computed, inject, signal } from '@angular/core';

import { Clock } from '../clock.service';
import { Lang, currencySymbol, localeOf, money, number } from '../format/money';
import { amountInWords } from '../format/amount-words';
import { en } from './en';
import { MessageKey, tr } from './tr';

const STORAGE_KEY = 'mlas.lang';
const DICTIONARIES: Record<Lang, Record<MessageKey, string>> = { tr, en };

/** The interface language (English by default) and every formatter that depends on it. */
@Injectable({ providedIn: 'root' })
export class I18n {
  private readonly clock = inject(Clock);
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

  /** The votes of a request: "1 / 2 approvals, 0 rejections", and "1 / 1 approval" when one approval is all it needs, and "1 rejection" for a single one. */
  counts(approval: { approvals: number; requiredApprovals: number; rejections: number }): string {
    const one = approval.requiredApprovals === 1;
    const key = approval.rejections === 1 ? (one ? 'counts.one.reject1' : 'counts.reject1') : (one ? 'counts.one' : 'counts');
    return this.t(key, {
      approvals: approval.approvals,
      needed: approval.requiredApprovals,
      rejections: approval.rejections
    });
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

  /**
   * A moment with its day when it is not today: 14:08, Tomorrow 14:08 / Yarın 14:08, or 30 Oct 14:08. Today is the
   * clock's, so it moves on at midnight; a time limit reaches up to a day ahead, and a screen must not say "today" for it.
   * Inside a sentence ({@code inSentence}) the word for tomorrow is lower case; where it starts a cell or a label it is not.
   */
  when(iso: string | number | Date, now?: number | Date, inSentence = false): string {
    // reading the clock's signal makes a screen that shows a time look again each second; the day itself is today's
    now ??= (this.clock.now(), Date.now());
    const at = new Date(iso);
    const days = Math.round((startOfDay(at) - startOfDay(new Date(now))) / 86_400_000);
    if (days === 0) return this.time(at);
    if (days === 1) {
      const tomorrow = this.t('when.tomorrow');
      return `${inSentence ? tomorrow.toLocaleLowerCase(this.locale()) : tomorrow} ${this.time(at)}`;
    }
    return `${this.day(at)} ${this.time(at)}`;
  }

  /** 14:08:05, for records that need the second */
  timeSeconds(iso: string | number | Date): string {
    return new Intl.DateTimeFormat(this.locale(), { hour: '2-digit', minute: '2-digit', second: '2-digit' }).format(new Date(iso));
  }

  /** 30 Eki 14:08 / 30 Oct 14:08, the date always, for a record */
  dayTime(iso: string | number | Date): string {
    return `${this.day(iso)} ${this.time(iso)}`;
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

/** Midnight of the local day of {@code d}, in milliseconds read as UTC so that daylight saving does not skew a day count. */
function startOfDay(d: Date): number {
  return Date.UTC(d.getFullYear(), d.getMonth(), d.getDate());
}
