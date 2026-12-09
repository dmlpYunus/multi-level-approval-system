import { NgTemplateOutlet } from '@angular/common';
import { ChangeDetectionStrategy, Component, computed, inject } from '@angular/core';
import { TableModule } from 'primeng/table';

import { AddedUser, AdminUser } from '../../api/models';
import { AppConfig } from '../../core/app-config';
import { Auth } from '../../core/auth/auth.service';
import { I18n } from '../../core/i18n/i18n.service';
import { MessageKey } from '../../core/i18n/tr';
import { media } from '../../core/media';
import { trackById } from '../../core/track';
import { CodeField } from '../../ui/code-field';
import { JustAsked } from '../../ui/just-asked';
import { LevelBadge } from '../../ui/level-badge';
import { roleAsksForCode } from './admin-code';
import { OpenPanel } from './open-panel';
import { RowActions } from './row-actions';
import { UserForm } from './user-form';
import { UserHandover } from './user-handover';
import { UsersStore } from './users.store';

/** What is open above the list: the form to add a user or to change one, or what is handed over for a person, once. */
type Panel =
  | { kind: 'add' }
  | { kind: 'edit'; user: AdminUser }
  | { kind: 'handover'; user: AdminUser; password: string | null; title: MessageKey };

/** The actions that have a consequence, and so ask once before they are done. Opening an account again asks only for an approver or an admin. */
type Action = 'close' | 'password' | 'code' | 'reopen';

/** What each asks with: the text of its own button, and of the one that finishes it. */
const ASKING: Record<Action, { label: MessageKey; finish: MessageKey }> = {
  close: { label: 'common.close', finish: 'users.finishClose' },
  password: { label: 'users.resetPassword', finish: 'users.finishPassword' },
  code: { label: 'users.resetCode', finish: 'users.finishCode' },
  reopen: { label: 'users.reopen', finish: 'users.finishReopen' }
};

/**
 * The users: add, change, close and open them again, and, outside the demo, give a person a new one-time password or
 * take their phone away. Tables on a desk; on a phone each user is an item of a list, with the same facts. The demo's
 * own accounts stay as shipped, so they offer nothing. The one-time password of a user that was added or reset is held by
 * the panel that shows it, and by nothing else: it is gone when the panel closes.
 *
 * Closing a user and resetting a password or a phone ask once, in place, as the trader's İptal et does: the button gives
 * way to one that finishes it and one that gives it up. A reset, and opening the account of an approver or an admin
 * again, ask for the admin's one-time code in that question; the account of anyone else opens at once. That, and the panel
 * that the forms and the hand-overs open in, are shared with the page of the systems ({@link RowActions},
 * {@link OpenPanel}). The row of the admin who is signed in has no Kapat and no Şifreyi sıfırla, which the server refuses
 * or which would sign the admin out before the new password is read; their own Kodu sıfırla signs them out as soon as it
 * is done.
 */
