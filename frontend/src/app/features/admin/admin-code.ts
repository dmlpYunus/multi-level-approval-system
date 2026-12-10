import { ElementRef, Injector, afterNextRender, computed, inject, signal } from '@angular/core';

import { Role } from '../../api/models';
import { CodeRefusal, codeRefusalOf, codeRefusalText } from '../../core/code-problem';
import { DemoCode } from '../../core/demo-code';
import { I18n } from '../../core/i18n/i18n.service';
import { CODE_LENGTH } from '../../ui/code-field';

/** Whether adding a person of this role, or opening their closed account again, asks for the admin's code: an approver's or an admin's does. */
export function roleAsksForCode(role: Role): boolean {
  return role === 'APPROVER' || role === 'ADMIN';
}

/**
 * The admin's one-time code, for the changes that ask for it: adding an approver or an admin and opening the account of
 * one again, resetting a password or a phone, a level's rule, connecting a system, renewing its key and opening a closed
 * one again. It is what the bypass does with its code, for a form or for the question of a row: what is typed in the code
 * field, and why the server turned the last code down, with until when code entry is closed, which is told under the
 * field until the next try. A code that was turned down or used is not kept, and the cursor goes back to the field for
 * the next one; a code that came while code entry is closed is kept.
 * After a try, however it ended, the demo is asked for its code again: the next one if this one was used.
 *
 * A form or a page makes its own in a field initializer (it needs the element the field is in, and its injector), with
 * the id of the field's box.
 */
export class AdminCode {
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);
  private readonly demo = inject(DemoCode);
  private readonly i18n = inject(I18n);

  /** The digits typed, six at the most. */
  readonly value = signal('');
  /** Why the server turned the last code down, if it did, and until when code entry is closed. */
  readonly problem = signal<CodeRefusal | null>(null);
  /** The words of {@link problem}, in the language of the screen; null without one. */
  readonly problemText = computed<string | null>(() => {
    const refusal = this.problem();
    return refusal ? codeRefusalText(this.i18n, refusal) : null;
  });
  /** Whether the code is whole: six digits. */
  readonly complete = computed(() => this.value().length === CODE_LENGTH);

  /** @param id the id of the box of the code field, where the cursor goes after a code the server turned down */
  constructor(readonly id: string) {}

  /** An empty box and nothing said of a code, as for a question asked again: what a try left is of no use to the next. */
  clear(): void {
    this.value.set('');
    this.problem.set(null);
  }

  /**
   * Whether the field is marked: the server turned the last code down, or {@code checked} (the form's own check of the
   * code, which a form passes as what it says is wrong with it) is something.
   */
  invalid(checked: unknown = null): boolean {
    return !!checked || this.problem() !== null;
  }

  /** A try begins: what was said of the last code goes. */
  begin(): void {
    this.problem.set(null);
  }

  /** A try went through: the code is used up, so the demo is asked for its next one, which another field on the page shows. */
  used(): void {
    this.demo.refresh();
  }

  /**
   * Reads the failure of a try: true when the server turned the code down, which is then told, with the box emptied
   * (unless code entry is closed) and the cursor in it; false for any other failure, which the caller tells its own way.
   */
  failed(error: unknown): boolean {
    this.demo.refresh();
    const refusal = codeRefusalOf(error);
    if (!refusal) return false;
    this.problem.set(refusal);
    if (refusal.problem !== 'locked') this.value.set('');
    afterNextRender(() => this.host.nativeElement.querySelector<HTMLElement>(`#${this.id}`)?.focus(), { injector: this.injector });
    return true;
  }
}
