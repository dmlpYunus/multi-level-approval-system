import { ChangeDetectionStrategy, Component, computed, effect, inject, input } from '@angular/core';
import { Router, RouterLink } from '@angular/router';

import { I18n } from '../../core/i18n/i18n.service';
import { media } from '../../core/media';
import { ApproverStore } from './approver.store';
import { DecisionsTable } from './decisions-table';
import { QueueTable } from './queue-table';
import { RequestSpread } from './request-spread';

/**
 * The approver's desk: the queue, the selected request's spread, and today's decisions.
 * On a phone, /approvals/:id is the single-request screen an approver reaches from a link.
 */
@Component({
  selector: 'g-approvals-page',
  imports: [QueueTable, RequestSpread, DecisionsTable, RouterLink],
  providers: [ApproverStore],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (store.failed()) { <p class="error" role="alert">{{ i18n.t('common.error') }} <button type="button" class="g-btn-sm" (click)="store.load()">{{ i18n.t('common.retry') }}</button></p> }
    @if (phone() && id()) {
      @for (s of selectedList(); track s.approval.id) {
        <g-request-spread [approval]="s.approval" [order]="s.order" [context]="s.context" [users]="store.users()" [phone]="true" [openable]="openable()" (opened)="open($event)" />
      }
      @if (!selected() && store.notFound()) {
        <p class="missing">{{ i18n.t('request.notFound') }} <a routerLink="/approvals">{{ i18n.t('request.back') }}</a></p>
      }
    } @else {
      <g-queue-table [rows]="store.rows()" [users]="store.users()" [selectedId]="selected()?.approval?.id ?? null" [loaded]="store.loaded()" (selected)="open($event)" />
      <!-- one spread per request, so nothing typed or chosen on one request carries over to the next -->
      @for (s of selectedList(); track s.approval.id) {
        <g-request-spread [approval]="s.approval" [order]="s.order" [context]="s.context" [users]="store.users()" [phone]="phone()" [openable]="openable()" (opened)="open($event)" />
      }
      @if (!selected() && id() && store.notFound()) {
        <p class="missing">{{ i18n.t('request.notFound') }}</p>
      }
      <g-decisions-table [decided]="store.decided()" [orders]="store.orders()" [users]="store.users()" />
    }`,
  styles: `
    :host { display: grid; gap: 20px; }
    .error { display: flex; align-items: center; gap: 12px; padding: 8px 12px; background: var(--g-no-tint); color: var(--g-no); border-radius: 4px; font-weight: 600; }
    .missing { padding: 16px; background: var(--g-leaf); border: 1px solid var(--g-rule); border-radius: 6px; }
    @media (max-width: 720px) { :host { gap: 12px; } g-queue-table, g-decisions-table { margin: 12px; } }
  `
})
export class ApprovalsPage {
  protected readonly i18n = inject(I18n);
  protected readonly store = inject(ApproverStore);
  private readonly router = inject(Router);

  /** From the route /approvals/:id */
  readonly id = input<string>();
  protected readonly phone = media('(max-width: 720px)');
  protected readonly openable = computed(() => new Set(this.store.queue().map(a => a.id)));
  protected readonly selected = computed(() => this.store.find(this.store.focus()));
  protected readonly selectedList = computed(() => { const s = this.selected(); return s ? [s] : []; });

  constructor() {
    // the request in the route; on a desk without one, the first in the queue, kept while others arrive or it closes
    effect(() => {
      const id = this.id(), first = this.store.rows()[0];
      if (id) this.store.focus.set(id);
      else if (!this.phone() && !this.store.focus() && first) this.store.focus.set(first.approval.id);
    });
    effect(() => {
      const id = this.store.focus();
      if (id && this.store.loaded() && !this.store.find(id)) void this.store.open(id);
    });
    // a decided request opened from the list gets its counterfoil too
    effect(() => {
      const s = this.selected();
      if (s && !s.context) void this.store.context(s.approval.subject.id);
    });
  }

  protected open(id: string): void {
    void this.router.navigate(['/approvals', id], { replaceUrl: !this.phone() });
  }
}
