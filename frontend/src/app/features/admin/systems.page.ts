import { NgTemplateOutlet } from '@angular/common';
import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { TableModule } from 'primeng/table';

import { AddedSystem, AdminSystem } from '../../api/models';
import { I18n } from '../../core/i18n/i18n.service';
import { MessageKey } from '../../core/i18n/tr';
import { media } from '../../core/media';
import { nameIn } from '../../core/request-types';
import { trackById } from '../../core/track';
import { CodeField } from '../../ui/code-field';
import { JustAsked } from '../../ui/just-asked';
import { OpenPanel } from './open-panel';
import { RowActions } from './row-actions';
import { SystemForm } from './system-form';
import { SystemHandover } from './system-handover';
import { SystemsStore } from './systems.store';

/** What is open above the list: the form to connect a system or to change one, or what is handed over for a system, once. */
type Panel =
  | { kind: 'add' }
  | { kind: 'edit'; system: AdminSystem }
  | { kind: 'handover'; system: AdminSystem; key: string; webhookSecret: string; title: MessageKey };

/** The actions that have a consequence, and so ask once before they are done. */
type Action = 'close' | 'renew' | 'reopen';

/** What each asks with: the text of its own button, and of the one that finishes it. */
const ASKING: Record<Action, { label: MessageKey; finish: MessageKey }> = {
  close: { label: 'common.close', finish: 'systems.finishClose' },
  renew: { label: 'systems.renew', finish: 'systems.finishRenew' },
  reopen: { label: 'systems.reopen', finish: 'systems.finishReopen' }
};

/**
 * The connected systems: connect, change, give a new key to, close and open them again. A table on a desk; on a phone
 * each system is an item of a list, with the same facts. The demo's own systems stay as shipped, so they offer nothing.
 * The key and the webhook secret of a system that was connected, or whose key was renewed, are held by the panel that
 * shows them, and by nothing else: they are gone when the panel closes.
 *
 * Giving a new key, closing a system and opening it again ask once, in place, as the trader's İptal et does: a new key
 * refuses the old one at once, a closed system's key is refused until it is opened again, and opening it brings that key
 * back. A new key and opening a system again ask for the admin's one-time code in that question. That, and the panel that the forms and the hand-overs open in, are shared with the page of the users
 * ({@link RowActions}, {@link OpenPanel}).
 */
