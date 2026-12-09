import { NgTemplateOutlet } from '@angular/common';
import { ChangeDetectionStrategy, Component, ElementRef, Injector, afterNextRender, computed, inject, input, output, signal } from '@angular/core';

import { ApprovalView, OrderView, RequesterContext, UserSummary } from '../../api/models';
import { I18n } from '../../core/i18n/i18n.service';
import { MessageKey } from '../../core/i18n/tr';
import { media } from '../../core/media';
import { isOrder } from '../../core/subject';
import { AmountBlock } from '../../ui/amount-block';
import { Countdown } from '../../ui/countdown';
import { CounterfoilStrip } from '../../ui/counterfoil-strip';
import { LevelBadge } from '../../ui/level-badge';
import { OrderDetail } from '../../ui/order-detail';
import { PersonCard } from '../../ui/person-card';
import { PersonProfile } from '../../ui/person-profile';
import { RequestFacts } from '../../ui/request-facts';
import { RuleValue } from '../../ui/rule-value';
import { Signals } from '../../ui/signals';
import { StatusChip } from '../../ui/status-chip';
import { DecisionPanel } from './decision-panel';

/** A short, readable reference for a request id. */
export function shortRef(id: string): string {
  return id.replace(/-/g, '').slice(0, 6).toUpperCase();
}

/**
 * The spread: the requester's counterfoil, a perforation, and the request's leaf with the decision.
 * A request that is not an order has no order history to set beside it: its counterfoil is the requester alone, and
 * its leaf carries a card with what the sending system says about it.
 * Its spread is one column (the card above, the details below), where an order's is two.
 * On a phone the leaf comes first and the decision sits in a bar fixed to the bottom.
 */
@Component({
  selector: 'g-request-spread',
  imports: [NgTemplateOutlet, AmountBlock, Countdown, CounterfoilStrip, LevelBadge, OrderDetail, PersonCard, PersonProfile, RequestFacts, RuleValue, Signals, StatusChip, DecisionPanel],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './request-spread.html',
  styleUrl: './request-spread.css'
})
export class RequestSpread {
  protected readonly i18n = inject(I18n);

  readonly approval = input.required<ApprovalView>();
  readonly order = input<OrderView | null>(null);
  readonly context = input<RequesterContext | null>(null);
  readonly users = input<Record<string, UserSummary>>({});
  readonly phone = input(false);
  /** An admin sees every vote and acts through the projected controls instead of deciding. */
  readonly admin = input(false);
  /** The request id of each order that has a request in the queue, by order id, so the other pending orders can be opened. */
  readonly openable = input<Map<string, string>>(new Map());
  readonly opened = output<string>();

  private readonly host = inject(ElementRef<HTMLElement>);
  private readonly injector = inject(Injector);
  /** Below a laptop width the ten stubs no longer fit beside the leaf, so the strip scrolls to the request. */
  protected readonly narrow = media('(max-width: 1180px)');
  protected readonly profileOpen = signal(false);
  protected readonly pickedId = signal<string | null>(null);
  protected readonly listOpen = signal(false);

  /** Only an order has a counterfoil and a profile to open; it is one even while its data has not loaded. */
  protected readonly aboutOrder = computed(() => isOrder(this.approval().subject));
  protected readonly pending = computed(() => this.approval().status === 'PENDING_APPROVAL');
  protected readonly ref = computed(() => shortRef(this.approval().id));
  protected readonly requester = computed(() => {
    // the lookup can miss (the requester is not among the users the screen knows), whatever the record type says
    const listed = this.users()[this.approval().requesterId] as UserSummary | undefined;
    return this.context()?.requester ?? listed ?? null;
  });
  protected readonly signals = computed(() => this.context()?.signals ?? []);
  protected readonly cautious = computed(() => this.signals().some(s => s.tone === 'warn'));
  protected readonly strongest = computed(() => this.signals().find(s => s.tone === 'warn') ?? this.signals().at(0) ?? null);
  protected readonly rest = computed(() => this.signals().filter(s => s !== this.strongest()));
  protected readonly recent = computed(() => this.context()?.recent ?? []);
  protected readonly shownRecent = computed(() => (this.phone() ? this.recent().slice(0, 5) : this.recent()));
  protected readonly picked = computed(() => this.recent().find(o => o.id === this.pickedId()) ?? null);
  protected readonly others = computed(() => this.context()?.otherPending ?? []);
  /** Every order the requester has waiting: this one, once it has loaded, and the others. */
  protected readonly pendingOrders = computed(() => {
    const order = this.order();
    return order ? [order, ...this.others()] : this.others();
  });
  protected readonly leaf = computed(() => ({
    amount: this.order()?.amount ?? 0,
    date: this.i18n.day(this.approval().submittedAt),
    symbol: this.order()?.symbol ?? '',
    side: this.order()?.side ?? 'BUY',
    label: this.approval().status === 'PENDING_APPROVAL' ? this.i18n.t('strip.awaiting') : this.i18n.t(`status.${this.approval().status}` as MessageKey)
  }));

  protected voteOf(approverId: string) {
    return this.approval().votes?.find(v => v.approverId === approverId) ?? null;
  }

  protected pick(order: OrderView): void {
    this.pickedId.set(this.pickedId() === order.id ? null : order.id);
  }

  /** Closing a disclosure puts focus back on the control that opened it. */
  protected closeProfile(): void {
    this.profileOpen.set(false);
    this.refocus(`[aria-controls="profile-${this.ref()}"]`);
  }

  protected closeOrder(): void {
    this.pickedId.set(null);
    this.refocus(`[aria-controls="order-${this.ref()}"][aria-expanded]`);
  }

  private refocus(selector: string): void {
    afterNextRender(() => (this.host.nativeElement.querySelector(selector) as HTMLElement | null)?.focus(), { injector: this.injector });
  }

  /** The requester's other order with less time left than this one, if any. */
  protected readonly soonest = computed(() => this.others()
    .filter(o => this.sooner(o) && this.openable().has(o.id))
    .sort((a, b) => (a.decideBy! < b.decideBy! ? -1 : 1))[0] ?? null);

  protected sooner(other: OrderView): boolean {
    return !!other.decideBy && other.decideBy < this.approval().deadline;
  }
}
