import { Directive, ElementRef, inject, viewChild } from '@angular/core';

import { I18n } from '../../core/i18n/i18n.service';
import { Box, InboxStore } from './inbox.store';

/**
 * What the mailbox and the phone have alike: a native modal {@code <dialog>} on the right of the screen, which the bar opens
 * from an icon. The browser brings the focus trap, Escape and a page that is inert behind it. A screen's template holds the
 * dialog as {@code #dialog}, with {@code (close)="closed()"}, {@code (pointerdown)="pressed($event)"} and
 * {@code (click)="clicked($event)"}.
 *
 * Focus goes back to the icon that opened the drawer, which the bar hands over: the browser would do that itself, but not
 * after a press in the browsers that do not focus a button that was pressed. Opening a request is the one way out that
 * leaves it elsewhere: focus goes to the main, as a toast's does, and the page that opens decides from there.
 */
@Directive()
export abstract class Drawer {
  /** The box this drawer shows. */
  protected abstract readonly box: Box;
  protected readonly store = inject(InboxStore);
  protected readonly i18n = inject(I18n);
  private readonly dialog = viewChild.required<ElementRef<HTMLDialogElement>>('dialog');
  private opener: HTMLElement | null = null;
  private pressedOnBackdrop = false;

  protected get titleId(): string {
    return `inbox-${this.box}-title`;
  }

  /** Opens the drawer, and loads what it shows. {@code opener} is the icon that was pressed, and has focus again when it closes. */
  open(opener: HTMLElement): void {
    const dialog = this.dialog().nativeElement;
    if (dialog.open) return;
    this.opener = opener;
    this.store.show(this.box);
    dialog.showModal();
  }

  protected close(): void {
    this.dialog().nativeElement.close();
  }

  /** The dialog is closed, by Escape, by the button or by a press on the backdrop. */
  protected closed(): void {
    this.store.hide(this.box);
    this.opener?.focus();
    this.opener = null;
  }

  /** A link to a request was followed: the drawer closes, and focus is on the main and not on the icon. */
  protected openRequest(): void {
    this.opener = null;
    this.close();
    document.querySelector<HTMLElement>('main')?.focus();
  }

  /** The backdrop is the dialog itself: a press began on it, and not on something in the drawer. */
  protected pressed(event: Event): void {
    this.pressedOnBackdrop = event.target === this.dialog().nativeElement;
  }

  /** A press that began and ended on the backdrop closes the drawer; one that began in it, as a selection of text does, does not. */
  protected clicked(event: Event): void {
    if (this.pressedOnBackdrop && event.target === this.dialog().nativeElement) this.close();
    this.pressedOnBackdrop = false;
  }
}
