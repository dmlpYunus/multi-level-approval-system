import { Signal, computed, signal } from '@angular/core';

import { RowActions } from './row-actions';

/**
 * The panel that an admin screen opens in place above its list, one at a time: a form to add something or to change a
 * row, or what is handed over once. {@code P} is what the screen puts in a panel (the screen says which kind it is, and
 * the template draws it); the screen makes its own in a field initializer, beside its {@link RowActions}, and reads
 * {@link open} in its template. Whatever is open when the panel is closed, or replaced, or when something is handed over,
 * takes the question that was open in the rows with it, and the cursor goes back where it came from.
 *
 * The box of the panel carries {@code data-focus="panel"}, which is where a hand-over takes the cursor.
 */
export class OpenPanel<P> {
  /** The panel that is open, if one is. */
  readonly current = signal<P | null>(null);
  /** The panel as a list of one, so that a panel for another row is a new one (the template tracks it by its key), with nothing in it of the one before. */
  readonly open = computed(() => {
    const panel = this.current();
    return panel ? [panel] : [];
  });
  /** What opened the panel, which gets the cursor back when it closes. */
  private opener = 'add';

  /**
   * @param options.busy whether something is being changed: nothing is made over while it is
   * @param options.rows the rows beside the panel: a question that is open, and where the cursor goes back to
   */
  constructor(private readonly options: { busy: Signal<boolean>; rows: Pick<RowActions<string>, 'clear' | 'dropQuestion' | 'giveBackTheCursor'> }) {}

  /**
   * Opens a panel, which takes the question that was open and the message of the last action back. Not while something is
   * being changed. {@code opener} is the key of the button that asked for it, which gets the cursor back when it closes.
   */
  show(panel: P, opener: string): void {
    if (this.options.busy()) return;
    this.options.rows.clear();
    this.opener = opener;
    this.current.set(panel);
  }

  /** Closes the panel, and gives the cursor back to what opened it. A question that was open beside it is not asked any more. */
  close(): void {
    if (!this.current()) return;
    this.options.rows.dropQuestion();
    this.current.set(null);
    this.options.rows.giveBackTheCursor(this.opener);
  }

  /**
   * What is handed over replaces the panel and takes the cursor, where the admin reads it; it is not held back while
   * something is being changed, as the change may be the one that it answers. A question that was open beside it is not
   * asked any more. {@code opener}, if there is one, is what gets the cursor back when it closes.
   */
  handOver(panel: P, opener?: string): void {
    this.options.rows.dropQuestion();
    if (opener) this.opener = opener;
    this.current.set(panel);
    this.options.rows.giveBackTheCursor('panel');
  }
}
