import { HttpErrorResponse } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, ElementRef, Injector, afterNextRender, computed, inject, input, signal, viewChild } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { firstValueFrom } from 'rxjs';

import { ApprovalView, OrderView, UserSummary } from '../../api/models';
import { Api } from '../../core/api.service';
import { Auth } from '../../core/auth/auth.service';
import { I18n } from '../../core/i18n/i18n.service';
import { isOrder } from '../../core/subject';
import { StatusChip } from '../../ui/status-chip';
import { ApproverStore } from './approver.store';

type Verdict = 'approve' | 'reject';

/**
 * Decide once: choose, see the consequence restated, confirm; then a receipt that shows every vote.
 * An order's consequence and receipt speak of the order sent to the exchange; any other request's, of the request alone.
 */
@Component({
  selector: 'g-decision-panel',
  imports: [FormsModule, StatusChip],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './decision-panel.html',
  styleUrl: './decision-panel.css'
})
export class DecisionPanel {
  protected readonly i18n = inject(I18n);
  private readonly api = inject(Api);
  private readonly auth = inject(Auth);
  private readonly store = inject(ApproverStore);

  readonly approval = input.required<ApprovalView>();
  readonly order = input<OrderView | null>(null);
  /** Equal-weight buttons when something about the request deserves a second look. */
  readonly cautious = input(false);
  readonly phone = input(false);
  readonly users = input<Record<string, UserSummary>>({});

  protected readonly choice = signal<Verdict | null>(null);
  protected readonly reason = signal('');
  protected readonly busy = signal(false);
  protected readonly failed = signal<'conflict' | 'error' | null>(null);
  protected readonly decidedAt = signal<string | null>(null);
  private readonly injector = inject(Injector);
  private readonly back = viewChild<ElementRef<HTMLButtonElement>>('backBtn');
  private readonly rejectBtn = viewChild<ElementRef<HTMLButtonElement>>('rejectBtn');
  private readonly approveBtn = viewChild<ElementRef<HTMLButtonElement>>('approveBtn');
  private readonly receipt = viewChild<ElementRef<HTMLElement>>('receipt');

  /** An order whose data could not be loaded is still an order, and keeps its texts. */
  protected readonly aboutOrder = computed(() => isOrder(this.approval().subject));
  protected readonly done = computed(() => this.approval().decidedByMe || this.decidedAt() !== null);
  protected readonly consequence = computed(() => {
    const a = this.approval(), o = this.order(), forOrder = this.aboutOrder();
    if (this.choice() === 'approve') {
      if (a.approvals + 1 >= a.requiredApprovals) {
        return forOrder
          ? this.i18n.t('decide.willApprove', { amount: this.i18n.money(o?.amount ?? 0), symbol: o?.symbol ?? '', side: this.i18n.t(o?.side === 'BUY' ? 'sideNoun.BUY' : 'sideNoun.SELL') })
          : this.i18n.t('decide.willApproveRequest');
      }
      return this.i18n.t('decide.willCount', { n: a.requiredApprovals - a.approvals - 1 });
    }
    if (a.rejections + 1 > a.eligibleApprovers - a.requiredApprovals) {
      return this.i18n.t(forOrder ? 'decide.willReject' : 'decide.willRejectRequest');
    }
    return this.i18n.t('decide.willCountReject');
  });
  protected readonly me = computed(() => this.auth.user()?.id);
  /** When I decided: my own vote's time, or the moment I confirmed while the refreshed request is on its way. */
  protected readonly myVoteAt = computed(() =>
    this.approval().votes?.find(v => v.approverId === this.me())?.decidedAt ?? this.decidedAt() ?? new Date().toISOString());

  protected choose(v: Verdict): void {
    this.choice.set(v);
    this.failed.set(null);
    this.focusAfterRender(() => this.back());
  }

  protected cancel(): void {
    const v = this.choice();
    if (!v) return;
    this.choice.set(null);
    this.focusAfterRender(() => (v === 'approve' ? this.approveBtn() : this.rejectBtn()));
  }

  private focusAfterRender(target: () => ElementRef<HTMLElement> | undefined): void {
    afterNextRender(() => target()?.nativeElement.focus(), { injector: this.injector });
  }

  protected async confirm(): Promise<void> {
    const v = this.choice();
    if (!v || this.busy()) return;
    this.busy.set(true);
    try {
      await firstValueFrom(this.api.decide(this.approval().id, v, this.reason()));
      this.decidedAt.set(new Date().toISOString());
      this.focusAfterRender(() => this.receipt());
      await this.store.refresh(this.approval().id);
    } catch (e) {
      this.failed.set(e instanceof HttpErrorResponse && e.status === 409 ? 'conflict' : 'error');
      this.choice.set(null);
      if (this.failed() === 'conflict') await this.store.refresh(this.approval().id);
    } finally {
      this.busy.set(false);
    }
  }

  protected name(id: string): string {
    const n = this.users()[id]?.displayName ?? '';
    return id === this.me() ? this.i18n.t('vote.you', { name: n }) : n;
  }
}
