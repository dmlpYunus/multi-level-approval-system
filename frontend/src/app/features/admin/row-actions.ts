import { ElementRef, Injector, Signal, afterNextRender, inject, runInInjectionContext, signal } from '@angular/core';

import { MessageKey } from '../../core/i18n/tr';
import { refusalText } from '../../core/refusal';
import { AdminCode } from './admin-code';

/** The question a screen has open: which action, for which row, is waiting to be finished. */
export type Question<Action extends string> = { id: string; action: Action };

/**
 * How the rows of an admin list are acted on, which the screens of users and of connected systems do alike:
 *
 * - an action that has a consequence asks once, in place, as the trader's İptal et does: its button gives way to the one
 *   that finishes it and the one that gives it up, and the cursor goes with it; one question is open at a time;
 * - an action that asks for the admin's one-time code asks for it in its question, whose field gets the cursor; the
 *   question stays open while the action is on its way, and after it when the server turns the code down, for the next
 *   code ({@link actWithCode});
 * - one thing is done at a time, so what answers finds the screen as it was ({@code busy});
 * - what the server turns an action down for is said in the words of this app, with the name of the row it was for, and
 *   the message goes when the next action starts;
 * - how an action ended is said to a reader of the screen, which cannot hear a row change;
 * - the cursor goes back to the button of the row, which the action may have replaced.
 *
 * A page makes its own, in a field initializer (it needs the page's element, where the buttons are looked for, and its
 * injector), and reads the signals in its template. The buttons carry their key in {@code data-focus}, and this is where
 * the keys are made.
 */
export class RowActions<Action extends string> {
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);

  /** The question that is open, if one is. One at a time on the page. */
  readonly confirming = signal<Question<Action> | null>(null);
  /** What the server turned the last action of a row down for, with the name of the row it was for. */
  readonly problem = signal<{ name: string; text: MessageKey } | null>(null);
  /** How the last action of a row ended, for a reader of the screen. */
  readonly announcement = signal('');
  private codeOfQuestion?: AdminCode;

  /**
   * @param options.busy whether something is being changed: nothing is asked or done until it is not
   * @param options.failure what an action is told as when the server names no reason this app has a text for
   * @param options.toggle the actions whose buttons are one place on a row (Kapat, and Yeniden aç, at once or asking
   * first), and so share a key; none where a screen has no such pair
   * @param options.codes the actions whose question asks for the admin's code
   */
  constructor(private readonly options: { busy: Signal<boolean>; failure: MessageKey; toggle?: readonly Action[]; codes?: readonly Action[] }) {}

  /**
   * The admin's code, for the question of an action that asks for one: one question is open at a time, so one code. Made
   * when first asked for, so that a screen with no such action needs nothing the code needs.
   */
  get code(): AdminCode {
    return (this.codeOfQuestion ??= runInInjectionContext(this.injector, () => new AdminCode('row-admin-code')));
  }

  /** The key of the button that starts an action, which gets the cursor back. The toggling actions share one: a row has the one or the other. */
  buttonOf(action: Action, id: string): string {
    return `${this.options.toggle?.includes(action) ? 'toggle' : action}-${id}`;
  }

  /** Whether the question of this action asks for the admin's code. */
  asksForCode(action: Action): boolean {
    return this.options.codes?.includes(action) ?? false;
  }

  /** Whether the question that is open is this action for this row. */
  isAsked(id: string, action: Action): boolean {
    const asked = this.confirming();
    return asked?.id === id && asked.action === action;
  }

  /** The key of the button that finishes an action, which gets the cursor when the question is asked. */
  finishKey(action: Action, id: string): string {
    return `finish-${action}-${id}`;
  }

  /**
   * Asks once before an action that has a consequence: its button gives way in place to the one that finishes it, which
   * gets the cursor; or, where the action asks for the admin's code, to the code field, which gets it, with an empty box.
   */
  ask(id: string, action: Action): void {
    if (this.options.busy()) return;
    this.confirming.set({ id, action });
    if (this.asksForCode(action)) {
      this.code.clear();
      afterNextRender(() => this.host.nativeElement.querySelector<HTMLElement>(`#${this.code.id}`)?.focus(), { injector: this.injector });
    } else {
      this.giveBackTheCursor(this.finishKey(action, id));
    }
  }

  /** Gives the question up, and the cursor back to the button that asked it. */
  back(id: string, action: Action): void {
    this.confirming.set(null);
    this.giveBackTheCursor(this.buttonOf(action, id));
  }

  /** The screen goes on to something else, whether a form or what a form handed over: a question that was open is not asked any more. */
  dropQuestion(): void {
    this.confirming.set(null);
  }

  /** Something new starts: the question that was open is not asked any more, and the message of the last action goes. */
  clear(): void {
    this.confirming.set(null);
    this.problem.set(null);
  }

  /**
   * Does something to a row, one thing at a time. The message of the one before is gone; what the server turns it down
   * for is said in the words of this app, with {@code name}; and the cursor goes back to {@code button}, which the action
   * may have replaced, unless the action took it somewhere (a {@code cursorBack} of false) and did not fail.
   */
  async act(name: string, button: string, action: () => Promise<void>, cursorBack = true): Promise<void> {
    if (this.options.busy()) return;
    this.clear();
    let failed = false;
    try {
      await action();
    } catch (e) {
      failed = true;
      this.problem.set({ name, text: refusalText(e, this.options.failure) });
    }
    if (failed || cursorBack) this.giveBackTheCursor(button);
  }

  /**
   * Does what the question that is open finishes, with the admin's code that is typed in it: nothing while the code is
   * not six digits. The question stays open while it is on its way, and after it when the server turns the code down,
   * which is told under the field, whose box takes the next code and gets the cursor. Otherwise it ends as {@link act}
   * does: the question goes, a failure is told with {@code name}, and the cursor goes back to {@code button}.
   */
  async actWithCode(name: string, button: string, action: (code: string) => Promise<void>, cursorBack = true): Promise<void> {
    if (this.options.busy() || !this.code.complete()) return;
    const asked = this.confirming();
    this.problem.set(null);
    this.code.begin();
    let failed = false;
    try {
      await action(this.code.value());
      this.code.used();
    } catch (e) {
      if (this.code.failed(e)) return;
      failed = true;
      this.problem.set({ name, text: refusalText(e, this.options.failure) });
    }
    if (this.confirming() === asked) this.confirming.set(null);
    if (failed || cursorBack) this.giveBackTheCursor(button);
  }

  /** Puts the cursor on the button with this key, once the screen has drawn it. */
  giveBackTheCursor(button: string): void {
    afterNextRender(() => this.host.nativeElement.querySelector<HTMLElement>(`[data-focus="${button}"]`)?.focus(), { injector: this.injector });
  }
}
