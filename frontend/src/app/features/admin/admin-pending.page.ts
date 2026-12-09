import { ChangeDetectionStrategy, Component, computed, effect, inject, signal } from '@angular/core';
import { TableModule } from 'primeng/table';

import { LIST_LIMIT } from '../../core/api.service';
import { trackByApproval } from '../../core/track';
import { AppConfig } from '../../core/app-config';
import { I18n } from '../../core/i18n/i18n.service';
import { media } from '../../core/media';
import { RequestTypes } from '../../core/request-types';
import { requestText } from '../../core/subject';
import { Countdown } from '../../ui/countdown';
import { LevelBadge } from '../../ui/level-badge';
import { Row } from '../../core/request-subjects';
import { RequestSpread } from '../approver/request-spread';
import { AdminActions } from './admin-actions';
import { AdminStore } from './admin.store';

/** Every pending request, with each eligible approver's vote; the selected one with the admin's actions. */
@Component({
  selector: 'g-admin-pending-page',
  imports: [TableModule, Countdown, LevelBadge, RequestSpread, AdminActions],
  providers: [AdminStore],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (sampleFailed()) { <p class="g-error" role="alert">{{ i18n.t('admin.sampleFailed') }}</p> }
    <p class="sr-only" role="status">{{ sent() ? i18n.t('admin.sampleSent', { title: sent()! }) : '' }}</p>
    @if (store.failed()) { <p class="g-error" role="alert">{{ i18n.t('common.error') }} <button type="button" class="g-btn-sm" (click)="store.load()">{{ i18n.t('common.retry') }}</button></p> }
    <section class="g-panel" aria-labelledby="ap-h">
      <header><h1 id="ap-h">{{ i18n.t('nav.adminPending') }}</h1><span class="aside">{{ i18n.t('admin.sorted') }}</span>
        @if (capped()) { <span class="aside">{{ i18n.t('admin.capped', { count: limit }) }}</span> }
        @if (config.demo()) { <button type="button" class="g-btn-sm" [disabled]="sending()" [attr.aria-busy]="sending()" (click)="sendSample()">{{ i18n.t('admin.sendSample') }}</button> }
      </header>
      @if (store.rows().length) {
        @if (!phone()) {
          <p-table [rowTrackBy]="trackByApproval" [value]="store.rows()" dataKey="approval.id" styleClass="g-table" [resizableColumns]="true" columnResizeMode="expand" [tableStyle]="{ 'table-layout': 'fixed' }">
            <ng-template #header>
              <!-- The widths add up to 1202 pixels: a 1280-pixel window leaves the table 1230, and 1213 beside a scrollbar, so the
                   time left stays in view -->
              <tr>
                <th pResizableColumn style="width: 118px">{{ i18n.t('col.level') }}</th>
                <th pResizableColumn style="width: 140px">{{ i18n.t('col.kind') }}</th>
                <th pResizableColumn style="width: 222px">{{ i18n.t('col.request') }}</th>
                <th pResizableColumn style="width: 114px">{{ i18n.t('col.requester') }}</th>
                <th pResizableColumn style="width: 324px">{{ i18n.t('col.eligibleVotes') }}</th>
                <th pResizableColumn style="width: 198px">{{ i18n.t('col.votes') }}</th>
                <th pResizableColumn class="num" style="width: 86px">{{ i18n.t('col.left') }}</th>
              </tr>
            </ng-template>
            <ng-template #body let-r>
              <tr [class.is-current]="r.approval.id === selected()?.approval?.id">
                <td><g-level-badge [level]="r.approval.level" /></td>
                <td>{{ types.kind(r.approval.subject.type) }}</td>
                <td><button type="button" class="g-pick" [attr.aria-current]="r.approval.id === selected()?.approval?.id" (click)="store.focus.set(r.approval.id)">
                  @if (r.context?.ratio >= 2) { <span class="g-mark"><i class="pi pi-exclamation-triangle" aria-hidden="true"></i><span class="sr-only">{{ i18n.t('queue.ratioWarn', { ratio: i18n.number(r.context.ratio, 1) }) }}</span><span aria-hidden="true">{{ i18n.number(r.context.ratio, 1) }}×</span></span> }
                  <span class="txt">{{ text(r) }}</span></button></td>
                <td>{{ store.users()[r.approval.requesterId]?.displayName }}</td>
                <td class="wrap"><span class="votes">
                  @if (r.approval.adminOnly) { <span class="g-flag"><i class="pi pi-user-minus" aria-hidden="true"></i>{{ i18n.t('admin.noApprover') }}</span> }
                  @for (id of r.approval.eligibleApproverIds ?? []; track id) {
                    @let v = voteOf(r.approval, id);
                    <span class="vote" [class]="'vote ' + (v ? (v.verdict === 'APPROVE' ? 'approve' : 'reject') : 'wait')">
                      <i class="pi" [class]="v ? (v.verdict === 'APPROVE' ? 'pi-check' : 'pi-times') : 'pi-clock'" aria-hidden="true"></i>
                      <b>{{ store.users()[id]?.displayName }}</b> {{ v ? i18n.t(v.verdict === 'APPROVE' ? 'vote.approved' : 'vote.rejected') + ' ' + i18n.time(v.decidedAt) : i18n.t('vote.waiting') }}</span>
                  }
                </span></td>
                <td><span class="count">{{ i18n.t('counts', { approvals: r.approval.approvals, needed: r.approval.requiredApprovals, rejections: r.approval.rejections }) }}
                  @if (r.approval.quorumReduced) { <span class="g-mark" [attr.title]="i18n.t('leaf.reduced')"><i class="pi pi-arrow-down" aria-hidden="true"></i><span class="sr-only">{{ i18n.t('leaf.reduced') }}</span></span> }</span></td>
                <td class="num"><g-countdown [deadline]="r.approval.deadline" /></td>
              </tr>
            </ng-template>
          </p-table>
        } @else {
          <ul class="rows">
            @for (r of store.rows(); track r.approval.id) {
              <li>
                <button type="button" class="g-pick" [attr.aria-current]="r.approval.id === selected()?.approval?.id" (click)="store.focus.set(r.approval.id)">
                  @if (r.context?.ratio >= 2) { <span class="g-mark"><i class="pi pi-exclamation-triangle" aria-hidden="true"></i><span class="sr-only">{{ i18n.t('queue.ratioWarn', { ratio: i18n.number(r.context.ratio, 1) }) }}</span><span aria-hidden="true">{{ i18n.number(r.context.ratio, 1) }}×</span></span> }
                  <span class="txt">{{ text(r) }}</span></button>
                <g-level-badge [level]="r.approval.level" />
                <span class="meta">{{ types.kind(r.approval.subject.type) }}</span>
                <span class="meta when"><g-countdown [deadline]="r.approval.deadline" [suffix]="true" /></span>
                <span class="meta wide">{{ i18n.t('col.requester') }} <b>{{ store.users()[r.approval.requesterId]?.displayName }}</b></span>
                <span class="meta wide">{{ i18n.t('col.votes') }} <b class="count">{{ i18n.t('counts', { approvals: r.approval.approvals, needed: r.approval.requiredApprovals, rejections: r.approval.rejections }) }}
                  @if (r.approval.quorumReduced) { <span class="g-mark" [attr.title]="i18n.t('leaf.reduced')"><i class="pi pi-arrow-down" aria-hidden="true"></i><span class="sr-only">{{ i18n.t('leaf.reduced') }}</span></span> }</b></span>
                @if (r.approval.adminOnly || r.approval.eligibleApproverIds?.length) {
                  <span class="meta wide"><span class="votes">
                    @if (r.approval.adminOnly) { <span class="g-flag"><i class="pi pi-user-minus" aria-hidden="true"></i>{{ i18n.t('admin.noApprover') }}</span> }
                    @for (id of r.approval.eligibleApproverIds ?? []; track id) {
                      @let v = voteOf(r.approval, id);
                      <span class="vote" [class]="'vote ' + (v ? (v.verdict === 'APPROVE' ? 'approve' : 'reject') : 'wait')">
                        <i class="pi" [class]="v ? (v.verdict === 'APPROVE' ? 'pi-check' : 'pi-times') : 'pi-clock'" aria-hidden="true"></i>
                        <b>{{ store.users()[id]?.displayName }}</b> {{ v ? i18n.t(v.verdict === 'APPROVE' ? 'vote.approved' : 'vote.rejected') + ' ' + i18n.time(v.decidedAt) : i18n.t('vote.waiting') }}</span>
                    }
                  </span></span>
                }
              </li>
            }
          </ul>
        }
      } @else if (store.ready()) {
        <p class="empty">{{ i18n.t('admin.empty') }}</p>
      }
    </section>
    @for (s of selectedList(); track s.approval.id) {
      <g-request-spread [approval]="s.approval" [order]="s.order" [context]="s.context" [users]="store.users()" [admin]="true" [openable]="openable()" (opened)="store.focus.set($event)">
        <g-admin-actions [approval]="s.approval" />
      </g-request-spread>
    }`,
  styleUrl: '../../ui/phone-rows.css',
  styles: `
    :host { display: grid; gap: 20px; }
    @media (max-width: 720px) { :host { padding: 16px; } }
    /* on a phone the sample button takes the line under the heading */
    header { flex-wrap: wrap; row-gap: 8px; }
    .count { display: inline-flex; align-items: center; gap: 6px; }
    .txt { overflow: hidden; text-overflow: ellipsis; }
    .votes { display: flex; gap: 4px 6px; flex-wrap: wrap; }
    .vote { display: inline-flex; align-items: center; gap: 4px; padding: 1px 7px 1px 5px; border-radius: 4px; font-size: 12px; background: var(--g-paper); white-space: nowrap; color: var(--g-muted); }
    .vote .pi { font-size: 10px; }
    .vote b { color: var(--g-ink); font-weight: 600; }
    .vote.approve { color: var(--g-ok); background: var(--g-ok-tint); }
    .vote.reject { color: var(--g-no); background: var(--g-no-tint); }
  `
})
export class AdminPendingPage {
  protected readonly trackByApproval = trackByApproval;
  protected readonly i18n = inject(I18n);
  protected readonly types = inject(RequestTypes);
  protected readonly store = inject(AdminStore);
  protected readonly config = inject(AppConfig);
  protected readonly phone = media('(max-width: 720px)');
  protected readonly sending = signal(false);
  protected readonly sampleFailed = signal(false);
  /** The title of the sample just sent, for a screen reader. */
  protected readonly sent = signal<string | null>(null);
  protected readonly selected = computed(() => this.store.find(this.store.focus()));
  protected readonly selectedList = computed(() => { const s = this.selected(); return s ? [s] : []; });
  protected readonly openable = computed(() => new Map(this.store.pending().map(a => [a.subject.id, a.id])));
  protected readonly limit = LIST_LIMIT;
  /** Whether the list is as long as the server gives: there may be more pending, the least urgent, which it leaves out. */
  protected readonly capped = computed(() => this.store.pending().length >= LIST_LIMIT);

  constructor() {
    // the first request opens, and stays open while others arrive or it closes
    effect(() => {
      const first = this.store.rows()[0];
      if (!this.store.focus() && first) this.store.focus.set(first.approval.id);
    });
  }

  protected async sendSample(): Promise<void> {
    if (this.sending()) return;
    this.sending.set(true);
    this.sampleFailed.set(false);
    this.sent.set(null);
    try {
      // the request reaches the list through the live stream, and the request open below stays as it is
      this.sent.set((await this.store.sendSample()).title);
    } catch {
      this.sampleFailed.set(true);
    } finally {
      this.sending.set(false);
    }
  }

  protected text(row: Row): string {
    return requestText(this.i18n, row.approval, row.order);
  }

  protected voteOf(approval: { votes: { approverId: string; verdict: 'APPROVE' | 'REJECT'; decidedAt: string }[] | null }, id: string) {
    return approval.votes?.find(v => v.approverId === id) ?? null;
  }
}
