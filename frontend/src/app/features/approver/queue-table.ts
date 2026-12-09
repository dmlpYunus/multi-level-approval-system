import { ChangeDetectionStrategy, Component, inject, input, output } from '@angular/core';
import { TableModule } from 'primeng/table';

import { UserSummary } from '../../api/models';
import { trackByApproval } from '../../core/track';
import { I18n } from '../../core/i18n/i18n.service';
import { media } from '../../core/media';
import { RequestTypes } from '../../core/request-types';
import { requestText } from '../../core/subject';
import { Countdown } from '../../ui/countdown';
import { LevelBadge } from '../../ui/level-badge';
import { Row } from '../../core/request-subjects';

/** Requests waiting for my decision, the most urgent first; columns resize like a spreadsheet. */
@Component({
  selector: 'g-queue-table',
  imports: [TableModule, Countdown, LevelBadge],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <section class="g-panel" aria-labelledby="queue-h">
      <header><h1 id="queue-h">{{ i18n.t('nav.queue') }}</h1><span class="aside">{{ i18n.t('queue.sorted') }}</span></header>
      @if (rows().length) {
        @if (!phone()) {
          <p-table [rowTrackBy]="trackByApproval" [value]="rows()" dataKey="approval.id" styleClass="g-table" [resizableColumns]="true" columnResizeMode="expand" [tableStyle]="{ 'table-layout': 'fixed' }">
            <ng-template #header>
              <tr>
                <th pResizableColumn style="width: 120px">{{ i18n.t('col.level') }}</th>
                <th pResizableColumn style="width: 140px">{{ i18n.t('col.kind') }}</th>
                <th pResizableColumn style="width: 290px">{{ i18n.t('col.request') }}</th>
                <th pResizableColumn style="width: 170px">{{ i18n.t('col.requester') }}</th>
                <th pResizableColumn style="width: 220px">{{ i18n.t('col.votes') }}</th>
                <th pResizableColumn class="num" style="width: 110px">{{ i18n.t('col.left') }}</th>
              </tr>
            </ng-template>
            <ng-template #body let-r>
              <tr [class.is-current]="r.approval.id === selectedId()">
                <td><g-level-badge [level]="r.approval.level" /></td>
                <td>{{ types.kind(r.approval.subject.type) }}</td>
                <td><button type="button" class="g-pick" [attr.aria-current]="r.approval.id === selectedId()" (click)="selected.emit(r.approval.id)">
                  @if (r.context?.ratio >= 2) { <span class="g-mark"><i class="pi pi-exclamation-triangle" aria-hidden="true"></i><span class="sr-only">{{ i18n.t('queue.ratioWarn', { ratio: i18n.number(r.context.ratio, 1) }) }}</span><span aria-hidden="true">{{ i18n.number(r.context.ratio, 1) }}×</span></span> }
                  @if (r.approval.quorumReduced) { <span class="g-mark" [attr.title]="i18n.t('leaf.reduced')"><i class="pi pi-arrow-down" aria-hidden="true"></i><span class="sr-only">{{ i18n.t('leaf.reduced') }}</span></span> }
                  <span class="txt">{{ text(r) }}</span></button></td>
                <td>{{ users()[r.approval.requesterId]?.displayName }}</td>
                <td>{{ i18n.t('counts', { approvals: r.approval.approvals, needed: r.approval.requiredApprovals, rejections: r.approval.rejections }) }}</td>
                <td class="num"><g-countdown [deadline]="r.approval.deadline" /></td>
              </tr>
            </ng-template>
          </p-table>
        } @else {
          <ul class="rows">
            @for (r of rows(); track r.approval.id) {
              <li>
                <button type="button" class="g-pick" [attr.aria-current]="r.approval.id === selectedId()" (click)="selected.emit(r.approval.id)">
                  @if (r.context?.ratio >= 2) { <span class="g-mark"><i class="pi pi-exclamation-triangle" aria-hidden="true"></i><span class="sr-only">{{ i18n.t('queue.ratioWarn', { ratio: i18n.number(r.context.ratio, 1) }) }}</span><span aria-hidden="true">{{ i18n.number(r.context.ratio, 1) }}×</span></span> }
                  @if (r.approval.quorumReduced) { <span class="g-mark" [attr.title]="i18n.t('leaf.reduced')"><i class="pi pi-arrow-down" aria-hidden="true"></i><span class="sr-only">{{ i18n.t('leaf.reduced') }}</span></span> }
                  <span class="txt">{{ text(r) }}</span></button>
                <g-level-badge [level]="r.approval.level" />
                <span class="meta">{{ types.kind(r.approval.subject.type) }}</span>
                <span class="meta when"><g-countdown [deadline]="r.approval.deadline" [suffix]="true" /></span>
                <span class="meta wide">{{ i18n.t('col.requester') }} <b>{{ users()[r.approval.requesterId]?.displayName }}</b></span>
                <span class="meta wide">{{ i18n.t('col.votes') }} <b>{{ i18n.t('counts', { approvals: r.approval.approvals, needed: r.approval.requiredApprovals, rejections: r.approval.rejections }) }}</b></span>
              </li>
            }
          </ul>
        }
      } @else if (loaded()) {
        <p class="empty">{{ i18n.t('queue.empty') }}</p>
      }
    </section>`,
  styleUrl: '../../ui/phone-rows.css',
  styles: `
    :host { display: block; min-width: 0; }
    .txt { overflow: hidden; text-overflow: ellipsis; }
  `
})
export class QueueTable {
  protected readonly trackByApproval = trackByApproval;
  protected readonly i18n = inject(I18n);
  protected readonly types = inject(RequestTypes);
  protected readonly phone = media('(max-width: 720px)');
  readonly rows = input.required<Row[]>();
  readonly users = input<Record<string, UserSummary>>({});
  readonly selectedId = input<string | null>(null);
  readonly loaded = input(false);
  readonly selected = output<string>();

  protected text(row: Row): string {
    return requestText(this.i18n, row.approval, row.order);
  }
}
