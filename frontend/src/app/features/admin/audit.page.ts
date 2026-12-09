import { ChangeDetectionStrategy, Component, computed, effect, inject, input, untracked } from '@angular/core';
import { NgTemplateOutlet } from '@angular/common';
import { Router } from '@angular/router';
import { TableModule } from 'primeng/table';

import { AuditEntryView, OrderView } from '../../api/models';
import { media } from '../../core/media';
import { trackBySeq } from '../../core/track';
import { I18n } from '../../core/i18n/i18n.service';
import { MessageKey } from '../../core/i18n/tr';
import { isOrder, requestText } from '../../core/subject';
import { ChipStatus, StatusChip } from '../../ui/status-chip';
import { shortRef } from '../approver/request-spread';
import { AuditStore } from './audit.store';
import { adminActionText, changesText, isAdminChange, targetText } from './audit-changes';

/** What each kind of subject of an admin's change is drawn as. */
const ICONS: Record<string, string> = { user: 'pi-user', system: 'pi-link', level: 'pi-sliders-h' };

/**
 * The audit trail: every step of every request, and every change an admin made, the latest first, with who took it and
 * the hash that chains it to the step before. Above it, the result of checking the whole chain. ?request=<id> shows one
 * request's steps.
 *
 * What an admin changed (a user, a system, the rule of a level) concerns no request: its row says what was done, who
 * did it, what it was done to in the column of the request, and the values before and after in the details; it is no
 * link to a request, and has no status.
 */
