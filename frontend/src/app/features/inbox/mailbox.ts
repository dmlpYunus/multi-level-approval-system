import { ChangeDetectionStrategy, Component, ElementRef, Injector, afterNextRender, computed, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';

import { InboxMessage } from '../../api/models';
import { MessageKey } from '../../core/i18n/tr';
import { Drawer } from './drawer';
import { Box } from './inbox.store';

/**
 * The test mailbox of the demo: the e-mails written for the person, the newest first, as a drawer on the right, and an
 * e-mail opened in place with its sender, recipient and text. Opening an e-mail reads it. The bar opens it from its icon.
 *
 * Focus is never left on what goes: opening an e-mail moves it to the way back to the inbox, and going back moves it to
 * the e-mail that was open.
 */
@Component({
  selector: 'g-mailbox',
  imports: [RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './inbox.css',
  template: `
    <dialog #dialog class="drawer" [attr.aria-labelledby]="titleId" (close)="closed()" (pointerdown)="pressed($event)" (click)="clicked($event)">
      <header>
        <h2 [id]="titleId">{{ i18n.t('inbox.mailbox') }}</h2>
        <button type="button" class="g-btn-sm" (click)="close()">{{ i18n.t('common.close') }}</button>
      </header>
      <div class="body">
        @if (store.isOpen('email')) {
          @if (mail(); as current) {
            <button type="button" class="back" (click)="back()"><i class="pi pi-arrow-left" aria-hidden="true"></i>{{ i18n.t('inbox.inbox') }}</button>
            <article class="mail">
              <header class="mail-meta">
                <h3>{{ current.subject }}</h3>
                <dl>
                  <div><dt>{{ i18n.t('inbox.from') }}</dt><dd>{{ current.from }}</dd></div>
                  <div><dt>{{ i18n.t('inbox.to') }}</dt><dd>{{ current.to }}</dd></div>
                </dl>
                <time [attr.datetime]="current.at">{{ i18n.day(current.at) }} {{ i18n.time(current.at) }}</time>
              </header>
              <div class="mail-brand">{{ i18n.t('app.name') }}</div>
              <div class="mail-body">
                <p class="text">{{ current.text }}</p>
                <a class="g-btn primary request" [routerLink]="current.link" (click)="openRequest()">{{ i18n.t(openLabel(current.link)) }}</a>
              </div>
            </article>
          } @else if (messages(); as list) {
            @if (list.length) {
              <ul class="mlist">
                @for (message of list; track message.id) {
                  <li>
                    <button type="button" class="mitem" [class.read]="message.read" [attr.data-id]="message.id" (click)="read(message)">
                      <span class="dot">@if (!message.read) {<span class="sr-only">{{ i18n.t('inbox.unreadMessage') }}</span>}</span>
                      <span class="from">{{ sender(message) }}</span>
                      <time [attr.datetime]="message.at">{{ i18n.day(message.at) }} {{ i18n.time(message.at) }}</time>
                      <span class="subj">{{ message.subject }}</span>
                    </button>
                  </li>
                }
              </ul>
            } @else {
              <p class="empty">{{ i18n.t('inbox.emptyMailbox') }}</p>
            }
          } @else if (store.failed('email')()) {
            <div class="failed">
              <p role="alert">{{ i18n.t('common.error') }}</p>
              <button type="button" class="g-btn-sm" (click)="store.load('email')">{{ i18n.t('common.retry') }}</button>
            </div>
          } @else {
            <p class="note">{{ i18n.t('common.loading') }}</p>
          }
        }
      </div>
    </dialog>`
})
export class Mailbox extends Drawer {
  protected readonly box: Box = 'email';
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef).nativeElement;
  private readonly injector = inject(Injector);
  protected readonly messages = this.store.list('email');
  /** The e-mail that is open, if one is. */
  private readonly openId = signal<string | null>(null);
  /** It is found in the list, so that a list that loads again, in the other language, shows it in that language too. */
  protected readonly mail = computed(() => this.messages()?.find(message => message.id === this.openId()) ?? null);

  /** The drawer always opens on the inbox. */
  override open(opener: HTMLElement): void {
    this.openId.set(null);
    super.open(opener);
  }

  protected read(message: InboxMessage): void {
    this.openId.set(message.id);
    void this.store.readEmail(message.id);
    this.focusOnceDrawn('.back');
  }

  protected back(): void {
    const id = this.openId();
    this.openId.set(null);
    this.focusOnceDrawn(`.mitem[data-id="${id}"]`);
  }

  /**
   * What the link of an e-mail opens, by where it goes: the request, for an approver, and for an admin the page that deals
   * with an alert, the pending requests or the audit trail.
   */
  protected openLabel(link: string): MessageKey {
    if (link === '/admin/audit') return 'inbox.openAudit';
    if (link === '/admin') return 'inbox.openPending';
    return 'inbox.openRequest';
  }

  /** The name of whoever sent it, without the address that the open e-mail shows: {@code Name <address>} is {@code Name}. */
  protected sender(message: InboxMessage): string {
    return message.from?.replace(/\s*<[^>]*>$/, '') || message.from || '';
  }

  private focusOnceDrawn(selector: string): void {
    afterNextRender(() => this.host.querySelector<HTMLElement>(selector)?.focus(), { injector: this.injector });
  }
}
