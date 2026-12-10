import { NgTemplateOutlet } from '@angular/common';
import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { TableModule } from 'primeng/table';

import { PolicyView } from '../../api/models';
import { trackByLevel } from '../../core/track';
import { I18n } from '../../core/i18n/i18n.service';
import { MessageKey } from '../../core/i18n/tr';
import { media } from '../../core/media';
import { LevelBadge } from '../../ui/level-badge';
import { OpenPanel } from './open-panel';
import { PoliciesStore, minutesOf } from './policies.store';
import { PolicyForm } from './policy-form';
import { RowActions } from './row-actions';

/**
 * The severity levels and what each asks for. An admin changes the rule of every level above 0, row by row: Düzenle turns
 * the row into the form of its rule (one at a time), and Kaydet or Vazgeç turns it back, with the cursor on its Düzenle.
 * Level 0 always passes without approval and has no Düzenle.
 *
 * A table on a desk; below 720px, as for the users and the connected systems, each level is an item of a list with the same
 * facts, under the table's own names, and the same Düzenle, and the form takes the place of the item, its fields in as many
 * columns of at least 220px as fit (one on a narrow phone). A save is not asked about first (Kaydet is the step); what the
 * server turns down is told in the form, in the words of this app.
 */
@Component({
  selector: 'g-policies-page',
  imports: [NgTemplateOutlet, TableModule, LevelBadge, PolicyForm],
  providers: [PoliciesStore],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <ng-template #actions let-p>
      <button type="button" class="g-btn-sm" [attr.data-focus]="'edit-' + p.level" [disabled]="store.busy()" (click)="edit(p)">{{ i18n.t('policies.edit') }}<span class="sr-only"> {{ levelName(p.level) }}</span></button>
    </ng-template>
    <section class="g-panel" aria-labelledby="pol-h">
      <header><h1 id="pol-h">{{ i18n.t('nav.policies') }}</h1></header>
      <div class="sr-only" aria-live="polite">{{ rows.announcement() }}</div>
      @if (store.failed()) { <p class="g-error" role="alert">{{ i18n.t('common.error') }} <button type="button" class="g-btn-sm" (click)="store.load()">{{ i18n.t('common.retry') }}</button></p> }
      @if (store.policies().length) {
        @if (!phone()) {
          <div class="g-scroll" role="region" tabindex="0" [attr.aria-label]="i18n.t('nav.policies')">
            <p-table [rowTrackBy]="trackByLevel" [value]="store.policies()" dataKey="level" styleClass="g-table" [tableStyle]="{ 'table-layout': 'fixed', 'min-width': '880px' }">
              <ng-template #header>
                <tr>
                  <th style="width: 150px">{{ i18n.t('col.level') }}</th>
                  <th style="width: 280px">{{ i18n.t('col.quorum') }}</th>
                  <th style="width: 120px">{{ i18n.t('col.timeout') }}</th>
                  <th style="width: 100px">{{ i18n.t('col.code') }}</th>
                  <th style="width: 100px">{{ i18n.t('col.sms') }}</th>
                  <th><span class="sr-only">{{ i18n.t('col.action') }}</span></th>
                </tr>
              </ng-template>
              <ng-template #body let-p>
                @if (panel.current()?.level === p.level) {
                  <tr class="editing">
                    <td><g-level-badge [level]="p.level" /></td>
                    <td class="wrap" colspan="5"><g-policy-form [policy]="panel.current()!.policy" (saved)="saved(p.level)" (closed)="panel.close()" /></td>
                  </tr>
                } @else {
                  <tr>
                    <td><g-level-badge [level]="p.level" /></td>
                    <td>{{ quorum(p) }}</td>
                    <td>{{ minutes(p) ? i18n.t('common.minutes', { n: minutes(p) }) : i18n.t('policies.noTimeout') }}</td>
                    <td>{{ i18n.t(p.policy.otpRequired ? 'common.yes' : 'common.no') }}</td>
                    <td>{{ i18n.t(p.policy.smsEnabled ? 'common.yes' : 'common.no') }}</td>
                    <td class="wrap">@if (editable(p)) { <div class="acts"><ng-container *ngTemplateOutlet="actions; context: { $implicit: p }" /></div> }</td>
                  </tr>
                }
              </ng-template>
            </p-table>
          </div>
        } @else {
          <ul class="rows">
            @for (p of store.policies(); track p.level) {
              @if (panel.current()?.level === p.level) {
                <li class="editing">
                  <span class="txt wide"><g-level-badge [level]="p.level" /></span>
                  <g-policy-form class="wide" [policy]="panel.current()!.policy" (saved)="saved(p.level)" (closed)="panel.close()" />
                </li>
              } @else {
                <li>
                  <span class="txt wide"><g-level-badge [level]="p.level" /></span>
                  <span class="meta">{{ i18n.t('col.quorum') }}: {{ quorum(p) }}</span>
                  <span class="meta">{{ minutes(p) ? i18n.t('col.timeout') + ': ' + i18n.t('common.minutes', { n: minutes(p) }) : i18n.t('policies.noTimeout') }}</span>
                  <span class="meta">{{ i18n.t('col.code') }}: {{ i18n.t(p.policy.otpRequired ? 'common.yes' : 'common.no') }}</span>
                  <span class="meta">{{ i18n.t('col.sms') }}: {{ i18n.t(p.policy.smsEnabled ? 'common.yes' : 'common.no') }}</span>
                  @if (editable(p)) { <div class="acts"><ng-container *ngTemplateOutlet="actions; context: { $implicit: p }" /></div> }
                </li>
              }
            }
          </ul>
        }
      }
    </section>`,
  styleUrls: ['../../ui/phone-rows.css', './admin-rows.css'],
  styles: `tr.editing td, tr.editing:hover td { background: var(--g-white); vertical-align: top; padding-top: 12px; padding-bottom: 14px; }
    .rows li.editing { background: var(--g-white); }`
})
export class PoliciesPage {
  protected readonly trackByLevel = trackByLevel;
  protected readonly i18n = inject(I18n);
  protected readonly store = inject(PoliciesStore);
  protected readonly phone = media('(max-width: 720px)');
  /** How a row ended, for a reader of the screen, which cannot hear a row change; and the cursor going back to the button of the row. */
  protected readonly rows = new RowActions<never>({ busy: this.store.busy, failure: 'policies.saveFailed' });
  /**
   * The level whose row is a form, with the rule it had when the form opened: one at a time, and the cursor goes back to its
   * Düzenle when it is closed. The form is given that rule, not the row of the list, so that a list that is loaded again
   * while it is open does not take what is typed in it away.
   */
  protected readonly panel = new OpenPanel<{ level: number; policy: PolicyView }>({ busy: this.store.busy, rows: this.rows });

  /** Level 0 always passes without approval: its rule cannot change, so it has no Düzenle. */
  protected editable(p: PolicyView): boolean {
    return p.level > 0;
  }

  protected quorum(p: PolicyView): string {
    const q = p.policy.quorum;
    if (q.type === 'COUNT' && q.approvals === 1) return this.i18n.t('quorum.ONE');
    return this.i18n.t(`quorum.${q.type}` as MessageKey, { n: q.approvals ?? '' });
  }

  protected minutes(p: PolicyView): number {
    return minutesOf(p.policy.timeout);
  }

  /** `Seviye 3 (Orta)`, which tells a Düzenle from the others to a screen reader. */
  protected levelName(level: number): string {
    return this.i18n.t('level.label', { level, name: this.i18n.t(`level.${level}` as MessageKey) });
  }

  /**
   * Opens the form of a level in its row, which takes the one that was open back. Not while a save is on its way: a press
   * that comes then opens nothing and takes nothing back, the last announcement included.
   */
  protected edit(policy: PolicyView): void {
    if (this.store.busy()) return;
    this.rows.announcement.set('');
    this.panel.show({ level: policy.level, policy }, `edit-${policy.level}`);
  }

  /** The rule was saved: the row is the level as the server has it, the form closes, and the cursor goes back to Düzenle. */
  protected saved(level: number): void {
    this.rows.announcement.set(`${this.levelName(level)}: ${this.i18n.t('policies.saved')}`);
    this.panel.close();
  }
}
