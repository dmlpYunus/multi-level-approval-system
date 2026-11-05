import { ChangeDetectionStrategy, Component, ElementRef, afterNextRender, computed, inject, signal, viewChild } from '@angular/core';
import { firstValueFrom } from 'rxjs';

import { Api } from '../../core/api.service';
import { Auth } from '../../core/auth/auth.service';
import { I18n } from '../../core/i18n/i18n.service';
import { MessageKey } from '../../core/i18n/tr';
import { reasonOf, refusalText } from '../../core/refusal';
import { FormChecks } from '../../ui/form-checks';

/**
 * What the server takes of a new password, so that a 400 is rare: the rules of `PasswordChange` and `UserRules` in the
 * backend, counted as the server counts. At least 10 characters, which Java counts in the units of UTF-16, as JavaScript's
 * `length` does, so that a character such as an emoji counts as two; and at most 72 bytes of UTF-8, which is all that BCrypt
 * hashes of it.
 */
const MIN_LENGTH = 10;
const MAX_BYTES = 72;
/**
 * A password that the server reads as none, the current one and the new one alike (both are `@NotBlank`): nothing but white
 * space as Java's `String.isBlank` reads it. That is not what JavaScript's `trim` takes off: the no-break spaces (U+00A0,
 * U+2007, U+202F) are not white space to Java and are part of a password, and a few controls (U+001C to U+001F) are white
 * space to it.
 */
const BLANK = /^[\t-\r\x1c-\x20\u1680\u2000-\u2006\u2008-\u200a\u2028\u2029\u205f\u3000]*$/;

/**
 * The bytes that a text takes in UTF-8, as Java's `String.getBytes` counts them: a letter such as ş takes two, a euro sign
 * three, a character such as an emoji four, and half of a pair that makes one, which nobody types and a paste may bring,
 * one (Java writes a `?` for it). `TextEncoder` would count three for it, and refuse a password that the server takes.
 */
function utf8Bytes(text: string): number {
  let bytes = 0;
  for (let i = 0; i < text.length; i++) {
    const unit = text.charCodeAt(i);
    if (unit < 0x80) bytes += 1;
    else if (unit < 0x800) bytes += 2;
    else if (unit >= 0xd800 && unit < 0xdc00 && (text.charCodeAt(i + 1) & 0xfc00) === 0xdc00) {
      bytes += 4;
      i++;
    } else if (unit >= 0xd800 && unit < 0xe000) bytes += 1;
    else bytes += 3;
  }
  return bytes;
}

type Field = 'current' | 'new' | 'repeat';

/**
 * The first step of a first login: the person chooses a password of their own in place of the one-time password that they
 * were given. It has no way out but Çıkış, and asks for nothing but the three passwords; each is checked from the first try
 * on, as the server would check it. The server's answer is a login's, taken at once because the token that this step was
 * sent with ends with the change; what is next (the phone, or nothing) is then for the page to show.
 * The passwords live in this step and nowhere else: not in a store, not in storage, and in no message, and they leave the
 * boxes as soon as the answer is taken. What the server turns down is told in the words of this app (its own `detail` is
 * English).
 */
