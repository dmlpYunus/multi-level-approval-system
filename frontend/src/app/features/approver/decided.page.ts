import { ChangeDetectionStrategy, Component, inject } from '@angular/core';

import { ApproverStore } from './approver.store';
import { DecisionsTable } from './decisions-table';

const DAYS = 30;

/** Every request I decided in the last thirty days. */
@Component({
  selector: 'g-decided-page',
  imports: [DecisionsTable],
  providers: [ApproverStore],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `<g-decisions-table heading="nav.decisions" [decided]="store.decided()" [orders]="store.orders()" [users]="store.users()" />`,
  styles: `:host { display: block; min-width: 0; }`
})
export class DecidedPage {
  protected readonly store = inject(ApproverStore);
  constructor() {
    this.store.decidedSince = new Date(Date.now() - DAYS * 24 * 3600 * 1000);
    void this.store.load();
  }
}
