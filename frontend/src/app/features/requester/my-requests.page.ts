import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { TableModule } from 'primeng/table';

import { I18n } from '../../core/i18n/i18n.service';
import { media } from '../../core/media';
import { RequestTypes } from '../../core/request-types';
import { trackByRequestId } from '../../core/track';
import { StatusChip } from '../../ui/status-chip';
import { MyRequestsStore } from './my-requests.store';

/**
 * Taleplerim: the requests the connected systems sent for me, with their status and, while they wait, when the result
 * is due. Never a level, counts, approvers or reasons, and no actions: the requests come from the systems.
 * Tables on a desk; on a phone each request is an item of a list, with the same facts.
 */
@Component({
  selector: 'g-my-requests-page',
  imports: [TableModule, StatusChip],
  providers: [MyRequestsStore],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <h1 class="title">{{ i18n.t('nav.myRequests') }}</h1>
    @if (store.failed()) { <p class="error" role="alert">{{ i18n.t('common.error') }} <button type="button" class="g-btn-sm" (click)="store.load()">{{ i18n.t('common.retry') }}</button></p> }
    <section class="g-panel" aria-labelledby="pend-h">
      <header><h2 id="pend-h">{{ i18n.t('mine.pending') }}</h2></header>
      @if (store.pending().length) {
        @if (!phone()) {
          <p-table [rowTrackBy]="trackByRequestId" [value]="store.pending()" dataKey="requestId" styleClass="g-table" [resizableColumns]="true" columnResizeMode="expand" [tableStyle]="{ 'table-layout': 'fixed' }">
            <ng-template #header>
              <tr>
                <th pResizableColumn style="width: 210px">{{ i18n.t('col.request') }}</th>
                <th pResizableColumn style="width: 160px">{{ i18n.t('col.kind') }}</th>
                <th pResizableColumn style="width: 160px">{{ i18n.t('col.status') }}</th>
                <th pResizableColumn class="num" style="width: 130px">{{ i18n.t('col.estimate') }}</th>
              </tr>
            </ng-template>
            <ng-template #body let-r>
              <tr>
                <td class="wrap">{{ r.title }}</td>
                <td>{{ types.kind(r.type) }}</td>
                <td><g-status-chip [status]="r.status" /></td>
                <td class="num">{{ r.decideBy ? i18n.time(r.decideBy) : '' }}</td>
              </tr>
            </ng-template>
          </p-table>
        } @else {
          <ul class="rows">
            @for (r of store.pending(); track r.requestId) {
              <li>
                <span class="txt">{{ r.title }}</span>
                <g-status-chip [status]="r.status" />
                <span class="meta">{{ types.kind(r.type) }}</span>
                @if (r.decideBy) { <span class="meta when">{{ i18n.t('col.estimate') }} <b>{{ i18n.time(r.decideBy) }}</b></span> }
              </li>
            }
          </ul>
        }
      } @else if (store.loaded() && !store.failed()) {
        <p class="empty">{{ i18n.t('mine.pendingEmpty') }}</p>
      }
    </section>
    <section class="g-panel" aria-labelledby="hist-h">
      <header><h2 id="hist-h">{{ i18n.t('mine.history') }}</h2><span class="aside">{{ i18n.t('mine.last') }}</span></header>
      @if (store.settled().length) {
        @if (!phone()) {
          <p-table [rowTrackBy]="trackByRequestId" [value]="store.settled()" dataKey="requestId" styleClass="g-table" [resizableColumns]="true" columnResizeMode="expand" [tableStyle]="{ 'table-layout': 'fixed' }">
            <ng-template #header>
              <tr>
                <th pResizableColumn style="width: 210px">{{ i18n.t('col.request') }}</th>
                <th pResizableColumn style="width: 160px">{{ i18n.t('col.kind') }}</th>
                <th pResizableColumn style="width: 160px">{{ i18n.t('col.status') }}</th>
                <th pResizableColumn class="num" style="width: 130px">{{ i18n.t('col.date') }}</th>
              </tr>
            </ng-template>
            <ng-template #body let-r>
              <tr>
                <td class="wrap">{{ r.title }}</td>
                <td>{{ types.kind(r.type) }}</td>
                <td><g-status-chip [status]="r.status" /></td>
                <td class="num">{{ i18n.day(r.submittedAt) }}</td>
              </tr>
            </ng-template>
          </p-table>
        } @else {
          <ul class="rows">
            @for (r of store.settled(); track r.requestId) {
              <li>
                <span class="txt">{{ r.title }}</span>
                <g-status-chip [status]="r.status" />
                <span class="meta">{{ types.kind(r.type) }}</span>
                <span class="meta when">{{ i18n.day(r.submittedAt) }}</span>
              </li>
            }
          </ul>
        }
      } @else if (store.loaded() && !store.failed()) {
        <p class="empty">{{ i18n.t('mine.empty') }}</p>
      }
    </section>`,
  styles: `
    :host { display: grid; gap: 20px; }
    .title { margin-bottom: -6px; }
    .error { display: flex; align-items: center; gap: 12px; padding: 8px 12px; background: var(--g-no-tint); color: var(--g-no); border-radius: 4px; font-weight: 600; }
    .rows { list-style: none; margin: 0; padding: 0; border-top: 1px solid var(--g-rule); }
    .rows li { display: grid; grid-template-columns: minmax(0, 1fr) auto; gap: 6px 10px; align-items: start; padding: 10px 16px; border-bottom: 1px solid var(--g-rule-soft); }
    .rows li:last-child { border-bottom: 0; }
    .rows .txt { font-weight: 600; overflow-wrap: anywhere; }
    .rows g-status-chip { justify-self: end; }
    .rows .meta { color: var(--g-muted); font-size: 13px; overflow-wrap: anywhere; }
    .rows .meta b { color: var(--g-ink); }
    .rows .when { justify-self: end; white-space: nowrap; }
    @media (max-width: 720px) { :host { padding: 16px; } }
  `
})
export class MyRequestsPage {
  protected readonly i18n = inject(I18n);
  protected readonly store = inject(MyRequestsStore);
  protected readonly types = inject(RequestTypes);
  protected readonly phone = media('(max-width: 720px)');
  protected readonly trackByRequestId = trackByRequestId;
}
