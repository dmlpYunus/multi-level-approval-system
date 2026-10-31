import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { TableModule } from 'primeng/table';
import { firstValueFrom } from 'rxjs';

import { PolicyView } from '../../api/models';
import { Api } from '../../core/api.service';
import { trackByLevel } from '../../core/track';
import { I18n } from '../../core/i18n/i18n.service';
import { MessageKey } from '../../core/i18n/tr';
import { LevelBadge } from '../../ui/level-badge';

/** The severity levels and what each asks for. Editing is planned. */
@Component({
  selector: 'g-policies-page',
  imports: [TableModule, LevelBadge],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <section class="g-panel" aria-labelledby="pol-h">
      <header><h1 id="pol-h">{{ i18n.t('nav.policies') }}</h1></header>
      <div class="g-scroll" role="region" tabindex="0" [attr.aria-label]="i18n.t('nav.policies')">
      <p-table [rowTrackBy]="trackByLevel" [value]="policies()" dataKey="level" styleClass="g-table" [tableStyle]="{ 'table-layout': 'fixed', 'min-width': '760px' }">
        <ng-template #header>
          <tr>
            <th style="width: 150px">{{ i18n.t('col.level') }}</th>
            <th style="width: 280px">{{ i18n.t('col.quorum') }}</th>
            <th style="width: 120px">{{ i18n.t('col.timeout') }}</th>
            <th style="width: 100px">{{ i18n.t('col.code') }}</th>
            <th style="width: 100px">{{ i18n.t('col.sms') }}</th>
            <th style="width: 170px" class="planned">{{ i18n.t('policies.edit') }}</th>
          </tr>
        </ng-template>
        <ng-template #body let-p>
          <tr>
            <td><g-level-badge [level]="p.level" /></td>
            <td>{{ quorum(p) }}</td>
            <td>{{ minutes(p) ? i18n.t('common.minutes', { n: minutes(p) }) : i18n.t('policies.noTimeout') }}</td>
            <td>{{ i18n.t(p.policy.otpRequired ? 'common.yes' : 'common.no') }}</td>
            <td>{{ i18n.t(p.policy.smsEnabled ? 'common.yes' : 'common.no') }}</td>
            <td></td>
          </tr>
        </ng-template>
      </p-table>
      </div>
      <p class="note">{{ i18n.t('policies.note') }}</p>
    </section>`,
  styles: `:host { display: block; min-width: 0; }
    .planned { font-weight: 400; font-style: normal; }
    .note { padding: 8px 16px 12px; color: var(--g-muted); font-size: 12.5px; border-top: 1px solid var(--g-rule-soft); }`
})
export class PoliciesPage {
  protected readonly trackByLevel = trackByLevel;
  protected readonly i18n = inject(I18n);
  protected readonly policies = signal<PolicyView[]>([]);

  constructor() {
    void firstValueFrom(inject(Api).policies()).then(p => this.policies.set(p));
  }

  protected quorum(p: PolicyView): string {
    const q = p.policy.quorum;
    if (q.type === 'COUNT' && q.approvals === 1) return this.i18n.t('quorum.ONE');
    return this.i18n.t(`quorum.${q.type}` as MessageKey, { n: q.approvals ?? '' });
  }

  /** ISO-8601 durations such as PT45M or PT1H, in minutes. */
  protected minutes(p: PolicyView): number {
    const m = /PT(?:(\d+)H)?(?:(\d+)M)?/.exec(p.policy.timeout);
    return m ? Number(m[1] ?? 0) * 60 + Number(m[2] ?? 0) : 0;
  }
}
