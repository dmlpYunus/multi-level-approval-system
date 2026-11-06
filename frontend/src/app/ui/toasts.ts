import { ChangeDetectionStrategy, Component, Injectable, inject, signal } from '@angular/core';
import { Router } from '@angular/router';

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

/** The toasts on screen, which {@link ToastStack} draws. Anything may {@code show} one. */
@Injectable({ providedIn: 'root' })
export class Toasts {
  private readonly shown = signal<Shown[]>([]);
  private readonly timers = new Map<number, ReturnType<typeof setTimeout>>();
  private last = 0;

  /** The toasts on screen, the oldest first. */
  readonly list = this.shown.asReadonly();

  show(toast: Toast): void {
    const id = ++this.last;
    const kept = [...this.shown(), { ...toast, id }].slice(-MOST);
    this.shown().filter(old => !kept.some(toastKept => toastKept.id === old.id)).forEach(old => this.stopTimer(old.id));
    this.shown.set(kept);
    this.timers.set(id, setTimeout(() => this.close(id), toast.open ? WITH_BUTTON_MS : WITHOUT_BUTTON_MS));
  }

  close(id: number): void {
    this.stopTimer(id);
    this.shown.update(list => list.filter(toast => toast.id !== id));
  }

  private stopTimer(id: number): void {
    clearTimeout(this.timers.get(id));
    this.timers.delete(id);
  }
}

/**
 * Draws the toasts: at the bottom left, newest last, in a polite live region that is there before the first toast, so
 * that a screen reader speaks each as it arrives. Below 720 pixels they sit at the top, under the bar, because the
 * decision dock of the approver is stuck to the bottom of a phone's screen and no toast may cover its buttons.
 */
@Component({
  selector: 'g-toasts',
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { '[class.top]': 'phone()' },
  template: `
    <div class="toasts" aria-live="polite">
      @for (toast of toasts.list(); track toast.id) {
        <div class="toast">
          <div class="text">
            <b [id]="'toast-' + toast.id">{{ toast.title }}</b>
            @if (toast.detail) { <span class="detail">{{ toast.detail }}</span> }
          </div>
          @if (toast.open) {
            <button type="button" class="g-btn-sm" [attr.aria-describedby]="'toast-' + toast.id" (click)="open(toast)">{{ i18n.t('toasts.open') }}</button>
          }
          <button type="button" class="close" (click)="toasts.close(toast.id)"><i class="pi pi-times" aria-hidden="true"></i><span class="sr-only">{{ i18n.t('common.close') }}</span></button>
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

    /* a phone: just under the bar, where the page starts, and stuck to the top of the screen once the bar has gone by */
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
  protected readonly phone = media('(max-width: 720px)');

  protected open(toast: Toast & { id: number }): void {
    this.toasts.close(toast.id);
    void this.router.navigateByUrl(toast.open!);
  }
}
