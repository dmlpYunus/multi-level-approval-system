import { NgTemplateOutlet } from '@angular/common';
import { ChangeDetectionStrategy, Component, ElementRef, Injector, afterNextRender, computed, inject, signal, viewChild } from '@angular/core';
import { TableModule } from 'primeng/table';

import { AddedUser, AdminUser } from '../../api/models';
import { AppConfig } from '../../core/app-config';
import { Auth } from '../../core/auth/auth.service';
import { I18n } from '../../core/i18n/i18n.service';
import { MessageKey } from '../../core/i18n/tr';
import { media } from '../../core/media';
import { refusalText } from '../../core/refusal';
import { trackById } from '../../core/track';
import { LevelBadge } from '../../ui/level-badge';
import { UserForm } from './user-form';
import { UserHandover } from './user-handover';
import { UsersStore } from './users.store';

/** What is open above the list: the form to add a user or to change one, or what is handed over for a person, once. */
type Panel =
  | { kind: 'add' }
  | { kind: 'edit'; user: AdminUser }
  | { kind: 'handover'; user: AdminUser; password: string | null; title: MessageKey };

/** The actions that have a consequence, and so ask once before they are done. */
type Action = 'close' | 'password' | 'code';

/** What each asks with: the text of its own button, and of the one that finishes it. */
const ASKING: Record<Action, { label: MessageKey; finish: MessageKey }> = {
  close: { label: 'common.close', finish: 'users.finishClose' },
  password: { label: 'users.resetPassword', finish: 'users.finishPassword' },
  code: { label: 'users.resetCode', finish: 'users.finishCode' }
};

/**
 * The users: add, change, close and open them again, and, outside the demo, give a person a new one-time password or
 * take their phone away. Tables on a desk; on a phone each user is an item of a list, with the same facts. The demo's
 * own accounts stay as shipped, so they offer nothing. The one-time password of a user that was added or reset is held by
 * the panel that shows it, and by nothing else: it is gone when the panel closes.
 *
 * Closing a user and resetting a password or a phone ask once, in place, as the trader's İptal et does: the button gives
 * way to one that finishes it and one that gives it up. The row of the admin who is signed in has no Kapat and no
 * Şifreyi sıfırla, which the server refuses or which would sign the admin out before the new password is read; their
 * own Kodu sıfırla signs them out as soon as it is done.
 */