@Component({
  selector: 'g-audit-page',
  imports: [TableModule, StatusChip, NgTemplateOutlet],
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
      @if (store.failed()) { <p class="g-error" role="alert">{{ i18n.t('common.error') }} <button type="button" class="g-btn-sm" (click)="store.load()">{{ i18n.t('common.retry') }}</button></p> }
      <!-- what a step is, what it concerns and what it says: as a cell of the table on a desk, as lines of an item on a phone -->
      <ng-template #eventCell let-e>
        @if (isAdmin(e)) {
          <span class="ev"><i class="pi" [class]="icon(e)" aria-hidden="true"></i>{{ action(e) }}</span>
        } @else {
          @switch (e.action) {
            @case ('SUBMITTED') { <span class="ev"><i class="pi pi-inbox" aria-hidden="true"></i>{{ i18n.t('audit.SUBMITTED') }}</span> }
            @case ('DECIDED') {
              <span class="vote" [class.reject]="e.verdict === 'REJECT'"><i class="pi" [class]="e.verdict === 'REJECT' ? 'pi-times' : 'pi-check'" aria-hidden="true"></i>{{ i18n.t(e.verdict === 'REJECT' ? 'audit.REJECT' : 'audit.APPROVE') }}</span>
            }
            @default {
              <g-status-chip [status]="chip(e)" [label]="isAutomatic(e) && e.action === 'APPROVED' ? i18n.t('audit.auto') : undefined" />
              @if (e.bypass) { <span class="g-flag"><i class="pi pi-flag" aria-hidden="true"></i>{{ i18n.t('audit.bypass') }}</span> }
            }
          }
        }
      </ng-template>
      <ng-template #targetCell let-e>
        @if (isAdmin(e)) { <span class="req" [attr.title]="target(e)">{{ target(e) }}</span> }
        @else if (store.request()) { <span class="req"><span class="ref">{{ ref(e.requestId) }}</span>{{ text(e) }}</span> }
        @else { <button type="button" class="g-pick req" (click)="only(e.requestId)"><span class="ref">{{ ref(e.requestId) }}</span><span class="txt">{{ text(e) }}</span></button> }
      </ng-template>
      <ng-template #detailCell let-e>
        @if (isAdmin(e)) { @if (changes(e); as list) { <span class="changes">{{ list }}</span> } }
        @else if (e.action === 'SUBMITTED') { {{ submitted(e) }} @if (facts(e); as list) { <span class="facts">{{ list }}</span> } }
        @else if (e.reason) { <q>{{ e.reason }}</q> }
      </ng-template>
      @if (store.entries().length) {
        @if (!phone()) {
          <div class="g-scroll" role="region" tabindex="0" [attr.aria-label]="i18n.t('nav.audit')">
            <p-table [rowTrackBy]="trackBySeq" [value]="store.entries()" dataKey="seq" styleClass="g-table" [tableStyle]="{ 'table-layout': 'fixed', 'min-width': '1360px' }">
              <ng-template #header>
                <tr>
                  <th class="num" style="width: 64px">{{ i18n.t('col.seq') }}</th>
                  <th style="width: 132px">{{ i18n.t('col.when') }}</th>
                  <th style="width: 200px">{{ i18n.t('col.event') }}</th>
                  <th style="width: 150px">{{ i18n.t('col.actor') }}</th>
                  <th style="width: 250px">{{ i18n.t('col.request') }}</th>
                  <th>{{ i18n.t('col.detail') }}</th>
                  <th style="width: 120px">{{ i18n.t('col.hash') }}</th>
                </tr>
              </ng-template>
              <ng-template #body let-e>
                <tr [class.is-broken]="e.seq === store.check()?.brokenAt">
                  <td class="num">{{ e.seq }}</td>
                  <td class="when">{{ i18n.day(e.occurredAt) }} {{ i18n.timeSeconds(e.occurredAt) }}</td>
                  <td><ng-container *ngTemplateOutlet="eventCell; context: { $implicit: e }" /></td>
                  <td>@if (e.actorId) { {{ name(e.actorId) }} } @else { <span class="g-mut">{{ i18n.t('audit.system') }}</span> }</td>
                  <td><ng-container *ngTemplateOutlet="targetCell; context: { $implicit: e }" /></td>
                  <td class="wrap"><ng-container *ngTemplateOutlet="detailCell; context: { $implicit: e }" /></td>
                  <td class="hash" [attr.title]="e.hash">{{ short(e.hash) }}</td>
                </tr>
              </ng-template>
            </p-table>
          </div>
        } @else {
          <ul class="rows">
            @for (e of store.entries(); track e.seq) {
              <li [class.is-broken]="e.seq === store.check()?.brokenAt">
                <span class="txt"><ng-container *ngTemplateOutlet="eventCell; context: { $implicit: e }" /></span>
                <span class="meta when">{{ i18n.day(e.occurredAt) }} {{ i18n.timeSeconds(e.occurredAt) }}</span>
                <span class="meta">@if (e.actorId) { {{ i18n.t('col.actor') }} <b>{{ name(e.actorId) }}</b> } @else { <b>{{ i18n.t('audit.system') }}</b> }</span>
                <span class="meta when">{{ i18n.t('audit.no', { seq: e.seq }) }}</span>
                <span class="wide"><ng-container *ngTemplateOutlet="targetCell; context: { $implicit: e }" /></span>
                <span class="meta wide"><ng-container *ngTemplateOutlet="detailCell; context: { $implicit: e }" /></span>
              </li>
            }
          </ul>
        }
        @if (store.more()) { <div class="foot"><button type="button" class="g-btn-sm" (click)="store.older()">{{ i18n.t('audit.more') }}</button></div> }
      } @else if (store.loaded() && !store.failed()) {
        <p class="empty">{{ i18n.t('audit.empty') }}</p>
      }
    </section>`,
  styleUrl: '../../ui/phone-rows.css',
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
    .g-error { margin: 0 16px 12px; }
    .when { font-variant-numeric: tabular-nums; }
    .ev { display: inline-flex; align-items: center; gap: 6px; font-weight: 600; }
    .ev .pi { font-size: 11px; color: var(--g-muted); }
    .vote { display: inline-flex; align-items: center; gap: 5px; padding: 1px 8px 1px 6px; border-radius: 4px; font-size: 12.5px; font-weight: 600; line-height: 20px; color: var(--g-ok); background: var(--g-ok-tint); }
    .vote.reject { color: var(--g-no); background: var(--g-no-tint); }
    .vote .pi { font-size: 11px; }
    .g-flag { margin-left: 6px; }
    .req { gap: 0; }
    .ref { flex: none; color: var(--g-muted); margin-right: 8px; font-variant-numeric: tabular-nums; }
    .txt { overflow: hidden; text-overflow: ellipsis; }
    .facts { display: block; white-space: pre-line; }
    .changes { overflow-wrap: anywhere; }
    .hash { color: var(--g-muted); font-variant-numeric: tabular-nums; letter-spacing: .02em; }
    q { quotes: '“' '”'; }
    tr.is-broken td { background: var(--g-no-tint); font-weight: 600; }
    .foot { padding: 10px 16px 14px; border-top: 1px solid var(--g-rule-soft); }
    .rows li.is-broken { background: var(--g-no-tint); }
    @media (max-width: 720px) { :host { padding: 16px; } .integrity .g-btn-sm { margin-left: 0; } }
  `
})
export class AuditPage {
  protected readonly trackBySeq = trackBySeq;
  protected readonly i18n = inject(I18n);
  protected readonly store = inject(AuditStore);
  private readonly router = inject(Router);
  protected readonly phone = media('(max-width: 720px)');

