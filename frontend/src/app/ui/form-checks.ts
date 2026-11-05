import { Injector, OutputEmitterRef, Signal, afterNextRender, computed, inject, signal } from '@angular/core';

import { MessageKey } from '../core/i18n/tr';

/**
 * What the forms of the admin screens, and of the first login, do alike with what is typed: it is checked from the first
 * try on and not before, what is wrong shows under its field with the box marked and pointed at the message, the cursor
 * goes to the first wrong field, a form that is saving cannot be sent again or given up, and what the server turned down
 * is told. A form makes its own in a field initializer and says what is wrong ({@code errors}); the template reads
 * {@link shown}, {@link invalid}, {@link describedBy} and {@link failure}, and {@code submit} begins with {@link begin}.
 */
export class FormChecks<Field extends string> {
  private readonly injector = inject(Injector);

  /** Whether a save was tried: what is wrong shows from then on. */
  readonly attempted = signal(false);
  /** What the server turned the save down for, when it was no field of the form's. */
  readonly failure = signal<MessageKey | null>(null);
  /**
   * A value that the server turned down for what it is, such as a user name that is taken or a current password that is wrong:
   * it stays wrong until another is typed, which the form's {@code errors} sees.
   */
  readonly taken = signal<string | null>(null);
  /** What is wrong, from the first try on. */
  readonly shown = computed<Partial<Record<Field, MessageKey>>>(() => (this.attempted() ? this.options.errors() : {}));

  /**
   * @param options.prefix what the ids of the boxes and of their messages begin with: {@code uf} for {@code uf-name} and {@code uf-name-err}
   * @param options.errors what is wrong with what is typed now, by field, in the words of the screen
   * @param options.form the form element, where the first wrong box is looked for
   * @param options.busy whether something is being changed: the form is neither sent nor given up while it is
   * @param options.closed what the form tells its owner when it is given up; none for a form that cannot be, such as a step that has to be taken
   */
  constructor(private readonly options: {
    prefix: string;
    errors: () => Partial<Record<Field, MessageKey>>;
    form: () => HTMLFormElement | undefined;
    busy: Signal<boolean>;
    closed?: OutputEmitterRef<void>;
  }) {}

  /** Whether a box is marked as wrong. */
  invalid(field: Field): true | null {
    return this.shown()[field] ? true : null;
  }

  /** The id of the message of a box that is wrong, for the box to point at. */
  describedBy(field: Field): string | null {
    return this.shown()[field] ? `${this.options.prefix}-${field}-err` : null;
  }

  /**
   * Begins a save. It does not go on while something is being changed; and not when something is wrong, which then shows,
   * with the cursor in the first wrong field. It takes the failure of the last try away.
   */
  begin(): boolean {
    if (this.options.busy()) return false;
    this.attempted.set(true);
    this.failure.set(null);
    if (Object.keys(this.options.errors()).length) {
      this.focusFirstError();
      return false;
    }
    return true;
  }

  /**
   * Gives the form up. Not while the store is changing something: a save that is on its way has an answer, which may be a
   * one-time value, that needs this form to be there to be shown, and the owner makes the screen over when it has it.
   */
  leave(): void {
    if (!this.options.busy()) this.options.closed?.emit();
  }

  /** Puts the cursor in the first field that is wrong, once its message is on the screen. */
  focusFirstError(): void {
    afterNextRender(() => this.options.form()?.querySelector<HTMLElement>('[aria-invalid="true"]')?.focus(), { injector: this.injector });
  }
}