@Component({
  selector: 'g-users-page',
  imports: [NgTemplateOutlet, TableModule, LevelBadge, UserForm, UserHandover],
  providers: [UsersStore],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <ng-template #actions let-u>
      @if (u.demo) {
        <span class="demo">{{ i18n.t('users.demoAccount') }}</span>
      } @else {
        <button type="button" class="g-btn-sm" [attr.data-focus]="'edit-' + u.id" [disabled]="store.busy()" (click)="edit(u)">{{ i18n.t('users.edit') }}<span class="sr-only"> {{ u.displayName }}</span></button>
        @if (!u.active) {
          <button type="button" class="g-btn-sm" [attr.data-focus]="'toggle-' + u.id" [disabled]="store.busy()" (click)="reopen(u)">{{ i18n.t('users.reopen') }}<span class="sr-only"> {{ u.displayName }}</span></button>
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
      @if (confirming()?.id === u.id && confirming()?.action === action) {
        <span class="confirm">
          <button type="button" class="g-btn-sm fill-no" [attr.data-focus]="'finish-' + action + '-' + u.id" [disabled]="store.busy()" (click)="finish(u, action)">{{ i18n.t(asking[action].finish) }}<span class="sr-only"> {{ u.displayName }}</span></button>
          <button type="button" class="g-btn-sm" [disabled]="store.busy()" (click)="back(u, action)">{{ i18n.t('common.back') }}<span class="sr-only"> {{ u.displayName }}</span></button>
        </span>
      } @else {
        <button type="button" class="g-btn-sm" [attr.data-focus]="buttonOf(action, u.id)" [disabled]="store.busy()" (click)="ask(u, action)">{{ i18n.t(asking[action].label) }}<span class="sr-only"> {{ u.displayName }}</span></button>
      }
    </ng-template>
    <section class="g-panel" aria-labelledby="users-h">
      <header>
        <h1 id="users-h">{{ i18n.t('nav.users') }}</h1>
        <button type="button" class="g-btn-sm add" data-focus="add" [disabled]="store.busy()" (click)="openAdd()">{{ i18n.t('users.add') }}</button>
      </header>
      <div class="sr-only" aria-live="polite">{{ announcement() }}</div>
      @if (store.failed()) { <p class="error" role="alert">{{ i18n.t('common.error') }} <button type="button" class="g-btn-sm" (click)="store.load()">{{ i18n.t('common.retry') }}</button></p> }
      @if (problem(); as p) { <p class="error" role="alert">{{ p.name }}: {{ i18n.t(p.text) }}</p> }
      @for (p of open(); track key(p)) {
        <div #box class="panel" role="region" tabindex="-1" aria-labelledby="user-panel-h">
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
                <tr>
                  <th style="width: 160px">{{ i18n.t('col.name') }}</th>
                  <th style="width: 130px">{{ i18n.t('col.username') }}</th>
                  <th style="width: 110px">{{ i18n.t('col.role') }}</th>
                  <th style="width: 110px">{{ i18n.t('col.level') }}</th>
                  <th style="width: 190px">{{ i18n.t('col.email') }}</th>
                  <th style="width: 140px">{{ i18n.t('col.phone') }}</th>
                  <th style="width: 80px">{{ i18n.t('col.status') }}</th>
                  @if (!inDemo()) { <th style="width: 140px">{{ i18n.t('col.verification') }}</th> }
                  <th><span class="sr-only">{{ i18n.t('col.action') }}</span></th>
                </tr>
              </ng-template>
              <ng-template #body let-u>
                <tr>
                  <td>{{ u.displayName }}</td>
                  <td>{{ u.username }}</td>
                  <td>{{ roleName(u) }}</td>
                  <td>@if (u.approvalLevel != null) { <g-level-badge [level]="u.approvalLevel" /> }</td>
                  <td [attr.title]="u.email">{{ u.email }}</td>
                  <td>{{ u.phoneNumber }}</td>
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
  styles: `
    :host { display: block; min-width: 0; }
    .g-panel > header .add { margin-left: auto; }
    .error { display: flex; align-items: center; gap: 12px; margin: 0 16px 12px; padding: 8px 12px; background: var(--g-no-tint); color: var(--g-no); border-radius: 4px; font-weight: 600; }
    .panel { display: grid; gap: 12px; margin: 0 16px 14px; padding: 12px 14px 14px; background: var(--g-white); border: 1px solid var(--g-acc); border-radius: 6px; animation: g-in .2s ease-out; }
    .panel:focus { outline: none; }
    .panel:focus-visible { outline: 2px solid var(--g-acc); outline-offset: 2px; }
    .panel h2 { font-size: 14px; }
    .state.off, .demo { color: var(--g-muted); }
    .acts { display: flex; flex-wrap: wrap; gap: 6px; }
    .confirm { display: inline-flex; gap: 6px; }
    .rows { list-style: none; margin: 0; padding: 0; border-top: 1px solid var(--g-rule); }
    .rows li { display: grid; grid-template-columns: minmax(0, 1fr) auto; gap: 6px 10px; align-items: start; padding: 10px 16px; border-bottom: 1px solid var(--g-rule-soft); }
    .rows li:last-child { border-bottom: 0; }
    .rows .txt { font-weight: 600; overflow-wrap: anywhere; }
    .rows .state { justify-self: end; }
    .rows .meta { color: var(--g-muted); font-size: 13px; overflow-wrap: anywhere; }
    .rows .role { justify-self: end; }
    .rows .wide, .rows .acts { grid-column: 1 / -1; }
    @keyframes g-in { from { opacity: .35; transform: translateY(3px); } to { opacity: 1; transform: none; } }
    @media (max-width: 720px) { :host { padding: 16px; } }
  `
})
export class UsersPage {
  protected readonly i18n = inject(I18n);
  protected readonly store = inject(UsersStore);
  private readonly config = inject(AppConfig);
  private readonly auth = inject(Auth);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);
  private readonly box = viewChild<ElementRef<HTMLElement>>('box');
  protected readonly phone = media('(max-width: 720px)');
  protected readonly trackById = trackById;

  /** Outside the demo, people finish a first login, and passwords and phones are reset; a server that could not say is taken for outside it. */
  protected readonly inDemo = computed(() => this.config.demo() === true);
  protected readonly tableStyle = computed(() => ({ 'table-layout': 'fixed', 'min-width': this.inDemo() ? '1080px' : '1300px' }));
  protected readonly panel = signal<Panel | null>(null);
  /** The panel as a list of one, so that a form for another person is a new form, with nothing in it of the one before. */
  protected readonly open = computed(() => {
    const panel = this.panel();
    return panel ? [panel] : [];
  });
  protected readonly asking = ASKING;
  /** The admin who is signed in, whose own row offers no Kapat and no Şifreyi sıfırla. */
  protected readonly me = computed(() => this.auth.user()?.id);
  /** The question that is open, if one is: which action, for whom. One at a time on the page. */
  protected readonly confirming = signal<{ id: string; action: Action } | null>(null);
  /** What the server turned the last action of a row down for, with the name of the person it was for. */
  protected readonly problem = signal<{ name: string; text: MessageKey } | null>(null);
  /** How the last action of a row ended, for a reader of the screen: the row changes, and a reader would not hear it. */
  protected readonly announcement = signal('');
  /** What opened the panel, which gets the cursor back when it closes. */
  private opener = 'add';

  protected roleName(user: AdminUser): string {
    return this.i18n.t(`roleName.${user.role}`);
  }

  protected title(panel: Panel): MessageKey {
    return panel.kind === 'add' ? 'users.add' : panel.kind === 'edit' ? 'users.editTitle' : panel.title;
  }

  protected key(panel: Panel): string {
    return panel.kind === 'add' ? 'add' : `${panel.kind}:${panel.user.id}`;
  }

  /** The key of the button that starts an action, which gets the cursor back. */
  protected buttonOf(action: Action, id: string): string {
    return `${action === 'close' ? 'toggle' : action}-${id}`;
  }

  /** Opening a panel, or doing something else, takes the open question back. Nothing is made over while a change is on its way. */
  protected openAdd(): void {
    if (this.store.busy()) return;
    this.confirming.set(null);
    this.problem.set(null);
    this.opener = 'add';
    this.panel.set({ kind: 'add' });
  }

  protected edit(user: AdminUser): void {
    if (this.store.busy()) return;
    this.confirming.set(null);
    this.problem.set(null);
    this.opener = `edit-${user.id}`;
    this.panel.set({ kind: 'edit', user });
  }

  /** Asks once before an action that has a consequence: its button gives way in place to the one that finishes it, which gets the cursor. */
  protected ask(user: AdminUser, action: Action): void {
    if (this.store.busy()) return;
    this.confirming.set({ id: user.id, action });
    this.giveBackTheCursor(`finish-${action}-${user.id}`);
  }

  /** Gives the question up, and the cursor back to the button that asked it. */
  protected back(user: AdminUser, action: Action): void {
    this.confirming.set(null);
    this.giveBackTheCursor(this.buttonOf(action, user.id));
  }

  protected finish(user: AdminUser, action: Action): Promise<void> {
    return action === 'close' ? this.close(user) : action === 'password' ? this.resetPassword(user) : this.resetCode(user);
  }

  /** A user was added: the form gives way to what is handed over, with the one-time password in it. */
  protected added(added: AddedUser): void {
    this.handOver(added.user, added.oneTimePassword, 'users.added');
  }

  /** Closes the panel, and gives the cursor back to what opened it. */
  protected closePanel(): void {
    if (!this.panel()) return;
    this.panel.set(null);
    this.giveBackTheCursor(this.opener);
  }

  protected reopen(user: AdminUser): Promise<void> {
    return this.act(user, this.buttonOf('close', user.id), async () => {
      await this.store.reopen(user.id);
      this.announcement.set(`${user.displayName}: ${this.i18n.t('users.active')}`);
    });
  }

  private close(user: AdminUser): Promise<void> {
    return this.act(user, this.buttonOf('close', user.id), async () => {
      await this.store.close(user.id);
      this.announcement.set(`${user.displayName}: ${this.i18n.t('users.closed')}`);
    });
  }

  /**
   * Takes the person's phone away. For the admin's own it ends every token they hold, this session's too, so that the
   * list would be refused: they are signed out as they are by Çıkış, at once and without a notice that the session
   * expired, and the next login asks them for a phone.
   */
  private resetCode(user: AdminUser): Promise<void> {
    const own = user.id === this.me();
    return this.act(user, this.buttonOf('code', user.id), async () => {
      if (own) {
        await this.store.resetCode(user.id, false);
        this.auth.logout();
        return;
      }
      await this.store.resetCode(user.id);
      this.announcement.set(`${user.displayName}: ${this.i18n.t('users.setupPending')}`);
    }, !own);
  }

  /** The new one-time password goes to the panel, where the cursor goes; the button gets it back when the panel closes. */
  private resetPassword(user: AdminUser): Promise<void> {
    return this.act(user, this.buttonOf('password', user.id), async () => {
      const reset = await this.store.resetPassword(user.id);
      this.opener = `password-${user.id}`;
      this.handOver(user, reset.oneTimePassword, 'users.passwordReset');
    }, false);
  }

  /**
   * Does something to a person, one thing at a time. The message of the one before is gone; what the server turns it
   * down for is said in the words of this app; and the cursor goes back to the button of the row, which the action may
   * have replaced, unless the action took it somewhere (a {@code cursorBack} of false) and did not fail.
   */
  private async act(user: AdminUser, button: string, action: () => Promise<void>, cursorBack = true): Promise<void> {
    if (this.store.busy()) return;
    this.confirming.set(null);
    this.problem.set(null);
    let failed = false;
    try {
      await action();
    } catch (e) {
      failed = true;
      this.problem.set({ name: user.displayName, text: refusalText(e, 'users.actionFailed') });
    }
    if (failed || cursorBack) this.giveBackTheCursor(button);
  }

  private handOver(user: AdminUser, password: string | null, title: MessageKey): void {
    this.panel.set({ kind: 'handover', user, password, title });
    afterNextRender(() => this.box()?.nativeElement.focus(), { injector: this.injector });
  }

  private giveBackTheCursor(button: string): void {
    afterNextRender(() => this.host.nativeElement.querySelector<HTMLElement>(`[data-focus="${button}"]`)?.focus(), { injector: this.injector });
  }
}
