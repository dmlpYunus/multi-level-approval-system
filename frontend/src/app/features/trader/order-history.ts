import { ChangeDetectionStrategy, Component, inject, output, signal } from '@angular/core';
import { TableModule } from 'primeng/table';

import { OrderView } from '../../api/models';
import { trackById } from '../../core/track';
import { I18n } from '../../core/i18n/i18n.service';
import { media } from '../../core/media';
import { StatusChip } from '../../ui/status-chip';
import { TraderStore } from './trader.store';

/** The last ten settled orders with their status; an expired one can be sent again. */
@Component({
  selector: 'g-order-history',
  imports: [TableModule, StatusChip],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <section class="g-panel" aria-labelledby="hist-h">
      <header><h2 id="hist-h">{{ i18n.t('trader.history') }}</h2><span class="aside">{{ i18n.t('trader.lastTen') }}</span></header>
      @if (store.settled().length && phone()) {
        <ul class="rows">
          @for (o of store.settled(); track o.id) {
            <li><span class="g-mut">{{ i18n.day(o.createdAt) }}</span><span><b>{{ o.symbol }}</b> {{ i18n.t(o.side === 'BUY' ? 'side.BUY' : 'side.SELL') }}</span><span class="amt">{{ i18n.money(o.amount) }}</span>
              <span class="st"><g-status-chip [status]="o.status" />@if (resendable(o)) { <button type="button" class="g-btn-sm" [disabled]="resending() === o.id" (click)="resend(o)">{{ i18n.t('trader.resend') }}<span class="sr-only"> {{ o.symbol }}</span></button>@if (resendFailed() === o.id) { <span class="fail" role="alert">{{ i18n.t('trader.sendFailed') }}</span> } }</span></li>
          }
        </ul>
      } @else if (store.settled().length) {
        <p-table [rowTrackBy]="trackById" [value]="store.settled()" dataKey="id" styleClass="g-table" [resizableColumns]="true" columnResizeMode="expand" [tableStyle]="{ 'table-layout': 'fixed' }">
          <ng-template #header>
            <tr>
              <th pResizableColumn style="width: 70px">{{ i18n.t('col.date') }}</th>
              <th pResizableColumn style="width: 110px">{{ i18n.t('col.order') }}</th>
              <th pResizableColumn class="num" style="width: 132px">{{ i18n.t('col.amount') }}</th>
              <th pResizableColumn style="width: 130px">{{ i18n.t('col.status') }}</th>
              <th style="width: 140px"><span class="sr-only">{{ i18n.t('col.action') }}</span></th>
            </tr>
          </ng-template>
          <ng-template #body let-o>
            <tr>
              <td>{{ i18n.day(o.createdAt) }}</td>
              <td><b>{{ o.symbol }}</b> {{ i18n.t(o.side === 'BUY' ? 'side.BUY' : 'side.SELL') }}</td>
              <td class="num">{{ i18n.money(o.amount) }}</td>
              <td><g-status-chip [status]="o.status" /></td>
              <td>@if (resendable(o)) {
                <button type="button" class="g-btn-sm" [disabled]="resending() === o.id" (click)="resend(o)">{{ i18n.t('trader.resend') }}<span class="sr-only"> {{ o.symbol }}</span></button>
                @if (resendFailed() === o.id) { <span class="fail" role="alert">{{ i18n.t('trader.sendFailed') }}</span> }
              }</td>
            </tr>
          </ng-template>
        </p-table>
      } @else if (store.ready()) {
        <p class="empty">{{ i18n.t('trader.noHistory') }}</p>
      }
    </section>`,
  styles: `
    :host { display: block; min-width: 0; }
    .rows { list-style: none; margin: 0; padding: 0; border-top: 1px solid var(--g-rule); }
    .rows li { display: grid; grid-template-columns: 54px 1fr auto; gap: 4px 8px; align-items: center; padding: 8px 16px; border-bottom: 1px solid var(--g-rule-soft); font-size: 13px; }
    .rows .amt { text-align: right; font-weight: 600; }
    .fail { color: var(--g-no); font-weight: 600; font-size: 12.5px; }
    .rows .st { grid-column: 2 / 4; display: flex; align-items: center; gap: 8px; }
  `
})
export class OrderHistory {
  protected readonly trackById = trackById;
  protected readonly i18n = inject(I18n);
  protected readonly store = inject(TraderStore);
  readonly placed = output<OrderView>();
  protected readonly resending = signal<string | null>(null);
  /** The order whose sending again was refused or lost. */
  protected readonly resendFailed = signal<string | null>(null);
  protected readonly phone = media('(max-width: 720px)');

  /** An order that never ran can be sent again as a new one. */
  protected resendable(order: OrderView): boolean {
    return order.status === 'EXPIRED' || order.status === 'FAILED';
  }

  protected async resend(order: OrderView): Promise<void> {
    this.resending.set(order.id);
    this.resendFailed.set(null);
    try {
      this.placed.emit(await this.store.place({ symbol: order.symbol, side: order.side, quantity: order.quantity, price: order.price }));
    } catch {
      this.resendFailed.set(order.id);
    } finally {
      this.resending.set(null);
    }
  }
}
