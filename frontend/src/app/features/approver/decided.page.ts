import { ChangeDetectionStrategy, Component, inject } from '@angular/core';

import { I18n } from '../../core/i18n/i18n.service';
import { ApproverStore } from './approver.store';
import { DecisionsTable } from './decisions-table';

const DAYS = 30;

/** Every request I decided in the last thirty days. */
@Component({
  selector: 'g-decided-page',
  imports: [DecisionsTable],
  providers: [ApproverStore],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (store.failed()) { <p class="g-error" role="alert">{{ i18n.t('common.error') }} <button type="button" class="g-btn-sm" (click)="store.load()">{{ i18n.t('common.retry') }}</button></p> }
    <g-decisions-table heading="nav.decisions" [loaded]="store.ready()" [decided]="store.decided()" [orders]="store.orders()" [users]="store.users()" />`,
  styles: `:host { display: block; min-width: 0; }`
})
export class DecidedPage {
  protected readonly i18n = inject(I18n);
  protected readonly store = inject(ApproverStore);
  constructor() {
    this.store.decidedSince = new Date(Date.now() - DAYS * 24 * 3600 * 1000);
    void this.store.load();
  }
}