@Component({
  selector: 'g-users-page',
  imports: [NgTemplateOutlet, TableModule, CodeField, JustAsked, LevelBadge, UserForm, UserHandover],
  providers: [UsersStore],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <ng-template #actions let-u>
      @if (u.demo) {
        <span class="demo">{{ i18n.t('users.demoAccount') }}</span>
      } @else {
        <button type="button" class="g-btn-sm" [attr.data-focus]="'edit-' + u.id" [disabled]="store.busy()" (click)="edit(u)">{{ i18n.t('users.edit') }}<span class="sr-only"> {{ u.displayName }}</span></button>
        @if (!u.active) {
          @if (reopenAsksForCode(u)) {
            <ng-container *ngTemplateOutlet="asks; context: { $implicit: u, action: 'reopen' }" />
          } @else {
            <button type="button" class="g-btn-sm" [attr.data-focus]="rows.buttonOf('close', u.id)" [disabled]="store.busy()" (click)="reopen(u)">{{ i18n.t('users.reopen') }}<span class="sr-only"> {{ u.displayName }}</span></button>
          }
        } @else if (u.id !== me()) {
          <ng-container *ngTemplateOutlet="asks; context: { $implicit: u, action: 'close' }" />
        }
        @if (!inDemo()) {
          @if (u.id !== me()) { <ng-container *ngTemplateOutlet="asks; context: { $implicit: u, action: 'password' }" /> }
          @if (u.role === 'APPROVER' || u.role === 'ADMIN') { <ng-container *ngTemplateOutlet="asks; context: { $implicit: u, action: 'code' }" /> }
        }
      }
    </ng-template>
    <ng-template #asks let-u let-action="action">
      @if (rows.isAsked(u.id, action)) {
        <span class="confirm">
          @if (rows.asksForCode(action)) {
            <g-code-field [id]="rows.code.id" [(value)]="rows.code.value" [invalid]="rows.code.invalid()" errorId="row-admin-code-error" (entered)="rows.code.complete() && finish(u, action)" />
            @if (rows.code.problemText(); as message) { <span class="err" id="row-admin-code-error" role="alert">{{ message }}</span> }
          }
          <button type="button" class="g-btn-sm fill-no" [gJustAsked]="!rows.asksForCode(action)" [attr.data-focus]="rows.finishKey(action, u.id)" [disabled]="store.busy() || (rows.asksForCode(action) && !rows.code.complete())" (click)="finish(u, action)">{{ i18n.t(asking(action).finish) }}<span class="sr-only"> {{ u.displayName }}</span></button>
          <button type="button" class="g-btn-sm" [disabled]="store.busy()" (click)="rows.back(u.id, action)">{{ i18n.t('common.back') }}<span class="sr-only"> {{ u.displayName }}</span></button>
        </span>
      } @else {
        <button type="button" class="g-btn-sm" [attr.data-focus]="rows.buttonOf(action, u.id)" [disabled]="store.busy()" (click)="rows.ask(u.id, action)">{{ i18n.t(asking(action).label) }}<span class="sr-only"> {{ u.displayName }}</span></button>
      }
    </ng-template>
    <section class="g-panel" aria-labelledby="users-h">
      <header>
        <h1 id="users-h">{{ i18n.t('nav.users') }}</h1>
        <button type="button" class="g-btn-sm add" data-focus="add" [disabled]="store.busy()" (click)="openAdd()">{{ i18n.t('users.add') }}</button>
      </header>
      <div class="sr-only" aria-live="polite">{{ rows.announcement() }}</div>
      @if (store.failed()) { <p class="g-error" role="alert">{{ i18n.t('common.error') }} <button type="button" class="g-btn-sm" (click)="store.load()">{{ i18n.t('common.retry') }}</button></p> }
      @if (rows.problem(); as p) { <p class="g-error" role="alert">{{ p.name }}: {{ i18n.t(p.text) }}</p> }
      @for (p of panel.open(); track key(p)) {
        <div class="panel" data-focus="panel" role="region" tabindex="-1" aria-labelledby="user-panel-h">
          <h2 id="user-panel-h">{{ i18n.t(title(p)) }}</h2>
          @if (p.kind === 'handover') {
            <g-user-handover [user]="p.user" [password]="p.password" (closed)="closePanel()" />
          } @else {
            <g-user-form [user]="p.kind === 'edit' ? p.user : null" (added)="added($event)" (saved)="closePanel()" (closed)="closePanel()" />
          }
        </div>
      }
      @if (store.users().length) {
        @if (!phone()) {
          <div class="g-scroll" role="region" tabindex="0" [attr.aria-label]="i18n.t('nav.users')">
            <p-table [rowTrackBy]="trackById" [value]="store.users()" dataKey="id" styleClass="g-table" [tableStyle]="tableStyle()">
              <ng-template #header>
                <!-- With the actions, 216 pixels, and the e-mail, which has what is left (162 pixels at the least), the table is 1210 pixels: a 1280-pixel window
                     leaves it 1230, and 1213 beside a scrollbar, so the actions stay in view. They wrap, a question's buttons too.
                     A Turkish number, +90 and ten digits, fits its column whole. A name, a username, an e-mail or a number that is
                     cut short is whole on hover. -->
                <tr>
                  <th style="width: 150px">{{ i18n.t('col.name') }}</th>
                  <th style="width: 120px">{{ i18n.t('col.username') }}</th>
                  <th style="width: 100px">{{ i18n.t('col.role') }}</th>
                  <th style="width: 116px">{{ i18n.t('col.level') }}</th>
                  <th>{{ i18n.t('col.email') }}</th>
                  <th style="width: 144px">{{ i18n.t('col.phone') }}</th>
                  <th style="width: 72px">{{ i18n.t('col.status') }}</th>
                  @if (!inDemo()) { <th style="width: 130px">{{ i18n.t('col.verification') }}</th> }
                  <th style="width: 216px"><span class="sr-only">{{ i18n.t('col.action') }}</span></th>
                </tr>
              </ng-template>
              <ng-template #body let-u>
                <tr>
                  <td [attr.title]="u.displayName">{{ u.displayName }}</td>
                  <td [attr.title]="u.username">{{ u.username }}</td>
                  <td>{{ roleName(u) }}</td>
                  <td>@if (u.approvalLevel != null) { <g-level-badge [level]="u.approvalLevel" /> }</td>
                  <td [attr.title]="u.email">{{ u.email }}</td>
                  <td [attr.title]="u.phoneNumber">{{ u.phoneNumber }}</td>
                  <td><span class="state" [class.off]="!u.active">{{ i18n.t(u.active ? 'users.active' : 'users.closed') }}</span></td>
                  @if (!inDemo()) { <td>{{ i18n.t(u.ready ? 'users.ready' : 'users.setupPending') }}</td> }
                  <td class="wrap"><div class="acts"><ng-container *ngTemplateOutlet="actions; context: { $implicit: u }" /></div></td>
                </tr>
              </ng-template>
            </p-table>
          </div>
        } @else {
          <ul class="rows">
            @for (u of store.users(); track u.id) {
              <li>
                <span class="txt">{{ u.displayName }}</span>
                <span class="state" [class.off]="!u.active">{{ i18n.t(u.active ? 'users.active' : 'users.closed') }}</span>
                <span class="meta">{{ u.username }}</span>
                <span class="meta role">{{ roleName(u) }} @if (u.approvalLevel != null) { <g-level-badge [level]="u.approvalLevel" /> }</span>
                <span class="meta wide">{{ u.email }}</span>
                <span class="meta wide">{{ u.phoneNumber }}</span>
                @if (!inDemo()) { <span class="meta wide">{{ i18n.t('col.verification') }}: {{ i18n.t(u.ready ? 'users.ready' : 'users.setupPending') }}</span> }
                <div class="acts"><ng-container *ngTemplateOutlet="actions; context: { $implicit: u }" /></div>
              </li>
            }
          </ul>
        }
      }
    </section>`,
  styleUrls: ['../../ui/phone-rows.css', './admin-rows.css'],
  styles: `.rows .role { justify-self: end; }`
})
export class UsersPage {
  protected readonly i18n = inject(I18n);
  protected readonly store = inject(UsersStore);
  private readonly config = inject(AppConfig);
  private readonly auth = inject(Auth);
  protected readonly phone = media('(max-width: 720px)');
  protected readonly trackById = trackById;

  /** Outside the demo, people finish a first login, and passwords and phones are reset; a server that could not say is taken for outside it. */
  protected readonly inDemo = computed(() => this.config.demo() === true);
  protected readonly tableStyle = computed(() => ({ 'table-layout': 'fixed', 'min-width': this.inDemo() ? '1080px' : '1210px' }));
  /** The words of an action; a template hands the action over untyped. */
  protected asking(action: Action): { label: MessageKey; finish: MessageKey } {
    return ASKING[action];
  }
  /** The admin who is signed in, whose own row offers no Kapat and no Şifreyi sıfırla. */
  protected readonly me = computed(() => this.auth.user()?.id);
  /**
   * The question that is open, with the admin's code where it asks for one, what the server turned the last action down
   * for, and how it ended, for a reader of the screen. Kapat and Yeniden aç, at once or asking first, are one place on a row.
   */
  protected readonly rows = new RowActions<Action>({
    busy: this.store.busy, failure: 'users.actionFailed', toggle: ['close', 'reopen'], codes: ['password', 'code', 'reopen']
  });
  /** The form to add a user or to change one, or what is handed over: one at a time, above the list. */
  protected readonly panel = new OpenPanel<Panel>({ busy: this.store.busy, rows: this.rows });

  protected roleName(user: AdminUser): string {
    return this.i18n.t(`roleName.${user.role}`);
  }

  /** Whether opening the person's account again asks for the admin's code, and so asks first: an approver's or an admin's does. */
  protected reopenAsksForCode(user: AdminUser): boolean {
    return roleAsksForCode(user.role);
  }

  protected title(panel: Panel): MessageKey {
    return panel.kind === 'add' ? 'users.add' : panel.kind === 'edit' ? 'users.editTitle' : panel.title;
  }

  protected key(panel: Panel): string {
    return panel.kind === 'add' ? 'add' : `${panel.kind}:${panel.user.id}`;
  }

  /** Opening a panel takes the open question back. Nothing is made over while a change is on its way. */
  protected openAdd(): void {
    this.panel.show({ kind: 'add' }, 'add');
  }

  protected edit(user: AdminUser): void {
    this.panel.show({ kind: 'edit', user }, `edit-${user.id}`);
  }

  protected finish(user: AdminUser, action: Action): Promise<void> {
    switch (action) {
      case 'close': return this.close(user);
      case 'password': return this.resetPassword(user);
      case 'code': return this.resetCode(user);
      case 'reopen': return this.reopen(user);
    }
  }

  /** A user was added: the form gives way to what is handed over, with the one-time password in it. */
  protected added(added: AddedUser): void {
    this.panel.handOver({ kind: 'handover', user: added.user, password: added.oneTimePassword, title: 'users.added' });
  }

  /** Closes the panel, and gives the cursor back to what opened it. */
  protected closePanel(): void {
    this.panel.close();
  }

  /** Opens the account again: an approver's or an admin's with the admin's code, from its question; anyone else's at once. */
  protected reopen(user: AdminUser): Promise<void> {
    const button = this.rows.buttonOf('close', user.id);
    const opened = () => this.rows.announcement.set(`${user.displayName}: ${this.i18n.t('users.active')}`);
    if (!this.reopenAsksForCode(user)) {
      return this.rows.act(user.displayName, button, async () => {
        await this.store.reopen(user.id);
        opened();
      });
    }
    return this.rows.actWithCode(user.displayName, button, async code => {
      await this.store.reopen(user.id, code);
      opened();
    });
  }

  private close(user: AdminUser): Promise<void> {
    return this.rows.act(user.displayName, this.rows.buttonOf('close', user.id), async () => {
      await this.store.close(user.id);
      this.rows.announcement.set(`${user.displayName}: ${this.i18n.t('users.closed')}`);
    });
  }

  /**
   * Takes the person's phone away. For the admin's own it ends every token they hold, this session's too, so that the
   * list would be refused: they are signed out as they are by Çıkış, at once and without a notice that the session
   * expired, and the next login asks them for a phone.
   */
  private resetCode(user: AdminUser): Promise<void> {
    const own = user.id === this.me();
    return this.rows.actWithCode(user.displayName, this.rows.buttonOf('code', user.id), async code => {
      if (own) {
        await this.store.resetCode(user.id, code, false);
        this.auth.logout();
        return;
      }
      await this.store.resetCode(user.id, code);
      this.rows.announcement.set(`${user.displayName}: ${this.i18n.t('users.setupPending')}`);
    }, !own);
  }

  /** The new one-time password goes to the panel, where the cursor goes; the button gets it back when the panel closes. */
  private resetPassword(user: AdminUser): Promise<void> {
    return this.rows.actWithCode(user.displayName, this.rows.buttonOf('password', user.id), async code => {
      const reset = await this.store.resetPassword(user.id, code);
      this.panel.handOver({ kind: 'handover', user, password: reset.oneTimePassword, title: 'users.passwordReset' }, this.rows.buttonOf('password', user.id));
    }, false);
  }
}