@Component({
  selector: 'g-systems-page',
  imports: [NgTemplateOutlet, TableModule, CodeField, JustAsked, SystemForm, SystemHandover],
  providers: [SystemsStore],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <ng-template #actions let-s>
      @if (s.demo) {
        <span class="demo">{{ i18n.t('systems.demoSystem') }}</span>
      } @else {
        <button type="button" class="g-btn-sm" [attr.data-focus]="'edit-' + s.id" [disabled]="store.busy()" (click)="edit(s)">{{ i18n.t('systems.edit') }}<span class="sr-only"> {{ s.name }}</span></button>
        <ng-container *ngTemplateOutlet="asks; context: { $implicit: s, action: 'renew' }" />
        @if (!s.active) {
          <ng-container *ngTemplateOutlet="asks; context: { $implicit: s, action: 'reopen' }" />
        } @else {
          <ng-container *ngTemplateOutlet="asks; context: { $implicit: s, action: 'close' }" />
        }
      }
    </ng-template>
    <ng-template #asks let-s let-action="action">
      @if (rows.isAsked(s.id, action)) {
        <span class="confirm">
          @if (rows.asksForCode(action)) {
            <g-code-field [id]="rows.code.id" [(value)]="rows.code.value" [invalid]="rows.code.invalid()" errorId="row-admin-code-error" (entered)="rows.code.complete() && finish(s, action)" />
            @if (rows.code.problemText(); as message) { <span class="err" id="row-admin-code-error" role="alert">{{ message }}</span> }
          }
          <button type="button" class="g-btn-sm fill-no" [gJustAsked]="!rows.asksForCode(action)" [attr.data-focus]="rows.finishKey(action, s.id)" [disabled]="store.busy() || (rows.asksForCode(action) && !rows.code.complete())" (click)="finish(s, action)">{{ i18n.t(asking(action).finish) }}<span class="sr-only"> {{ s.name }}</span></button>
          <button type="button" class="g-btn-sm" [disabled]="store.busy()" (click)="rows.back(s.id, action)">{{ i18n.t('common.back') }}<span class="sr-only"> {{ s.name }}</span></button>
        </span>
      } @else {
        <button type="button" class="g-btn-sm" [attr.data-focus]="rows.buttonOf(action, s.id)" [disabled]="store.busy()" (click)="rows.ask(s.id, action)">{{ i18n.t(asking(action).label) }}<span class="sr-only"> {{ s.name }}</span></button>
      }
    </ng-template>
    <section class="g-panel" aria-labelledby="systems-h">
      <header>
        <h1 id="systems-h">{{ i18n.t('nav.systems') }}</h1>
        <button type="button" class="g-btn-sm add" data-focus="add" [disabled]="store.busy()" (click)="openAdd()">{{ i18n.t('systems.add') }}</button>
      </header>
      <div class="sr-only" aria-live="polite">{{ rows.announcement() }}</div>
      @if (store.failed()) { <p class="g-error" role="alert">{{ i18n.t('common.error') }} <button type="button" class="g-btn-sm" (click)="store.load()">{{ i18n.t('common.retry') }}</button></p> }
      @if (rows.problem(); as p) { <p class="g-error" role="alert">{{ p.name }}: {{ i18n.t(p.text) }}</p> }
      @for (p of panel.open(); track key(p)) {
        <div class="panel" data-focus="panel" role="region" tabindex="-1" aria-labelledby="system-panel-h">
          <h2 id="system-panel-h">{{ i18n.t(title(p)) }}</h2>
          @if (p.kind === 'handover') {
            <g-system-handover [system]="p.system" [key]="p.key" [webhookSecret]="p.webhookSecret" (closed)="closePanel()" />
          } @else {
            <g-system-form [system]="p.kind === 'edit' ? p.system : null" (added)="added($event)" (saved)="closePanel()" (closed)="closePanel()" />
          }
        </div>
      }
      @if (store.systems().length) {
        @if (!phone()) {
          <div class="g-scroll" role="region" tabindex="0" [attr.aria-label]="i18n.t('nav.systems')">
            <p-table [rowTrackBy]="trackById" [value]="store.systems()" dataKey="id" styleClass="g-table" [tableStyle]="tableStyle">
              <ng-template #header>
                <tr>
                  <th style="width: 170px">{{ i18n.t('col.name') }}</th>
                  <th style="width: 160px">{{ i18n.t('col.requestType') }}</th>
                  <th style="width: 170px">{{ i18n.t('col.code') }}</th>
                  <th style="width: 240px">{{ i18n.t('col.webhook') }}</th>
                  <th style="width: 80px">{{ i18n.t('col.status') }}</th>
                  <th><span class="sr-only">{{ i18n.t('col.action') }}</span></th>
                </tr>
              </ng-template>
              <ng-template #body let-s>
                <tr>
                  <td [attr.title]="s.name">{{ s.name }}</td>
                  <td [attr.title]="requestType(s)">{{ requestType(s) }}</td>
                  <td [attr.title]="s.code">{{ s.code }}</td>
                  <td [attr.title]="s.webhookUrl">{{ webhook(s) }}</td>
                  <td><span class="state" [class.off]="!s.active">{{ i18n.t(s.active ? 'systems.active' : 'systems.closed') }}</span></td>
                  <td class="wrap"><div class="acts"><ng-container *ngTemplateOutlet="actions; context: { $implicit: s }" /></div></td>
                </tr>
              </ng-template>
            </p-table>
          </div>
        } @else {
          <ul class="rows">
            @for (s of store.systems(); track s.id) {
              <li>
                <span class="txt">{{ s.name }}</span>
                <span class="state" [class.off]="!s.active">{{ i18n.t(s.active ? 'systems.active' : 'systems.closed') }}</span>
                <span class="meta">{{ i18n.t('col.requestType') }}: {{ requestType(s) }}</span>
                <span class="meta">{{ i18n.t('col.code') }}: {{ s.code }}</span>
                <span class="meta wide">{{ i18n.t('col.webhook') }}: {{ webhook(s) }}</span>
                <div class="acts"><ng-container *ngTemplateOutlet="actions; context: { $implicit: s }" /></div>
              </li>
            }
          </ul>
        }
      }
    </section>`,
  styleUrls: ['../../ui/phone-rows.css', './admin-rows.css']
})
export class SystemsPage {
  protected readonly i18n = inject(I18n);
  protected readonly store = inject(SystemsStore);
  protected readonly phone = media('(max-width: 720px)');
  protected readonly trackById = trackById;
  protected readonly tableStyle = { 'table-layout': 'fixed', 'min-width': '1180px' };

  /** The words of an action; a template hands the action over untyped. */
  protected asking(action: Action): { label: MessageKey; finish: MessageKey } {
    return ASKING[action];
  }
  /**
   * The question that is open, with the admin's code for a new key and for opening a system again, what the server turned
   * the last action down for, and how it ended, for a reader of the screen. Kapat and Yeniden aç are one place on a row.
   */
  protected readonly rows = new RowActions<Action>({
    busy: this.store.busy, failure: 'systems.actionFailed', toggle: ['close', 'reopen'], codes: ['renew', 'reopen']
  });
  /** The form to connect a system or to change one, or what is handed over: one at a time, above the list. */
  protected readonly panel = new OpenPanel<Panel>({ busy: this.store.busy, rows: this.rows });

  /** The request type in the language of the screen, in the other one when it has none in this one. */
  protected requestType(system: AdminSystem): string {
    return nameIn(this.i18n.lang(), system.requestTypeTr, system.requestTypeEn) ?? '';
  }

  /** Where the outcomes of a system's requests go, or a dash for a system that is asked for them instead. */
  protected webhook(system: AdminSystem): string {
    return system.webhookUrl ?? '–';
  }

  protected title(panel: Panel): MessageKey {
    return panel.kind === 'add' ? 'systems.add' : panel.kind === 'edit' ? 'systems.editTitle' : panel.title;
  }

  protected key(panel: Panel): string {
    return panel.kind === 'add' ? 'add' : `${panel.kind}:${panel.system.id}`;
  }

  /** Opening a panel takes the open question back. Nothing is made over while a change is on its way. */
  protected openAdd(): void {
    this.panel.show({ kind: 'add' }, 'add');
  }

  protected edit(system: AdminSystem): void {
    this.panel.show({ kind: 'edit', system }, `edit-${system.id}`);
  }

  protected finish(system: AdminSystem, action: Action): Promise<void> {
    switch (action) {
      case 'close': return this.close(system);
      case 'renew': return this.renew(system);
      case 'reopen': return this.reopen(system);
    }
  }

  /** A system was connected: the form gives way to what is handed over, with its key and its webhook secret in it. */
  protected added(added: AddedSystem): void {
    this.panel.handOver({ kind: 'handover', system: added.system, key: added.key, webhookSecret: added.webhookSecret, title: 'systems.added' });
  }

  /** Closes the panel, and gives the cursor back to what opened it. */
  protected closePanel(): void {
    this.panel.close();
  }

  /** Opens the system again with the admin's code, from its question: the key it has is accepted again. */
  private reopen(system: AdminSystem): Promise<void> {
    return this.rows.actWithCode(system.name, this.rows.buttonOf('reopen', system.id), async code => {
      await this.store.reopen(system.id, code);
      this.rows.announcement.set(`${system.name}: ${this.i18n.t('systems.active')}`);
    });
  }

  private close(system: AdminSystem): Promise<void> {
    return this.rows.act(system.name, this.rows.buttonOf('close', system.id), async () => {
      await this.store.close(system.id);
      this.rows.announcement.set(`${system.name}: ${this.i18n.t('systems.closed')}`);
    });
  }

  /** The new key and secret go to the panel, where the cursor goes; the button gets it back when the panel closes. */
  private renew(system: AdminSystem): Promise<void> {
    return this.rows.actWithCode(system.name, this.rows.buttonOf('renew', system.id), async code => {
      const renewed = await this.store.renewKey(system.id, code);
      this.panel.handOver(
        { kind: 'handover', system, key: renewed.key, webhookSecret: renewed.webhookSecret, title: 'systems.renewed' }, this.rows.buttonOf('renew', system.id));
    }, false);
  }
}
