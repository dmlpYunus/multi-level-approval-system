import { ChangeDetectionStrategy, Component, DestroyRef, ElementRef, Injectable, effect, inject, signal, untracked } from '@angular/core';
import { Router } from '@angular/router';

import { Auth } from '../core/auth/auth.service';
import { I18n } from '../core/i18n/i18n.service';
import { media } from '../core/media';

/** A short message: its title, a line of detail under it, and a place that its button opens. */
export type Toast = { title: string; detail?: string; open?: string };

type Shown = Toast & { id: number };

/** At most this many are on screen; a new one pushes out the oldest. */
const MOST = 3;
/** A toast with a place to go to stays long enough to reach for its button. */
const WITH_BUTTON_MS = 9_000;
const WITHOUT_BUTTON_MS = 4_000;

/**
 * The toasts on screen, which {@link ToastStack} draws. Anything may {@code show} one.
 *
 * Each toast counts down its own time, but not while someone is reading: the pointer is over the toasts or focus is
 * inside them, nor while the tab is out of sight (a toast that arrives then is there when the tab is back). They go
 * with the person: a logout clears them, as does the shell's end, so that the next person is never shown a request
 * title and link that were meant for the one before.
 */
@Injectable({ providedIn: 'root' })
export class Toasts {
  private readonly auth = inject(Auth);
  private readonly shown = signal<Shown[]>([]);
  /** How long each toast has still to go. */
  private readonly left = new Map<number, number>();
  /** The toasts that are counting down now: the timer of each, and when it started. */
  private readonly counting = new Map<number, { timer: ReturnType<typeof setTimeout>; since: number }>();
  private pointerOver = false;
  private focusInside = false;
  private last = 0;

  /** The toasts on screen, the oldest first. */
  readonly list = this.shown.asReadonly();

  constructor() {
    const visibility = () => this.sync();
    document.addEventListener('visibilitychange', visibility);
    inject(DestroyRef).onDestroy(() => {
      document.removeEventListener('visibilitychange', visibility);
      this.clear();
    });
    // nobody logged in, nobody to show a toast to
    effect(() => { if (!this.auth.loggedIn()) untracked(() => this.clear()); });
  }

  show(toast: Toast): void {
    // a request that was still being loaded when its person left must not be shown to whoever comes next
    if (!this.auth.loggedIn()) return;
    const id = ++this.last;
    const kept = [...this.shown(), { ...toast, id }].slice(-MOST);
    this.shown().filter(old => !kept.some(toastKept => toastKept.id === old.id)).forEach(old => this.forget(old.id));
    this.shown.set(kept);
    this.left.set(id, toast.open ? WITH_BUTTON_MS : WITHOUT_BUTTON_MS);
    if (!this.reading()) this.count(id);
  }

  close(id: number): void {
    this.forget(id);
    this.shown.update(list => list.filter(toast => toast.id !== id));
    if (this.shown().length === 0) this.pointerOver = this.focusInside = false;
  }

  /** Takes every toast off the screen, and with them their timers and whatever held them. */
  clear(): void {
    this.counting.forEach(({ timer }) => clearTimeout(timer));
    this.counting.clear();
    this.left.clear();
    this.pointerOver = this.focusInside = false;
    if (this.shown().length) this.shown.set([]);
  }

  /** The pointer is over the toasts, or focus is inside them (or not any more): their time stands still while it is. */
  hold(by: 'pointer' | 'focus', on: boolean): void {
    if (by === 'pointer') this.pointerOver = on;
    else this.focusInside = on;
    this.sync();
  }

  private reading(): boolean {
    return this.pointerOver || this.focusInside || document.visibilityState === 'hidden';
  }

  private sync(): void {
    if (this.reading()) this.pause();
    else this.left.forEach((_, id) => { if (!this.counting.has(id)) this.count(id); });
  }

  private count(id: number): void {
    this.counting.set(id, { timer: setTimeout(() => this.close(id), this.left.get(id)), since: Date.now() });
  }

  private pause(): void {
    this.counting.forEach(({ timer, since }, id) => {
      clearTimeout(timer);
      this.left.set(id, Math.max(0, this.left.get(id)! - (Date.now() - since)));
    });
    this.counting.clear();
  }

  private forget(id: number): void {
    clearTimeout(this.counting.get(id)?.timer);
    this.counting.delete(id);
    this.left.delete(id);
  }
}

/**
 * Draws the toasts: at the bottom left, newest last, in a polite live region that is there before the first toast, so
 * that a screen reader speaks each as it arrives. Below 1180 pixels, where a request is one column and its decision
 * buttons come last (and on a phone are stuck to the bottom of the screen), they sit at the top, under the bar, and
 * no toast covers those buttons.
 *
 * Their time stands still while the pointer is over them or focus is inside them. Focus is never left to a node that
 * is being taken out: Chromium fires focusout the moment the node that has focus is removed, and by then focus has
 * nowhere to go but the body. So wherever a toast that has focus is about to go, focus is moved first, before the toast
 * is removed: a close from the keyboard, or a new toast pushing it out, hands focus to the next toast's first button, or
 * else to the page's main. A close with the mouse and Aç go to the main: Aç leaves the rest to the page it opens, which
 * may put focus where it wants it.
 */
