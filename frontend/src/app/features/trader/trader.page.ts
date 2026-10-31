import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';

import { OrderView } from '../../api/models';
import { I18n } from '../../core/i18n/i18n.service';
import { NewOrder } from './new-order';
import { OrderHistory } from './order-history';
import { PendingOrders } from './pending-orders';
import { TraderStore } from './trader.store';

@Component({
  selector: 'g-trader-page',
  imports: [NewOrder, PendingOrders, OrderHistory],
  providers: [TraderStore],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <h1 class="title">{{ i18n.t('nav.orders') }}</h1>
    @if (store.failed()) { <p class="error" role="alert">{{ i18n.t('common.error') }} <button type="button" class="g-btn-sm" (click)="store.load()">{{ i18n.t('common.retry') }}</button></p> }
    <g-new-order (placed)="select($event)" />
    <div class="row">
      <g-pending-orders [selectedId]="selectedId()" (selectedIdChange)="selectedId.set($event)" />
      <g-order-history (placed)="select($event)" />
    </div>`,
  styles: `
    :host { display: grid; gap: 20px; }
    .title { margin-bottom: -6px; }
    .row { display: grid; grid-template-columns: minmax(0, 1.05fr) minmax(0, 1fr); gap: 20px; align-items: start; }
    .error { display: flex; align-items: center; gap: 12px; padding: 8px 12px; background: var(--g-no-tint); color: var(--g-no); border-radius: 4px; font-weight: 600; }
    @media (max-width: 1100px) { .row { grid-template-columns: 1fr; } }
    @media (max-width: 720px) { :host { padding: 16px; } }
  `
})
export class TraderPage {
  protected readonly i18n = inject(I18n);
  protected readonly store = inject(TraderStore);
  protected readonly selectedId = signal<string | null>(null);

  protected select(order: OrderView): void {
    if (order.status === 'PENDING_APPROVAL') this.selectedId.set(order.id);
  }
}
