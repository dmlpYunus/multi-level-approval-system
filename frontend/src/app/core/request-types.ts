import { DestroyRef, Injectable, inject, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';

import { RequestType } from '../api/models';
import { Api } from './api.service';
import { Live } from './live.service';
import { Lang } from './format/money';
import { I18n } from './i18n/i18n.service';
import { isOrder } from './subject';

/**
 * A request type's name in {@code lang}: Turkish takes the Turkish name, else the English one; any other language takes
 * the English name, else the Turkish one. Null when neither is given. The one place the fallback lives.
 */
export function nameIn(lang: Lang, tr: string | null | undefined, en: string | null | undefined): string | null {
  return (lang === 'tr' ? tr || en : en || tr) || null;
}

/**
 * What each kind of request is called, and which connected system sends it. An order is named here; any other
 * type is looked up in the list the server keeps, which is fetched when a type not yet seen turns up.
 */
@Injectable({ providedIn: 'root' })
export class RequestTypes {
  private readonly api = inject(Api);
  private readonly i18n = inject(I18n);
  private readonly known = signal<ReadonlyMap<string, RequestType>>(new Map());
  private loading: Promise<void> | null = null;
  /**
   * Whether the list was ever asked for: before that, no screen shows a name, so the live stream has nothing to keep
   * current.
   */
  private asked = false;
  /** How many times the list was fetched: only the answer to the last fetch is taken in. */
  private fetches = 0;

  /**
   * The names are read again when the live stream says a system changed, and when the stream (re)opens, as a message
   * may have been missed while it was down; in both cases only once a list has been asked for. There is no timer of its
   * own, as this lives as long as the tab does, signed in or not, while the stream only runs, and so only says
   * anything, for a person who is signed in.
   */
  constructor() {
    const subscription = inject(Live).changes.subscribe(message => {
      if ((message.kind === 'types' || message.kind === 'resync') && this.asked) void this.refresh();
    });
    inject(DestroyRef).onDestroy(() => subscription.unsubscribe());
  }

  /**
   * Fetches the list if a type in {@code types} that is not an order is not known yet. A type the list does not have
   * is asked for again with the next call, as a system may have been added since. A list that cannot be fetched
   * leaves the names unknown and fails nothing.
   */
  async ensure(types: string[]): Promise<void> {
    if (types.every(type => isOrder({ type }) || this.known().has(type))) return;
    this.loading ??= this.load().finally(() => { this.loading = null; });
    await this.loading;
  }

  /**
   * Loads the list again, for the names an admin has just added or changed. A list that cannot be fetched keeps the
   * names as they were and fails nothing.
   */
  async refresh(): Promise<void> {
    await this.load();
  }

  /**
   * What a request of {@code type} is called: an order, or else what its system calls it in the language of the screen
   * (in the other language when it gave none in this one), or else the type itself. It follows the language as it changes.
   */
  kind(type: string): string {
    if (isOrder({ type })) return this.i18n.t('kind.order');
    const known = this.known().get(type);
    return (known && nameIn(this.i18n.lang(), known.nameTr, known.nameEn)) ?? type;
  }

  /** The system that sends requests of {@code type}, or null while that is unknown. */
  system(type: string): string | null {
    return this.known().get(type)?.system ?? null;
  }

  private async load(): Promise<void> {
    this.asked = true;
    const fetch = ++this.fetches;
    try {
      const list = await firstValueFrom(this.api.requestTypes());
      // a later fetch began meanwhile: its answer is the one to show, however late this one comes
      if (fetch !== this.fetches) return;
      this.known.set(new Map(list.map(entry => [entry.type, entry])));
    } catch {
      // the names stay unknown
    }
  }
}