@Component({
  selector: 'g-toasts',
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { '[class.top]': 'narrow()' },
  template: `
    <div class="toasts" aria-live="polite"
         (pointerenter)="toasts.hold('pointer', true)" (pointerleave)="toasts.hold('pointer', false)"
         (focusin)="focusedIn($event)" (focusout)="focusedOut()">
      @for (toast of toasts.list(); track toast.id) {
        <div class="toast" [attr.data-id]="toast.id">
          <div class="text">
            <b [id]="'toast-' + toast.id">{{ toast.title }}</b>
            @if (toast.detail) { <span class="detail">{{ toast.detail }}</span> }
          </div>
          @if (toast.open) {
            <button type="button" class="g-btn-sm" [attr.aria-describedby]="'toast-' + toast.id" (click)="open(toast)">{{ i18n.t('toasts.open') }}</button>
          }
          <button type="button" class="close" (click)="close(toast, $event)"><i class="pi pi-times" aria-hidden="true"></i><span class="sr-only">{{ i18n.t('common.close') }}</span></button>
        </div>
      }
    </div>`,
  styles: `
    :host { display: block; }
    .toasts { position: fixed; left: 16px; bottom: 16px; z-index: 50; display: grid; gap: 8px; width: min(390px, calc(100vw - 32px)); }
    .toast { display: flex; align-items: center; gap: 12px; background: var(--g-leaf); border: 1px solid var(--g-rule); border-left: 4px solid var(--g-acc); border-radius: 6px; padding: 10px 12px; box-shadow: 0 8px 24px rgba(26, 31, 28, .14); animation: toast-in .2s ease-out; }
    .text { flex: 1; min-width: 0; display: grid; gap: 2px; }
    b { font-size: 13.5px; overflow-wrap: anywhere; }
    .detail { font-size: 12.5px; color: var(--g-muted); }
    .close { flex: none; display: grid; place-items: center; width: 28px; height: 28px; padding: 0; background: none; border: 0; border-radius: 6px; color: var(--g-muted); font-size: 12px; cursor: pointer; }
    .close:hover { background: var(--g-paper); color: var(--g-ink); }
    @keyframes toast-in { from { opacity: 0; transform: translateY(6px); } to { opacity: 1; transform: none; } }
    @keyframes toast-in-top { from { opacity: 0; transform: translateY(-6px); } to { opacity: 1; transform: none; } }

    /* a phone or a tablet: just under the bar, where the page starts, and stuck to the top of the screen once the bar has gone by */
    :host(.top) { position: sticky; top: 0; height: 0; z-index: 50; }
    :host(.top) .toasts { position: absolute; top: 8px; bottom: auto; }
    :host(.top) .toast { animation-name: toast-in-top; }
    :host(.top) .close { width: 36px; height: 36px; }
    :host(.top) .g-btn-sm { height: 36px; }

    @media (prefers-reduced-motion: reduce) { .toast { animation: none; } }
  `
})
export class ToastStack {
  protected readonly toasts = inject(Toasts);
  protected readonly i18n = inject(I18n);
  private readonly router = inject(Router);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef).nativeElement;
  protected readonly narrow = media('(max-width: 1180px)');
  /** The toast that has focus, while one does. */
  private focused: number | null = null;

  constructor() {
    // runs before the toasts are drawn again, while the one that is about to go is still there to move focus from
    effect(() => this.keepFocus(this.toasts.list()));
  }

  protected focusedIn(event: FocusEvent): void {
    this.focused = this.idOf(event.target);
    this.toasts.hold('focus', true);
  }

  /** Moving from one button to another leaves and enters in one go, with no time between that could be counted. */
  protected focusedOut(): void {
    this.focused = null;
    this.toasts.hold('focus', false);
  }

  /**
   * Closes a toast. From the keyboard (a click with no pointer: {@code detail} is 0), focus goes on to the next toast. A
   * click of the mouse has no use for a place to land, and keeping focus among the toasts would hold the others still
   * long after the pointer has left, so focus goes to the main and they go on counting.
   */
  protected close(toast: Shown, event: MouseEvent): void {
    if (this.focused === toast.id) this.handFocusOn(toast.id, event.detail > 0);
    this.toasts.close(toast.id);
  }

  protected async open(toast: Shown): Promise<void> {
    // the page that opens decides where focus goes from here; until then it is on the main, not on a toast that is going
    if (this.focused === toast.id) this.handFocusOn(toast.id, true);
    this.toasts.close(toast.id);
    await this.router.navigateByUrl(toast.open!);
  }

  /** The toast that had focus is going, or is gone from the list: focus moves before the node is removed. */
  private keepFocus(list: readonly Shown[]): void {
    if (this.focused !== null && !list.some(toast => toast.id === this.focused)) this.handFocusOn(this.focused, false);
  }

  /** Focus goes to the first button of the toast after {@code id}, or to the main if there is none or {@code toMain}. */
  private handFocusOn(id: number, toMain: boolean): void {
    const next = this.toasts.list().find(toast => toast.id > id);
    const button = !toMain && next ? this.host.querySelector<HTMLElement>(`.toast[data-id="${next.id}"] button`) : null;
    if (button) {
      button.focus();
    } else {
      this.focused = null;
      this.toasts.hold('focus', false);
      this.focusMain();
    }
  }

  private focusMain(): void {
    document.querySelector<HTMLElement>('main')?.focus();
  }

  private idOf(target: EventTarget | null): number | null {
    const id = (target as Element | null)?.closest?.('.toast')?.getAttribute('data-id');
    return id ? Number(id) : null;
  }
}
