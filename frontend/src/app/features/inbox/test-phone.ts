import { ChangeDetectionStrategy, Component, computed, inject } from '@angular/core';
import { RouterLink } from '@angular/router';

import { Clock } from '../../core/clock.service';
import { Drawer } from './drawer';
import { Box } from './inbox.store';

/**
 * The test phone of the demo: the SMS written for the person, the newest first, as cards on a phone's screen under its time
 * and date, in a drawer on the right. A card opens its request. Opening the phone reads every message on it. The bar opens
 * it from its icon.
 */
@Component({
  selector: 'g-test-phone',
  imports: [RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './inbox.css',
  template: `
    <dialog #dialog class="drawer" [attr.aria-labelledby]="titleId" (close)="closed()" (pointerdown)="pressed($event)" (click)="clicked($event)">
      <header>
        <h2 [id]="titleId">{{ i18n.t('inbox.phone') }}</h2>
        <button type="button" class="g-btn-sm" (click)="close()">{{ i18n.t('common.close') }}</button>
      </header>
      <div class="body">
        @if (store.isOpen('sms')) {
          @if (messages(); as list) {
            <div class="phone">
              <div class="ph-time">{{ time() }}</div>
              <div class="ph-date">{{ date() }}</div>
              <div class="ph-list">
                @for (message of list; track message.id) {
                  <a class="ph-n" [routerLink]="message.link" (click)="openRequest()">
                    <span class="ph-top"><span>{{ i18n.t('inbox.messages') }}</span><time [attr.datetime]="message.at">{{ i18n.day(message.at) }} {{ i18n.time(message.at) }}</time></span>
                    <span class="ph-text">{{ message.text }}</span>
                  </a>
                } @empty {
                  <p class="ph-empty">{{ i18n.t('inbox.emptyPhone') }}</p>
                }
              </div>
            </div>
          } @else if (store.failed('sms')()) {
            <div class="failed">
              <p role="alert">{{ i18n.t('common.error') }}</p>
              <button type="button" class="g-btn-sm" (click)="store.load('sms')">{{ i18n.t('common.retry') }}</button>
            </div>
          } @else {
            <p class="note">{{ i18n.t('common.loading') }}</p>
          }
        }
      </div>
    </dialog>`
})
export class TestPhone extends Drawer {
  protected readonly box: Box = 'sms';
  private readonly clock = inject(Clock);
  protected readonly messages = this.store.list('sms');

  /** The phone's own clock, which ticks while the drawer is open. */
  protected readonly time = computed(() => this.i18n.time(this.clock.now()));
  protected readonly date = computed(() =>
    new Intl.DateTimeFormat(this.i18n.locale(), { day: 'numeric', month: 'long', weekday: 'long' }).format(this.clock.now()));
}
