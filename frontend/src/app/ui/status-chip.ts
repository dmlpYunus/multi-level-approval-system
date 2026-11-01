import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import { OrderStatus } from '../api/models';
import { I18n } from '../core/i18n/i18n.service';
import { MessageKey } from '../core/i18n/tr';

export type ChipStatus = OrderStatus | 'AUTO';

const ICONS: Record<ChipStatus, string> = {
  PENDING_APPROVAL: 'pi-clock', APPROVED: 'pi-check', AUTO: 'pi-check', REJECTED: 'pi-times',
  EXPIRED: 'pi-hourglass', CANCELLED: 'pi-minus-circle', EXECUTED: 'pi-check-circle', FAILED: 'pi-exclamation-circle'
};

/** An approver sees an order approved without approval (level 0) as automatic; a trader never gets the level. */
export function chipStatusOf(order: { status: OrderStatus; level?: number }): ChipStatus {
  return order.status === 'APPROVED' && order.level === 0 ? 'AUTO' : order.status;
}

/** One filled treatment per outcome; a rejection is the only solid fill. */
@Component({
  selector: 'g-status-chip',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `<span class="chip" [class]="'chip st-' + status()"><i class="pi" [class]="icon()" aria-hidden="true"></i>{{ text() }}<ng-content /></span>`,
  styles: `
    .chip { display: inline-flex; align-items: center; gap: 5px; padding: 1px 8px 1px 6px; border-radius: 4px; font-weight: 600; font-size: 12.5px; line-height: 20px; white-space: nowrap; }
    .chip .pi { font-size: 11px; }
    .st-APPROVED { background: var(--g-ok-tint); color: var(--g-ok); }
    .st-AUTO { background: var(--g-leaf); color: var(--g-ok); box-shadow: inset 0 0 0 1px var(--g-ok); }
    .st-REJECTED { background: var(--g-no); color: var(--g-white); }
    .st-EXPIRED { background: var(--g-warn-tint); color: var(--g-warn); box-shadow: inset 0 0 0 1px var(--g-warn); }
    .st-CANCELLED { background: var(--g-rule-soft); color: var(--g-ink); }
    .st-PENDING_APPROVAL { background: var(--g-acc-tint); color: var(--g-acc); }
    .st-EXECUTED { background: var(--g-ok-tint); color: var(--g-ok); box-shadow: inset 0 0 0 1px var(--g-ok); }
    .st-FAILED { background: var(--g-no-tint); color: var(--g-no); box-shadow: inset 0 0 0 1px var(--g-no); }
  `
})
export class StatusChip {
  private readonly i18n = inject(I18n);
  readonly status = input.required<ChipStatus>();
  /** Replaces the status name, for "Onay" / "Ret" style labels. */
  readonly label = input<string>();
  protected readonly icon = computed(() => ICONS[this.status()]);
  protected readonly text = computed(() => this.label() ?? this.i18n.t(`status.${this.status()}` as MessageKey));
}