@Component({
  selector: 'g-password-step',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <section class="g-panel" aria-labelledby="pw-h">
      <header><h1 id="pw-h">{{ i18n.t('setup.passwordTitle') }}</h1></header>
      <form #form class="g-form" novalidate (submit)="$event.preventDefault(); submit()">
        <div class="fields">
          <div class="field">
            <label for="pw-current">{{ i18n.t('setup.currentPassword') }}</label>
            <input #first id="pw-current" class="in" type="password" autocomplete="current-password" spellcheck="false" aria-required="true" [value]="current()" (input)="current.set(typed($event))"
                   [attr.aria-invalid]="checks.invalid('current')" [attr.aria-describedby]="checks.describedBy('current')" />
            @if (checks.shown().current; as message) { <small class="err" id="pw-current-err">{{ i18n.t(message) }}</small> }
          </div>
          <div class="field">
            <label for="pw-new">{{ i18n.t('setup.newPassword') }}</label>
            <input id="pw-new" class="in" type="password" autocomplete="new-password" spellcheck="false" aria-required="true" [value]="next()" (input)="next.set(typed($event))"
                   [attr.aria-invalid]="checks.invalid('new')" [attr.aria-describedby]="checks.describedBy('new')" />
            @if (checks.shown().new; as message) { <small class="err" id="pw-new-err">{{ i18n.t(message) }}</small> }
          </div>
          <div class="field">
            <label for="pw-repeat">{{ i18n.t('setup.repeatPassword') }}</label>
            <input id="pw-repeat" class="in" type="password" autocomplete="new-password" spellcheck="false" aria-required="true" [value]="repeat()" (input)="repeat.set(typed($event))"
                   [attr.aria-invalid]="checks.invalid('repeat')" [attr.aria-describedby]="checks.describedBy('repeat')" />
            @if (checks.shown().repeat; as message) { <small class="err" id="pw-repeat-err">{{ i18n.t(message) }}</small> }
          </div>
        </div>
        @if (checks.failure(); as message) { <p class="error" role="alert">{{ i18n.t(message) }}</p> }
        <div class="actions">
          <button type="submit" class="g-btn primary" [disabled]="busy()" [attr.aria-busy]="busy()">{{ i18n.t('setup.passwordSubmit') }}</button>
        </div>
      </form>
    </section>`,
  styles: `
    :host { display: block; max-width: 480px; margin-inline: auto; }
    .g-form { padding: 4px 16px 16px; }
    .g-form .fields { grid-template-columns: 1fr; }
  `
})
export class PasswordStep {
  protected readonly i18n = inject(I18n);
  private readonly api = inject(Api);
  private readonly auth = inject(Auth);
  private readonly first = viewChild<ElementRef<HTMLInputElement>>('first');
  private readonly form = viewChild<ElementRef<HTMLFormElement>>('form');

  /** Whether the password is on its way: nothing is sent twice. */
  protected readonly busy = signal(false);
  /** What is wrong, from the first try on, and the rest of what the forms of the screens do with their checks. */
  protected readonly checks = new FormChecks<Field>({ prefix: 'pw', errors: () => this.errors(), form: () => this.form()?.nativeElement, busy: this.busy });

  protected readonly current = signal('');
  protected readonly next = signal('');
  protected readonly repeat = signal('');

  protected readonly errors = computed(() => {
    const found: Partial<Record<Field, MessageKey>> = {};
    const current = this.current(), next = this.next();
    if (BLANK.test(current)) found.current = 'setup.errCurrent';
    // the one that the server said is wrong stays so until another is typed
    else if (current === this.checks.taken()) found.current = 'refusal.WRONG_PASSWORD';
    if (next.length < MIN_LENGTH) found.new = 'setup.errShort';
    else if (BLANK.test(next)) found.new = 'setup.errBlank';
    else if (utf8Bytes(next) > MAX_BYTES) found.new = 'setup.errLong';
    else if (next === current) found.new = 'setup.errSame';
    if (this.repeat() !== next) found.repeat = 'setup.errMismatch';
    return found;
  });

  constructor() {
    afterNextRender(() => this.first()?.nativeElement.focus());
  }

  protected typed(event: Event): string {
    return (event.target as HTMLInputElement).value;
  }

  protected async submit(): Promise<void> {
    if (!this.checks.begin()) return;
    this.busy.set(true);
    const sentWith = this.auth.token();
    try {
      const answer = await firstValueFrom(this.api.changePassword(this.current(), this.next()));
      // a person who pressed Çıkış meanwhile has ended their session, which an answer must not bring back
      if (this.auth.token() !== sentWith) return;
      // the token this was sent with ends with the change, so the answer's is taken before anything else is asked
      this.auth.applyLogin(answer);
      // the passwords are of no use now: they leave the boxes at once, and the step stays busy until it is gone
      this.current.set('');
      this.next.set('');
      this.repeat.set('');
      this.checks.attempted.set(false);
    } catch (e) {
      this.busy.set(false);
      if (reasonOf(e) === 'WRONG_PASSWORD') {
        this.checks.taken.set(this.current());
        this.checks.focusFirstError();
      } else {
        this.checks.failure.set(refusalText(e, 'setup.passwordFailed'));
      }
    }
  }
}
