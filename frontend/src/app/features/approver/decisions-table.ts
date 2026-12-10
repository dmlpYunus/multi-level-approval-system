import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';
import { TableModule } from 'primeng/table';

import { ApprovalView, OrderView, UserSummary, VoteView } from '../../api/models';
import { Auth } from '../../core/auth/auth.service';
import { trackById } from '../../core/track';
import { I18n } from '../../core/i18n/i18n.service';
import { media } from '../../core/media';
import { RequestTypes } from '../../core/request-types';
import { isOrder, requestText } from '../../core/subject';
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
        @if (!phone()) {
          <p-table [rowTrackBy]="trackById" [value]="decided()" dataKey="id" styleClass="g-table" [resizableColumns]="true" columnResizeMode="expand" [tableStyle]="{ 'table-layout': 'fixed' }">
            <ng-template #header>
              <!-- 1210 pixels, as wide as a 1280-pixel window leaves. The type holds its longest name (Mass announcement), the result its longest chip (Awaiting approval) and the
                   time its longest day (28 Sept 23:59) whole; the votes, which wrap, give up the room for them. -->
              <tr>
                <th pResizableColumn style="width: 168px">{{ i18n.t('col.kind') }}</th>
                <th pResizableColumn style="width: 280px">{{ i18n.t('col.request') }}</th>
                <th pResizableColumn style="width: 110px">{{ i18n.t('col.yourDecision') }}</th>
                <th pResizableColumn style="width: 162px">{{ i18n.t('col.result') }}</th>
                <th pResizableColumn class="num" style="width: 112px">{{ i18n.t('col.time') }}</th>
                <th pResizableColumn style="width: 378px">{{ i18n.t('col.votesReasons') }}</th>
              </tr>
            </ng-template>
            <ng-template #body let-a>
              <tr>
                <td>{{ types.kind(a.subject.type) }}</td>
                <td>{{ text(a) }}</td>
                <td>@if (mine(a); as v) { <g-status-chip [status]="verdict(v)" [label]="verdictLabel(v)" /> }</td>
                <td><g-status-chip [status]="a.status" /></td>
                <td class="num">@if (mine(a); as v) { {{ i18n.day(v.decidedAt) }} {{ i18n.time(v.decidedAt) }} }</td>
                <td class="wrap">{{ votes(a) }}</td>
              </tr>
            </ng-template>
          </p-table>
        } @else {
          <ul class="rows">
            @for (a of decided(); track a.id) {
              <li>
                <span class="txt">{{ text(a) }}</span>
                <g-status-chip [status]="a.status" />
                <span class="meta">{{ types.kind(a.subject.type) }}</span>
                @let v = mine(a);
                @if (v) {
                  <span class="meta when">{{ i18n.day(v.decidedAt) }} {{ i18n.time(v.decidedAt) }}</span>
                  <span class="meta wide">{{ i18n.t('col.yourDecision') }} <g-status-chip [status]="verdict(v)" [label]="verdictLabel(v)" /></span>
                }
                @if (votes(a); as list) { <span class="meta wide">{{ list }}</span> }
              </li>
            }
          </ul>
        }
      } @else if (loaded()) {
        <p class="empty">{{ i18n.t(heading() === 'nav.decisions' ? 'decisions.empty' : 'today.empty') }}</p>
      }
    </section>`,
  styleUrl: '../../ui/phone-rows.css',
  styles: `:host { display: block; min-width: 0; }`
})
export class DecisionsTable {
  protected readonly trackById = trackById;
  protected readonly i18n = inject(I18n);
  protected readonly types = inject(RequestTypes);
  private readonly auth = inject(Auth);
  protected readonly phone = media('(max-width: 720px)');
  /** Whether the list has been loaded, and well: before that, or after a failure, it says nothing of being empty. */
  readonly loaded = input(false);
  readonly decided = input.required<ApprovalView[]>();
  readonly orders = input<Record<string, OrderView>>({});
  readonly users = input<Record<string, UserSummary>>({});
  readonly heading = input<'today.title' | 'nav.decisions'>('today.title');
  protected readonly title = computed(() => this.i18n.t(this.heading()));

  protected text(a: ApprovalView): string {
    return requestText(this.i18n, a, isOrder(a.subject) ? this.orders()[a.subject.id] ?? null : null);
  }

  protected mine(a: ApprovalView): VoteView | undefined {
    return a.votes?.find(v => v.approverId === this.auth.user()?.id);
  }

  protected verdict(v: VoteView): 'APPROVED' | 'REJECTED' {
    return v.verdict === 'APPROVE' ? 'APPROVED' : 'REJECTED';
  }

  protected verdictLabel(v: VoteView): string {
    return this.i18n.t(v.verdict === 'APPROVE' ? 'today.approve' : 'today.reject');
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
