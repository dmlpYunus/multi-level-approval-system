import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { TableModule } from 'primeng/table';

import { I18n } from '../../core/i18n/i18n.service';
import { trackByRequestId } from '../../core/track';
import { StatusChip } from '../../ui/status-chip';
import { MyRequestsStore } from './my-requests.store';

/**
 * Taleplerim: the requests the connected systems sent for me, with their status and, while they wait, when the result
 * is due. Never a level, counts, approvers or reasons, and no actions: the requests come from the systems.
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
        <p-table [rowTrackBy]="trackByRequestId" [value]="store.pending()" dataKey="requestId" styleClass="g-table" [resizableColumns]="true" columnResizeMode="expand" [tableStyle]="{ 'table-layout': 'fixed' }">
          <ng-template #header>
            <tr>
              <th pResizableColumn style="width: 300px">{{ i18n.t('col.request') }}</th>
              <th pResizableColumn style="width: 160px">{{ i18n.t('col.kind') }}</th>
              <th pResizableColumn style="width: 160px">{{ i18n.t('col.status') }}</th>
              <th pResizableColumn class="num" style="width: 130px">{{ i18n.t('col.estimate') }}</th>
            </tr>
          </ng-template>
          <ng-template #body let-r>
            <tr>
              <td class="wrap">{{ r.title }}</td>
              <td>{{ r.kind ?? r.type }}</td>
              <td><g-status-chip [status]="r.status" /></td>
              <td class="num">{{ r.decideBy ? i18n.time(r.decideBy) : '' }}</td>
            </tr>
          </ng-template>
        </p-table>
      } @else if (store.loaded() && !store.failed()) {
        <p class="empty">{{ i18n.t('mine.pendingEmpty') }}</p>
      }
    </section>
    <section class="g-panel" aria-labelledby="hist-h">
      <header><h2 id="hist-h">{{ i18n.t('mine.history') }}</h2><span class="aside">{{ i18n.t('mine.last') }}</span></header>
      @if (store.settled().length) {
        <p-table [rowTrackBy]="trackByRequestId" [value]="store.settled()" dataKey="requestId" styleClass="g-table" [resizableColumns]="true" columnResizeMode="expand" [tableStyle]="{ 'table-layout': 'fixed' }">
          <ng-template #header>
            <tr>
              <th pResizableColumn style="width: 300px">{{ i18n.t('col.request') }}</th>
              <th pResizableColumn style="width: 160px">{{ i18n.t('col.kind') }}</th>
              <th pResizableColumn style="width: 160px">{{ i18n.t('col.status') }}</th>
              <th pResizableColumn class="num" style="width: 130px">{{ i18n.t('col.date') }}</th>
            </tr>
          </ng-template>
          <ng-template #body let-r>
            <tr>
              <td class="wrap">{{ r.title }}</td>
              <td>{{ r.kind ?? r.type }}</td>
              <td><g-status-chip [status]="r.status" /></td>
              <td class="num">{{ i18n.day(r.submittedAt) }}</td>
            </tr>
          </ng-template>
        </p-table>
      } @else if (store.loaded() && !store.failed()) {
        <p class="empty">{{ i18n.t('mine.empty') }}</p>
      }
    </section>`,
  styles: `
    :host { display: grid; gap: 20px; }
    .title { margin-bottom: -6px; }
    .error { display: flex; align-items: center; gap: 12px; padding: 8px 12px; background: var(--g-no-tint); color: var(--g-no); border-radius: 4px; font-weight: 600; }
    @media (max-width: 720px) { :host { padding: 16px; } }
  `
})
export class MyRequestsPage {
  protected readonly i18n = inject(I18n);
  protected readonly store = inject(MyRequestsStore);
  protected readonly trackByRequestId = trackByRequestId;
}
