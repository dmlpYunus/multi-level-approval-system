import { ChangeDetectionStrategy, Component, inject } from '@angular/core';

import { I18n } from '../../core/i18n/i18n.service';
import { ApproverStore, DECIDED_DAYS } from './approver.store';
import { DecisionsTable } from './decisions-table';

const DAYS = 30;

/** Every request I decided in the last thirty days. */
@Component({
  selector: 'g-decided-page',
  imports: [DecisionsTable],
  providers: [ApproverStore, { provide: DECIDED_DAYS, useValue: DAYS }],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (store.failed()) { <p class="g-error" role="alert">{{ i18n.t('common.error') }} <button type="button" class="g-btn-sm" (click)="store.load()">{{ i18n.t('common.retry') }}</button></p> }
    <g-decisions-table heading="nav.decisions" [loaded]="store.ready()" [decided]="store.decided()" [orders]="store.orders()" [users]="store.users()" />`,
  styles: `
    :host { display: block; min-width: 0; }
    @media (max-width: 720px) { :host { padding: 16px; } }
  `
})
export class DecidedPage {
  protected readonly i18n = inject(I18n);
  protected readonly store = inject(ApproverStore);
}
