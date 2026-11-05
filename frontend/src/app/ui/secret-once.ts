import { ChangeDetectionStrategy, Component, ElementRef, inject, input, linkedSignal, viewChild } from '@angular/core';

import { I18n } from '../core/i18n/i18n.service';

/**
 * A value that is shown once, for the person looking at it to take away: a one-time password, a system's key and its
 * webhook secret, a key to link a phone with. It is a labelled pair: the value is read-only text in the face of the page
 * (with figures that line up), a click or a tap selects all of it, and a button puts it on the clipboard. The value is
 * copied, not read out, so it needs no face of its own to tell its letters apart.
 *
 * Where the browser has no clipboard to give (an address that is not secure) there is no button, so the value is what a
 * person on the keyboard reaches: it is a stop of the Tab key, named by its label, a read-only text box, and it has all
 * of its text selected when it takes the focus, so that Ctrl or Cmd and C copy it. It is text with a role, and not a
 * `textarea`, because it must wrap where a phone is narrow and be as high as its text, which a text area does not do by
 * itself, and because the text stays text for everything that reads this screen. Where the browser refuses a copy, the
 * value is selected for the person in the same way. Nothing keeps the value: it is the input of this component and goes
 * with it.
 */
@Component({
  selector: 'g-secret-once',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="secret">
      <span class="pair">{{ label() }}: <span #shown class="value" role="textbox" aria-readonly="true" tabindex="0" translate="no" [attr.aria-label]="label()" (focus)="select()">{{ value() }}</span></span>
      @if (canCopy) {
        <button type="button" class="g-btn-sm" (click)="copy()">{{ i18n.t(copied() ? 'secret.copied' : 'secret.copy') }}<span class="sr-only"> {{ label() }}</span></button>
      }
    </div>
    @if (canCopy) { <span class="sr-only" aria-live="polite">{{ copied() ? i18n.t('secret.copied') : '' }}</span> }`,
  styles: `
    :host { display: block; }
    .secret { display: flex; flex-wrap: wrap; align-items: center; gap: 6px 10px; padding: 9px 12px; background: var(--g-paper); border-radius: 4px; font-weight: 600; }
    .pair { min-width: 0; overflow-wrap: anywhere; }
    .value { display: inline-block; max-width: 100%; vertical-align: top; border-radius: 3px; font-size: 15px; font-weight: 700; letter-spacing: .04em; font-variant-numeric: tabular-nums; user-select: all; }
  `
})
export class SecretOnce {
  protected readonly i18n = inject(I18n);
  private readonly shown = viewChild<ElementRef<HTMLElement>>('shown');

  readonly label = input.required<string>();
  readonly value = input.required<string>();

  /** Whether the value was copied. A component that stays while its owner gives it another value starts again: the new one was not copied. */
  protected readonly copied = linkedSignal<string, boolean>({ source: this.value, computation: () => false });
  protected readonly canCopy = typeof navigator.clipboard?.writeText === 'function';

  /** Puts the value on the clipboard; if that is refused, selects it, and says nothing of a copy that was not made. */
  protected async copy(): Promise<void> {
    try {
      await navigator.clipboard.writeText(this.value());
      this.copied.set(true);
    } catch {
      this.select();
    }
  }

  /** Selects all of the value, for a copy by hand: when it takes the focus, and when a copy was refused. */
  protected select(): void {
    const value = this.shown()?.nativeElement;
    if (value) window.getSelection()?.selectAllChildren(value);
  }
}