  /** From the query string: ?request=<id> */
  readonly request = input<string>();

  protected readonly broken = computed(() => this.store.check()?.intact === false);
  /** Requests that passed without approval: their submission asked for none. */
  protected readonly automatic = computed(() => new Set(this.store.entries()
    .flatMap(e => (e.action === 'SUBMITTED' && e.requiredApprovals === 0 && e.requestId !== null ? [e.requestId] : []))));

  constructor() {
    effect(() => {
      const request = this.request() ?? null;
      untracked(() => void this.store.show(request));
    });
  }

  protected only(request: string | null): void {
    void this.router.navigate(['/admin/audit'], request ? { queryParams: { request } } : {});
  }

  /** The short reference of a request; none for what concerns no request. */
  protected ref(id: string | null): string {
    return id === null ? '' : shortRef(id);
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

  /** Only an entry about an order has an order: the id of any other kind of request is a system's. */
  private orderOf(e: AuditEntryView): OrderView | null {
    return isOrder(e.subject) ? this.store.orders()[e.subject.id] ?? null : null;
  }

  /** Whether the entry is of a request that passed without approval; what an admin changed is of no request. */
  protected isAutomatic(e: AuditEntryView): boolean {
    return e.requestId !== null && this.automatic().has(e.requestId);
  }

  protected chip(e: AuditEntryView): ChipStatus {
    if (e.action === 'APPROVED') return this.isAutomatic(e) ? 'AUTO' : 'APPROVED';
    return e.action === 'REJECTED' || e.action === 'EXPIRED' || e.action === 'CANCELLED' ? e.action : 'APPROVED';
  }

  /** Whether the entry is a change an admin made, which concerns no request. */
  protected isAdmin(e: AuditEntryView): boolean {
    return isAdminChange(e);
  }

  /** What the admin did: Kural değiştirildi. */
  protected action(e: AuditEntryView): string {
    return adminActionText(this.i18n, e.action);
  }

  /** What was changed, in the column of the request: Kullanıcı: Ayşe Şahin, Sistem: Online mağaza, Seviye 4. */
  protected target(e: AuditEntryView): string {
    return targetText(this.i18n, e);
  }

  /** The values before and after, in the words of the screen. */
  protected changes(e: AuditEntryView): string {
    return changesText(this.i18n, e);
  }

  /** The icon of what was changed: a person, a system, a level; a pencil for what this screen has no icon for. */
  protected icon(e: AuditEntryView): string {
    return Object.hasOwn(ICONS, e.subject.type) ? ICONS[e.subject.type] : 'pi-pencil';
  }

  /** Level, approval rule and deadline, as the request was opened. */
  protected submitted(e: AuditEntryView): string {
    const level = e.level ?? 0;
    const parts = [this.i18n.t('level.label', { level, name: this.i18n.t(`level.${level}` as MessageKey) })];
    parts.push(e.requiredApprovals
      ? this.i18n.t('leaf.ruleValue', { required: e.requiredApprovals, eligible: e.eligibleApprovers ?? 0 })
      : this.i18n.t('audit.noApproval'));
    if (e.deadline) parts.push(this.i18n.t('audit.deadline', { time: this.i18n.dayTime(e.deadline) }));
    return parts.join(', ');
  }

  /** What a connected system sent with its request, as label: value; an order shows its own data in the row instead. */
  protected facts(e: AuditEntryView): string {
    return isOrder(e.subject) ? '' : (e.details ?? []).map(d => `${d.label}: ${d.value}`).join('; ');
  }
}
