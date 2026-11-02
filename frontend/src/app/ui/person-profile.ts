import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';

import { OrderView, UserSummary } from '../api/models';
import { I18n } from '../core/i18n/i18n.service';
import { MessageKey } from '../core/i18n/tr';
import { ChipStatus, StatusChip, chipStatusOf } from './status-chip';

const ORDER: ChipStatus[] = ['EXECUTED', 'APPROVED', 'AUTO', 'FAILED', 'REJECTED', 'EXPIRED', 'CANCELLED'];

/** The person behind a request: account, habits and how their last orders ended. */
@Component({
  selector: 'g-person-profile',
  imports: [StatusChip],
  changeDetection: ChangeDetectionStrategy.OnPush,
  styleUrl: './disclosure.css',
  template: `
    <div class="panel" role="region" [attr.aria-label]="user().displayName">
      <div class="head">
        <h4>{{ user().displayName }}</h4>
        <button type="button" class="close" (click)="closed.emit()">{{ i18n.t('common.close') }}</button>
      </div>
      <div class="cols">
        <dl>
          <dt>{{ i18n.t('profile.username') }}</dt><dd>{{ user().username }}</dd>
          <dt>{{ i18n.t('profile.role') }}</dt><dd>{{ i18n.t(roleKey()) }}</dd>
          <dt>{{ i18n.t('profile.since') }}</dt><dd>{{ i18n.month(user().memberSince) }}</dd>
          <dt>{{ i18n.t('profile.pending') }}</dt>
          <dd>{{ pending().length }}@for (p of pending(); track p.id) {{{ $first ? ': ' : ', ' }}{{ p.symbol }} {{ i18n.t(p.side === 'BUY' ? 'side.BUY' : 'side.SELL') }}}</dd>
        </dl>
        <dl>
          @if (average() !== null) { <dt>{{ i18n.t('profile.average') }}</dt><dd>{{ i18n.money(average()!) }}</dd> }
          @if (largest(); as big) { <dt>{{ i18n.t('profile.largest') }}</dt><dd>{{ i18n.money(big.amount) }} <span class="g-mut">{{ big.symbol }}, {{ i18n.day(big.createdAt) }}</span></dd> }
          <dt>{{ i18n.t('profile.buySell') }}</dt><dd>{{ buys() }} / {{ recent().length - buys() }}</dd>
          <dt>{{ i18n.t('profile.frequent') }}</dt><dd>{{ frequent() || i18n.t('common.none') }}</dd>
        </dl>
        <div>
          <h5>{{ recent().length === 1 ? i18n.t('profile.outcomesOne') : i18n.t('profile.outcomes', { n: recent().length }) }}</h5>
          <ul class="tally">
            @for (t of tally(); track t.status) { <li><g-status-chip [status]="t.status"> {{ t.count }}</g-status-chip></li> }
          </ul>
        </div>
      </div>
      <p class="cap">{{ i18n.t('profile.fullHistory') }}</p>
    </div>`
})
export class PersonProfile {
  protected readonly i18n = inject(I18n);
  readonly user = input.required<UserSummary>();
  /** Settled orders, newest first. */
  readonly recent = input.required<OrderView[]>();
  /** Every order still waiting, this request included. */
  readonly pending = input.required<OrderView[]>();
  readonly average = input<number | null>(null);
  readonly closed = output<void>();

  protected readonly largest = computed(() => this.recent().reduce<OrderView | null>((a, b) => (!a || b.amount > a.amount ? b : a), null));
  protected readonly buys = computed(() => this.recent().filter(o => o.side === 'BUY').length);
  protected readonly frequent = computed(() => {
    const counts = new Map<string, number>();
    this.recent().forEach(o => counts.set(o.symbol, (counts.get(o.symbol) ?? 0) + 1));
    return [...counts].filter(([, n]) => n > 1).sort((a, b) => b[1] - a[1]).map(([s, n]) => `${s} (${n})`).join(', ');
  });
  protected readonly tally = computed(() => ORDER
    .map(status => ({ status, count: this.recent().filter(o => chipStatusOf(o) === status).length }))
    .filter(t => t.count > 0));

  protected roleKey(): MessageKey {
    return this.user().role === 'TRADER' ? 'role.TRADER' : this.user().role === 'ADMIN' ? 'role.ADMIN' : 'login.asApprover';
  }
}
