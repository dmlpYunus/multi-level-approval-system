import { Injectable, Signal, WritableSignal, computed, effect, inject, signal, untracked } from '@angular/core';
import { firstValueFrom } from 'rxjs';

import { InboxMessage, Unread } from '../../api/models';
import { Api } from '../../core/api.service';
import { AppConfig } from '../../core/app-config';
import { Auth } from '../../core/auth/auth.service';
import { I18n } from '../../core/i18n/i18n.service';
import { refreshOnChange } from '../../core/live.service';

/** The two boxes of the demo: what would have been e-mailed to the person, and what would have been texted. */
export type Box = 'email' | 'sms';

const BOXES: Box[] = ['email', 'sms'];

/** What the store holds of one box: whether its drawer is open, what it shows, and which of its loads counts. */
type State = { open: WritableSignal<boolean>; messages: WritableSignal<InboxMessage[] | null>; failed: WritableSignal<boolean>; ticket: number };

const empty = (): State => ({ open: signal(false), messages: signal(null), failed: signal(false), ticket: 0 });

/**
 * What an approver or an admin reads in the test mailbox and phone of the demo: how many messages they have not read, which
 * the bar shows, and the messages of a box while its drawer is open. Only for a person with a box: an approver or an admin
 * with the demo data on, once the steps of the first login are through. Anyone else is asked for nothing.
 *
 * The counts load at the start and again when the live stream says a message was written, or (re)connects. A box loads when its
 * drawer opens, and again at the same times while it is open, and again in the other language when the screen is switched. The
 * zone is the browser's. A box that is closed holds nothing. Provided by the app shell, so it goes with the person.
 */
@Injectable()
export class InboxStore {
  private readonly api = inject(Api);
  private readonly auth = inject(Auth);
  private readonly config = inject(AppConfig);
  private readonly i18n = inject(I18n);
  private readonly zone = Intl.DateTimeFormat().resolvedOptions().timeZone;
  private readonly counts = signal<Unread>({ email: 0, sms: 0 });
  private readonly boxes: Record<Box, State> = { email: empty(), sms: empty() };

  /** Whether the person has a box at all. */
  readonly available = computed(() => {
    const role = this.auth.user()?.role;
    return (role === 'APPROVER' || role === 'ADMIN') && !this.auth.setup() && this.config.demo() === true;
  });

  /** How many e-mails and SMS messages the person has not read, as the server counts them. */
  readonly unread = this.counts.asReadonly();

  constructor() {
    effect(() => { if (this.available()) untracked(() => void this.loadUnread()); });
    effect(() => {
      this.i18n.lang();
      untracked(() => this.openBoxes().forEach(box => void this.load(box)));
    });
    refreshOnChange(() => this.refresh(), message => message.kind === 'inbox');
  }

  /** The messages of a box, the newest first, once they are loaded and while the drawer is open. */
  list(box: Box): Signal<InboxMessage[] | null> {
    return this.boxes[box].messages;
  }

  /** Whether the box could not be loaded, which says nothing once it has been loaded. */
  failed(box: Box): Signal<boolean> {
    return this.boxes[box].failed;
  }

  isOpen(box: Box): boolean {
    return this.boxes[box].open();
  }

  /** The drawer of a box opened. */
  show(box: Box): void {
    if (!this.available()) return;
    this.boxes[box].open.set(true);
    void this.load(box);
  }

  /** The drawer of a box closed: what it showed goes, and so does an answer that is still on its way. */
  hide(box: Box): void {
    const state = this.boxes[box];
    state.open.set(false);
    state.ticket++;
    state.messages.set(null);
    state.failed.set(false);
  }

  /**
   * Loads a box in the language of the screen. An answer that comes after a newer load began, or after the drawer closed, is
   * not taken in: the newer one is. The phone shows every message at once, so the SMS that it was given are read at once.
   */
  async load(box: Box): Promise<void> {
    if (!this.available()) return;
    const state = this.boxes[box];
    const ticket = ++state.ticket;
    try {
      const messages = await firstValueFrom(this.api.inbox(box, this.i18n.lang(), this.zone));
      if (ticket !== state.ticket) return;
      state.messages.set(messages);
      state.failed.set(false);
    } catch {
      if (ticket === state.ticket) state.failed.set(true);
      return;
    }
    if (box === 'sms') await this.readTexts();
  }

  /** Reading an e-mail is opening it: the server marks it, the list shows it read, and the count is the server's again. */
  async readEmail(id: string): Promise<void> {
    if (this.boxes.email.messages()?.find(message => message.id === id)?.read !== false) return;
    try {
      await firstValueFrom(this.api.readEmail(id));
    } catch {
      return;
    }
    this.boxes.email.messages.update(list => list?.map(message => message.id === id ? { ...message, read: true } : message) ?? null);
    await this.loadUnread();
  }

  private async readTexts(): Promise<void> {
    if (!this.boxes.sms.messages()?.some(message => !message.read)) return;
    try {
      await firstValueFrom(this.api.readSms());
    } catch {
      return;
    }
    this.boxes.sms.messages.update(list => list?.map(message => ({ ...message, read: true })) ?? null);
    await this.loadUnread();
  }

  private async loadUnread(): Promise<void> {
    if (!this.available()) return;
    try {
      this.counts.set(await firstValueFrom(this.api.unread()));
    } catch {
      // the count that was known stays
    }
  }

  private async refresh(): Promise<void> {
    await Promise.all([this.loadUnread(), ...this.openBoxes().map(box => this.load(box))]);
  }

  private openBoxes(): Box[] {
    return BOXES.filter(box => this.boxes[box].open());
  }
}
