import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';

import { OrderView } from '../api/models';
import { I18n } from '../core/i18n/i18n.service';
import { MessageKey } from '../core/i18n/tr';
import { LevelBadge } from './level-badge';
import { StatusChip, chipStatusOf } from './status-chip';

/** One past order, opened from the counterfoil. Who voted on it stays out; the outcome and its numbers show. */
@Component({
  selector: 'g-order-detail',
  imports: [StatusChip, LevelBadge],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './disclosure.css',
  template: `
    <div class="panel" role="region" [attr.aria-label]="order().symbol">
      <div class="head">
        <h4>{{ order().symbol }} {{ i18n.t(order().side === 'BUY' ? 'sideNoun.BUY' : 'sideNoun.SELL') }}</h4>
        <span class="g-mut">{{ i18n.day(order().createdAt) }} {{ i18n.time(order().createdAt) }}</span>
        <g-status-chip [status]="status()" />
        <button type="button" class="close" (click)="closed.emit()">{{ i18n.t('common.close') }}</button>
      </div>
      <div class="cols">
        <dl>
          <dt>{{ i18n.t('detail.qtyPrice') }}</dt><dd>{{ i18n.number(order().quantity) }} × {{ i18n.money(order().price) }}</dd>
          <dt>{{ i18n.t('detail.amount') }}</dt><dd><b>{{ i18n.money(order().amount) }}</b></dd>
          @if (average()) { <dt>{{ i18n.t('detail.ratio') }}</dt><dd>{{ i18n.number(order().amount / average()!, 1) }}×</dd> }
          @if (order().level !== undefined) { <dt>{{ i18n.t('detail.level') }}</dt><dd><g-level-badge [level]="order().level!" /></dd> }
        </dl>
        <dl>
          <dt>{{ i18n.t('detail.order') }}</dt><dd>{{ i18n.t(outcome()) }}</dd>
          @if (order().level === 0) { <dt>{{ i18n.t('detail.approval') }}</dt><dd>{{ i18n.t('detail.notNeeded') }}</dd> }
          @else if (minutes() !== null) {
            <dt>{{ i18n.t(order().status === 'CANCELLED' ? 'detail.cancelledAfter' : order().status === 'EXPIRED' ? 'detail.limit' : 'detail.took') }}</dt><dd>{{ i18n.t('common.minutes', { n: minutes()! }) }}</dd>
          }
        </dl>
      </div>
    </div>`
})
export class OrderDetail {
  protected readonly i18n = inject(I18n);
  readonly order = input.required<OrderView>();
  readonly average = input<number | null>(null);
  readonly closed = output<void>();

  protected readonly status = computed(() => chipStatusOf(this.order()));
  /** What became of the order at the exchange, or that it never went there. */
  protected readonly outcome = computed<MessageKey>(() => {
    switch (this.order().status) {
      case 'EXECUTED': return 'detail.executed';
      case 'FAILED': return 'detail.failed';
      case 'APPROVED': return 'detail.sent';
      default: return 'detail.notSent';
    }
  });
  protected readonly minutes = computed(() => {
    const o = this.order();
    return o.closedAt ? Math.round((new Date(o.closedAt).getTime() - new Date(o.createdAt).getTime()) / 60000) : null;
  });
}
