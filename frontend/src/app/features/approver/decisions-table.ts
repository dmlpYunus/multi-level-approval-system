import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';
import { TableModule } from 'primeng/table';

import { ApprovalView, OrderView, UserSummary, VoteView } from '../../api/models';
import { Auth } from '../../core/auth/auth.service';
import { trackById } from '../../core/track';
import { I18n } from '../../core/i18n/i18n.service';
import { StatusChip } from '../../ui/status-chip';

/** What I decided, with every vote on those requests and the reasons given. */
@Component({
  selector: 'g-decisions-table',
  imports: [TableModule, StatusChip],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <section class="g-panel" aria-labelledby="dec-h">
      <header>@if (heading() === 'nav.decisions') { <h1 id="dec-h">{{ title() }}</h1> } @else { <h2 id="dec-h">{{ title() }}</h2> }</header>
      @if (decided().length) {
        <p-table [rowTrackBy]="trackById" [value]="decided()" dataKey="id" styleClass="g-table" [resizableColumns]="true" columnResizeMode="expand" [tableStyle]="{ 'table-layout': 'fixed' }">
          <ng-template #header>
            <tr>
              <th pResizableColumn style="width: 150px">{{ i18n.t('col.request') }}</th>
              <th pResizableColumn class="num" style="width: 150px">{{ i18n.t('col.amount') }}</th>
              <th pResizableColumn style="width: 110px">{{ i18n.t('col.yourDecision') }}</th>
              <th pResizableColumn style="width: 130px">{{ i18n.t('col.result') }}</th>
              <th pResizableColumn class="num" style="width: 90px">{{ i18n.t('col.time') }}</th>
              <th pResizableColumn style="width: 520px">{{ i18n.t('col.votesReasons') }}</th>
            </tr>
          </ng-template>
          <ng-template #body let-a>
            <tr>
              <td><b>{{ orders()[a.subject.id]?.symbol }}</b> {{ side(a) }}</td>
              <td class="num">{{ orders()[a.subject.id] ? i18n.money(orders()[a.subject.id].amount) : '' }}</td>
              <td>@if (mine(a); as v) { <g-status-chip [status]="v.verdict === 'APPROVE' ? 'APPROVED' : 'REJECTED'" [label]="i18n.t(v.verdict === 'APPROVE' ? 'today.approve' : 'today.reject')" /> }</td>
              <td><g-status-chip [status]="a.status" /></td>
              <td class="num">@if (mine(a); as v) { {{ i18n.day(v.decidedAt) }} {{ i18n.time(v.decidedAt) }} }</td>
              <td class="wrap">{{ votes(a) }}</td>
            </tr>
          </ng-template>
        </p-table>
      } @else {
        <p class="empty">{{ i18n.t(heading() === 'nav.decisions' ? 'decisions.empty' : 'today.empty') }}</p>
      }
    </section>`,
  styles: `:host { display: block; min-width: 0; }`
})
export class DecisionsTable {
  protected readonly trackById = trackById;
  protected readonly i18n = inject(I18n);
  private readonly auth = inject(Auth);
  readonly decided = input.required<ApprovalView[]>();
  readonly orders = input<Record<string, OrderView>>({});
  readonly users = input<Record<string, UserSummary>>({});
  readonly heading = input<'today.title' | 'nav.decisions'>('today.title');
  protected readonly title = computed(() => this.i18n.t(this.heading()));

  protected side(a: ApprovalView): string {
    const o = this.orders()[a.subject.id];
    return o ? this.i18n.t(o.side === 'BUY' ? 'side.BUY' : 'side.SELL') : '';
  }

  protected mine(a: ApprovalView): VoteView | undefined {
    return a.votes?.find(v => v.approverId === this.auth.user()?.id);
  }

  protected votes(a: ApprovalView): string {
    const me = this.auth.user()?.id;
    return (a.votes ?? []).map(v => {
      const name = this.users()[v.approverId]?.displayName ?? '';
      const who = v.approverId === me ? this.i18n.t('vote.you', { name }) : name;
      const what = this.i18n.t(v.verdict === 'APPROVE' ? 'vote.approved' : 'vote.rejected');
      return `${who} ${what}, ${this.i18n.time(v.decidedAt)}${v.reason ? `. ${this.i18n.t('today.reason')} “${v.reason}”` : ''}`;
    }).join('; ');
  }
}
