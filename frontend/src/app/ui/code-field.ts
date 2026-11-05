import { HttpErrorResponse } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, ElementRef, computed, effect, inject, input, model, untracked, viewChild } from '@angular/core';

import { AppConfig } from '../core/app-config';
import { DemoCode } from '../core/demo-code';
import { I18n } from '../core/i18n/i18n.service';

/** The digits of a one-time code. */
export const CODE_LENGTH = 6;

/** Why the server turned a code down: it was not accepted (wrong, or used before), or code entry is closed for a while. */
export type CodeProblem = 'refused' | 'locked';

/**
 * What a failed decision says of the code: 403 with the violation CODE_REFUSED for a code that is wrong or was used
 * before, 429 for code entry that is closed after too many wrong ones. Null for any other failure.
 */
export function codeProblemOf(error: unknown): CodeProblem | null {
  if (!(error instanceof HttpErrorResponse)) return null;
  if (error.status === 429) return 'locked';
  return error.status === 403 && error.error?.violation === 'CODE_REFUSED' ? 'refused' : null;
}

/**
 * The box for a one-time code: labelled, digits only, six at the most. In the demo, whose people have no phone to read
 * a code from, the code to type stands beside it and is kept current while the field is on screen. While the server has
 * none to give until the next step, the hint says the next one is coming; where it has none at all, there is no hint.
 * The owner shows the text of an error and gives the field its id (errorId), so that the box points at it while the
 * code is invalid.
 */
@Component({
  selector: 'g-code-field',
  changeDetection: ChangeDetectionStrategy.OnPush,
  // the id belongs to the box, which the label points at: an id given as plain text must not stay on this element too
  host: { '[attr.id]': 'null' },
  template: `
    <label class="label" [attr.for]="id()">{{ i18n.t('code.label') }}</label>
    <div class="row">
      <input #box class="in" type="text" inputmode="numeric" autocomplete="one-time-code" spellcheck="false"
             [id]="id()" [value]="value()" [attr.aria-invalid]="invalid()" [attr.aria-describedby]="describedBy()" (input)="typed(box)" />
      @if (hint(); as shown) {
        <!-- it changes every 30 seconds, which a screen reader does not announce -->
        <span class="demo" [id]="hintId()" aria-live="off">
          @if (shown.code) { {{ i18n.t('code.demo') }}: <b>{{ shown.code }}</b> } @else { {{ i18n.t('code.demoWaiting') }} }
        </span>
      }
    </div>`,
  styles: `
    :host { display: grid; gap: 5px; min-width: 0; }
    .label { font-size: 12.5px; font-weight: 600; }
    .row { display: flex; align-items: center; flex-wrap: wrap; gap: 6px 14px; }
    .in { flex: 0 0 120px; min-width: 0; height: 38px; border: 1px solid var(--g-field); border-radius: 6px; background: var(--g-white); padding: 0 10px; }
    .in:hover { border-color: var(--g-ink); }
    .in[aria-invalid="true"] { border-color: var(--g-no); }
    .in:focus-visible { outline-offset: 0; border-color: var(--g-acc); }
    .demo { flex: 1 1 120px; color: var(--g-muted); font-size: 13px; line-height: 1.35; }
    .demo b { color: var(--g-ink); font-weight: 600; white-space: nowrap; }
  `
})
export class CodeField {
  protected readonly i18n = inject(I18n);
  private readonly config = inject(AppConfig);
  private readonly demo = inject(DemoCode);
  private readonly box = viewChild<ElementRef<HTMLInputElement>>('box');

  /** The id of the box, which the label points at. */
  readonly id = input.required<string>();
  /** The digits typed, six at the most. */
  readonly value = model('');
  /** Whether the code was turned down: the box is marked, and points at the error. */
  readonly invalid = input(false);
  /** The id of the text that says why the code was turned down. */
  readonly errorId = input<string | null>(null);

  /** What the demo shows beside the box: its code, or (code null) that the next one is coming; nothing outside the demo or where it has none. */
  protected readonly hint = computed<{ code: string | null } | null>(() => {
    if (this.config.demo() !== true) return null;
    const code = this.demo.code();
    if (code) return { code };
    return this.demo.waiting() ? { code: null } : null;
  });
  protected readonly hintId = computed(() => `${this.id()}-demo`);
  protected readonly describedBy = computed(() =>
    [this.hint() ? this.hintId() : null, this.invalid() ? this.errorId() : null].filter(Boolean).join(' ') || null);

  constructor() {
    // the demo code is kept current while the field is on screen, and not asked for once it has left
    effect(onCleanup => {
      if (this.config.demo() !== true) return;
      onCleanup(untracked(() => this.demo.watch()));
    });
  }

  /** Puts the cursor in the box, as after a code the server turned down. */
  focus(): void {
    this.box()?.nativeElement.focus();
  }

  /** Keeps the digits, six at the most. The box has no maxlength: it would cut a code pasted in groups ("482 913") before this runs. */
  protected typed(box: HTMLInputElement): void {
    const digits = box.value.replace(/\D/g, '').slice(0, CODE_LENGTH);
    // what is not part of the code never stays in the box, even when the code is what it was
    if (box.value !== digits) box.value = digits;
    this.value.set(digits);
  }
}
