import { HttpErrorResponse } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, ElementRef, Injector, afterNextRender, computed, inject, input, signal, viewChild } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { finalize, firstValueFrom } from 'rxjs';

import { ApprovalView, OrderView, UserSummary } from '../../api/models';
import { Api } from '../../core/api.service';
import { Auth } from '../../core/auth/auth.service';
import { CodeRefusal, codeRefusalOf, codeRefusalText } from '../../core/code-problem';
import { DemoCode } from '../../core/demo-code';
import { I18n } from '../../core/i18n/i18n.service';
import { isOrder } from '../../core/subject';
import { CODE_LENGTH, CodeField } from '../../ui/code-field';
import { StatusChip } from '../../ui/status-chip';
import { ApproverStore } from './approver.store';

type Verdict = 'approve' | 'reject';

/**
 * Decide once: choose, see the consequence restated, confirm; then a receipt that shows every vote.
 * An order's consequence and receipt speak of the order sent to the exchange; any other request's, of the request alone.
 * An approval at a level that asks for a code takes the approver's one-time code in the confirm step; a rejection never does.
 */
@Component({
  selector: 'g-decision-panel',
  imports: [FormsModule, CodeField, StatusChip],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './decision-panel.html',
  styleUrl: './decision-panel.css'
})
export class DecisionPanel {
  protected readonly i18n = inject(I18n);
  private readonly api = inject(Api);
  private readonly auth = inject(Auth);
  private readonly store = inject(ApproverStore);
  private readonly demoCode = inject(DemoCode);

  readonly approval = input.required<ApprovalView>();
  readonly order = input<OrderView | null>(null);
  /** Equal-weight buttons when something about the request deserves a second look. */
  readonly cautious = input(false);
  readonly phone = input(false);
  readonly users = input<Record<string, UserSummary>>({});

  protected readonly choice = signal<Verdict | null>(null);
  protected readonly reason = signal('');
  protected readonly code = signal('');
  /** Why the server turned the code down, and until when code entry is closed; the confirm step stays open with the text. */
  protected readonly codeProblem = signal<CodeRefusal | null>(null);
  protected readonly problemText = computed(() => {
    const refusal = this.codeProblem();
    return refusal ? codeRefusalText(this.i18n, refusal) : null;
  });
  protected readonly busy = signal(false);
  protected readonly failed = signal<'conflict' | 'late' | 'error' | null>(null);
  protected readonly decidedAt = signal<string | null>(null);
  private readonly injector = inject(Injector);
  private readonly back = viewChild<ElementRef<HTMLButtonElement>>('backBtn');
  private readonly rejectBtn = viewChild<ElementRef<HTMLButtonElement>>('rejectBtn');
  private readonly approveBtn = viewChild<ElementRef<HTMLButtonElement>>('approveBtn');
  private readonly receipt = viewChild<ElementRef<HTMLElement>>('receipt');
  private readonly codeField = viewChild(CodeField);

  /** An order whose data could not be loaded is still an order, and keeps its texts. */
  protected readonly aboutOrder = computed(() => isOrder(this.approval().subject));
  protected readonly done = computed(() => this.approval().decidedByMe || this.decidedAt() !== null);
  /** The code goes with an approval at a level that asks for one, and with nothing else. */
  protected readonly asksForCode = computed(() => this.choice() === 'approve' && this.approval().otpRequired);
  /** Whether what the decision needs is there: the six digits of the code, where one is asked. */
  protected readonly ready = computed(() => !this.asksForCode() || this.code().length === CODE_LENGTH);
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
    this.code.set('');
    this.codeProblem.set(null);
    // where a code is asked, the person types it next
    if (this.asksForCode()) this.focusCode();
    else this.focusAfterRender(() => this.back());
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

  private focusCode(): void {
    afterNextRender(() => this.codeField()?.focus(), { injector: this.injector });
  }

  protected async confirm(): Promise<void> {
    const v = this.choice();
    if (!v || this.busy() || !this.ready()) return;
    const code = this.asksForCode() ? this.code() : undefined;
    // however the attempt ends, the hint is asked again: the next code if this one was used, the current one otherwise
    const decision = this.api.decide(this.approval().id, v, this.reason(), code).pipe(finalize(() => {
      if (code) this.demoCode.refresh();
    }));
    this.busy.set(true);
    this.codeProblem.set(null);
    try {
      await firstValueFrom(decision);
      this.decidedAt.set(new Date().toISOString());
      this.focusAfterRender(() => this.receipt());
      await this.store.refresh(this.approval().id);
    } catch (e) {
      const refusal = codeRefusalOf(e);
      if (refusal) {
        // the step stays open for the next code; a refused or used one is not kept, and the button that was pressed is off again
        this.codeProblem.set(refusal);
        if (refusal.problem !== 'locked') this.code.set('');
        this.focusCode();
      } else {
        const late = e instanceof HttpErrorResponse && e.status === 409 && e.error?.violation === 'DEADLINE_PASSED';
        this.failed.set(late ? 'late' : e instanceof HttpErrorResponse && e.status === 409 ? 'conflict' : 'error');
        this.choice.set(null);
        if (this.failed() !== 'error') await this.store.refresh(this.approval().id);
      }
    } finally {
      this.busy.set(false);
    }
  }

  protected name(id: string): string {
    const n = this.users()[id]?.displayName ?? '';
    return id === this.me() ? this.i18n.t('vote.you', { name: n }) : n;
  }
}
