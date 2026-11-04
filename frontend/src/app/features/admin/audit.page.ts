import { ChangeDetectionStrategy, Component, computed, effect, inject, input, untracked } from '@angular/core';
import { Router } from '@angular/router';
import { TableModule } from 'primeng/table';

import { AuditEntryView, OrderView } from '../../api/models';
import { trackBySeq } from '../../core/track';
import { I18n } from '../../core/i18n/i18n.service';
import { MessageKey } from '../../core/i18n/tr';
import { isOrder, requestText } from '../../core/subject';
import { ChipStatus, StatusChip } from '../../ui/status-chip';
import { shortRef } from '../approver/request-spread';
import { AuditStore } from './audit.store';

/**
 * The audit trail: every step of every request, the latest first, with who took it and the hash that chains it
 * to the step before. Above it, the result of checking the whole chain. ?request=<id> shows one request's steps.
 */
@Component({
  selector: 'g-audit-page',
  imports: [TableModule, StatusChip],
  providers: [AuditStore],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <section class="g-panel" aria-labelledby="au-h">
      <header><h1 id="au-h">{{ i18n.t('nav.audit') }}</h1><span class="aside">{{ i18n.t('audit.sorted') }}</span></header>
      <div class="integrity" [class.broken]="broken()" role="status">
        <dl>
          <div><dt>{{ i18n.t('audit.integrity') }}</dt>
            <dd>
              @if (store.check(); as c) {
                @if (c.intact) { <span class="state ok"><i class="pi pi-verified" aria-hidden="true"></i>{{ i18n.t('audit.intact') }}</span> }
                @else { <span class="state no"><i class="pi pi-exclamation-triangle" aria-hidden="true"></i>{{ i18n.t('audit.broken') }}</span> }
              } @else if (store.checkFailed()) { <span class="g-mut">{{ i18n.t('common.error') }}</span> }
              @else { <span class="g-mut">{{ i18n.t('audit.checking') }}</span> }
            </dd>
          </div>
          @if (store.check(); as c) {
            @if (!c.intact) { <div><dt>{{ i18n.t('audit.brokenAt') }}</dt><dd>{{ i18n.t('audit.no', { seq: c.brokenAt ?? '' }) }}</dd></div> }
            <div><dt>{{ i18n.t('audit.checked') }}</dt><dd>{{ i18n.number(c.entries) }}</dd></div>
            @if (c.intact && c.lastHash) { <div><dt>{{ i18n.t('audit.lastHash') }}</dt><dd class="hash" [attr.title]="c.lastHash">{{ short(c.lastHash) }}</dd></div> }
            <div><dt>{{ i18n.t('audit.checkedAt') }}</dt><dd>{{ i18n.timeSeconds(c.checkedAt) }}</dd></div>
          }
        </dl>
        <button type="button" class="g-btn-sm" [disabled]="store.checking()" [attr.aria-busy]="store.checking()" (click)="store.verify()">{{ i18n.t('audit.recheck') }}</button>
      </div>
      @if (store.request(); as r) {
        <div class="only"><span>{{ i18n.t('audit.only', { ref: ref(r) }) }}</span><button type="button" class="g-btn-sm" (click)="only(null)">{{ i18n.t('audit.all') }}</button></div>
      }
      @if (store.failed()) { <p class="error" role="alert">{{ i18n.t('common.error') }} <button type="button" class="g-btn-sm" (click)="store.load()">{{ i18n.t('common.retry') }}</button></p> }
      @if (store.entries().length) {
        <div class="g-scroll" role="region" tabindex="0" [attr.aria-label]="i18n.t('nav.audit')">
          <p-table [rowTrackBy]="trackBySeq" [value]="store.entries()" dataKey="seq" styleClass="g-table" [tableStyle]="{ 'table-layout': 'fixed', 'min-width': '1360px' }">
            <ng-template #header>
              <tr>
                <th class="num" style="width: 64px">{{ i18n.t('col.seq') }}</th>
                <th style="width: 132px">{{ i18n.t('col.when') }}</th>
                <th style="width: 200px">{{ i18n.t('col.event') }}</th>
                <th style="width: 150px">{{ i18n.t('col.actor') }}</th>
                <th style="width: 250px">{{ i18n.t('col.request') }}</th>
                <th class="num" style="width: 140px">{{ i18n.t('col.amount') }}</th>
                <th>{{ i18n.t('col.detail') }}</th>
                <th style="width: 120px">{{ i18n.t('col.hash') }}</th>
              </tr>
            </ng-template>
            <ng-template #body let-e>
              <tr [class.is-broken]="e.seq === store.check()?.brokenAt">
                <td class="num">{{ e.seq }}</td>
                <td class="when">{{ i18n.day(e.occurredAt) }} {{ i18n.timeSeconds(e.occurredAt) }}</td>
                <td>
                  @switch (e.action) {
                    @case ('SUBMITTED') { <span class="ev"><i class="pi pi-inbox" aria-hidden="true"></i>{{ i18n.t('audit.SUBMITTED') }}</span> }
                    @case ('DECIDED') {
                      <span class="vote" [class.reject]="e.verdict === 'REJECT'"><i class="pi" [class]="e.verdict === 'REJECT' ? 'pi-times' : 'pi-check'" aria-hidden="true"></i>{{ i18n.t(e.verdict === 'REJECT' ? 'audit.REJECT' : 'audit.APPROVE') }}</span>
                    }
                    @default {
                      <g-status-chip [status]="chip(e)" [label]="automatic().has(e.requestId) && e.action === 'APPROVED' ? i18n.t('audit.auto') : undefined" />
                      @if (e.bypass) { <span class="flag"><i class="pi pi-flag" aria-hidden="true"></i>{{ i18n.t('audit.bypass') }}</span> }
                    }
                  }
                </td>
                <td>@if (e.actorId) { {{ name(e.actorId) }} } @else { <span class="g-mut">{{ i18n.t('audit.system') }}</span> }</td>
                <td>
                  @if (store.request()) { <span class="req"><span class="ref">{{ ref(e.requestId) }}</span>{{ text(e) }}</span> }
                  @else { <button type="button" class="g-pick req" (click)="only(e.requestId)"><span class="ref">{{ ref(e.requestId) }}</span><span class="txt">{{ text(e) }}</span></button> }
                </td>
                <td class="num">{{ amount(e) }}</td>
                <td class="wrap">
                  @if (e.action === 'SUBMITTED') { {{ submitted(e) }} @if (facts(e); as list) { <span class="facts">{{ list }}</span> } }
                  @else if (e.reason) { <q>{{ e.reason }}</q> }
                </td>
                <td class="hash" [attr.title]="e.hash">{{ short(e.hash) }}</td>
              </tr>
            </ng-template>
          </p-table>
        </div>
        @if (store.more()) { <div class="foot"><button type="button" class="g-btn-sm" (click)="store.older()">{{ i18n.t('audit.more') }}</button></div> }
      } @else if (store.loaded() && !store.failed()) {
        <p class="empty">{{ i18n.t('audit.empty') }}</p>
      }
    </section>`,
  styles: `
    :host { display: block; min-width: 0; }
    .integrity { display: flex; align-items: center; gap: 12px 24px; flex-wrap: wrap; margin: 0 16px 12px; padding: 10px 14px; background: var(--g-paper); border-radius: 4px; }
    .integrity.broken { background: var(--g-no-tint); }
    .integrity dl { display: flex; flex-wrap: wrap; gap: 8px 28px; margin: 0; }
    .integrity dl > div { display: grid; gap: 1px; }
    .integrity dt { color: var(--g-muted); font-size: 12px; }
    .integrity dd { margin: 0; font-weight: 600; font-variant-numeric: tabular-nums; }
    .integrity .g-btn-sm { margin-left: auto; }
    .state { display: inline-flex; align-items: center; gap: 6px; }
    .state .pi { font-size: 13px; }
    .state.ok { color: var(--g-ok); }
    .state.no { color: var(--g-no); }
    .only { display: flex; align-items: center; gap: 12px; margin: 0 16px 12px; font-weight: 600; }
    .error { display: flex; align-items: center; gap: 12px; margin: 0 16px 12px; padding: 8px 12px; background: var(--g-no-tint); color: var(--g-no); border-radius: 4px; font-weight: 600; }
    .when { font-variant-numeric: tabular-nums; }
    .ev { display: inline-flex; align-items: center; gap: 6px; font-weight: 600; }
    .ev .pi { font-size: 11px; color: var(--g-muted); }
    .vote { display: inline-flex; align-items: center; gap: 5px; padding: 1px 8px 1px 6px; border-radius: 4px; font-size: 12.5px; font-weight: 600; line-height: 20px; color: var(--g-ok); background: var(--g-ok-tint); }
    .vote.reject { color: var(--g-no); background: var(--g-no-tint); }
    .vote .pi { font-size: 11px; }
    .flag { display: inline-flex; align-items: center; gap: 5px; margin-left: 6px; padding: 1px 8px 1px 6px; border-radius: 4px; font-size: 12.5px; font-weight: 600; line-height: 20px; color: var(--g-warn); background: var(--g-warn-tint); box-shadow: inset 0 0 0 1px var(--g-warn); }
    .flag .pi { font-size: 11px; }
    .req { gap: 0; }
    .ref { flex: none; color: var(--g-muted); margin-right: 8px; font-variant-numeric: tabular-nums; }
    .txt { overflow: hidden; text-overflow: ellipsis; }
    .facts { display: block; }
    .hash { color: var(--g-muted); font-variant-numeric: tabular-nums; letter-spacing: .02em; }
    q { quotes: '“' '”'; }
    tr.is-broken td { background: var(--g-no-tint); font-weight: 600; }
    .foot { padding: 10px 16px 14px; border-top: 1px solid var(--g-rule-soft); }
    @media (max-width: 720px) { .integrity .g-btn-sm { margin-left: 0; } }
  `
})
export class AuditPage {
  protected readonly trackBySeq = trackBySeq;
  protected readonly i18n = inject(I18n);
  protected readonly store = inject(AuditStore);
  private readonly router = inject(Router);

  /** From the query string: ?request=<id> */
  readonly request = input<string>();

  protected readonly broken = computed(() => this.store.check()?.intact === false);
  /** Requests that passed without approval: their submission asked for none. */
  protected readonly automatic = computed(() => new Set(this.store.entries()
    .filter(e => e.action === 'SUBMITTED' && e.requiredApprovals === 0).map(e => e.requestId)));

  constructor() {
    effect(() => {
      const request = this.request() ?? null;
      untracked(() => void this.store.show(request));
    });
  }

  protected only(request: string | null): void {
    void this.router.navigate(['/admin/audit'], request ? { queryParams: { request } } : {});
  }

  protected ref(id: string): string {
    return shortRef(id);
  }

  protected short(hash: string): string {
    return `${hash.slice(0, 10)}…`;
  }

  protected name(id: string): string {
    return this.store.users()[id]?.displayName ?? shortRef(id);
  }

  protected text(e: AuditEntryView): string {
    return requestText(this.i18n, e, this.orderOf(e));
  }

  protected amount(e: AuditEntryView): string {
    const o = this.orderOf(e);
    return o ? this.i18n.money(o.amount) : '';
  }

  /** Only an entry about an order has an order: the id of any other kind of request is a system's. */
  private orderOf(e: AuditEntryView): OrderView | null {
    return isOrder(e.subject) ? this.store.orders()[e.subject.id] ?? null : null;
  }

  protected chip(e: AuditEntryView): ChipStatus {
    if (e.action === 'APPROVED') return this.automatic().has(e.requestId) ? 'AUTO' : 'APPROVED';
    return e.action === 'REJECTED' || e.action === 'EXPIRED' || e.action === 'CANCELLED' ? e.action : 'APPROVED';
  }

  /** Level, approval rule and deadline, as the request was opened. */
  protected submitted(e: AuditEntryView): string {
    const level = e.level ?? 0;
    const parts = [this.i18n.t('level.label', { level, name: this.i18n.t(`level.${level}` as MessageKey) })];
    parts.push(e.requiredApprovals
      ? this.i18n.t('leaf.ruleValue', { required: e.requiredApprovals, eligible: e.eligibleApprovers ?? 0 })
      : this.i18n.t('audit.noApproval'));
    if (e.deadline) parts.push(this.i18n.t('audit.deadline', { time: this.i18n.time(e.deadline) }));
    return parts.join(', ');
  }

  /** What a connected system sent with its request, as label: value; an order shows its own data in the row instead. */
  protected facts(e: AuditEntryView): string {
    return isOrder(e.subject) ? '' : (e.details ?? []).map(d => `${d.label}: ${d.value}`).join('; ');
  }
}
