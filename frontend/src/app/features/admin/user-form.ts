import { ChangeDetectionStrategy, Component, ElementRef, afterNextRender, computed, inject, input, linkedSignal, output, signal, viewChild } from '@angular/core';

import { AddedUser, AdminUser, NewUser, Role, UserChange } from '../../api/models';
import { I18n } from '../../core/i18n/i18n.service';
import { MessageKey } from '../../core/i18n/tr';
import { reasonOf, refusalText } from '../../core/refusal';
import { CodeField } from '../../ui/code-field';
import { FormChecks } from '../../ui/form-checks';
import { AdminCode, roleAsksForCode } from './admin-code';
import { UsersStore } from './users.store';

/** What the server takes of a user, so that a 400 is rare: the limits of `UserRules` in the backend. */
const NAME_MAX = 80;
const USERNAME = /^[a-z0-9][a-z0-9._-]{2,31}$/;
const PHONE = /^\+[1-9][0-9]{7,14}$/;
/** In ASCII: words of atom characters separated by single dots, an at sign, and a domain of at least two labels; at most 120 characters. */
const EMAIL = /^(?=.{1,120}$)[A-Za-z0-9!#$%&'*+/=?^_`{|}~-]+(?:\.[A-Za-z0-9!#$%&'*+/=?^_`{|}~-]+)*@[A-Za-z0-9]+(?:-+[A-Za-z0-9]+)*(?:\.[A-Za-z0-9]+(?:-+[A-Za-z0-9]+)*)+$/;

const ROLES: Role[] = ['TRADER', 'REQUESTER', 'APPROVER', 'ADMIN'];

type Field = 'name' | 'username' | 'email' | 'phone' | 'role' | 'level' | 'admin-code';

/**
 * The fields of a user: all of `NewUser` to add one, and those of `UserChange` for a person who is there, whose user
 * name and role are told and cannot be typed, as they never change. An approver has a level, from 1 to the highest
 * level that has a rule, and nobody else has one. Adding an approver or an admin takes the admin's one-time code, in a
 * field under the others ({@link AdminCode}). What is wrong shows from the first try on, under its field; what the server
 * turns down shows in the words of this app (its own `detail` is English), under the user name when the user name is
 * taken, under the code when the code is turned down, and above the buttons otherwise.
 */
@Component({
  selector: 'g-user-form',
  imports: [CodeField],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <form #form class="g-form" novalidate (submit)="$event.preventDefault(); submit()">
      @if (user(); as person) {
        <dl class="g-facts">
          <div><dt>{{ i18n.t('col.username') }}</dt><dd>{{ person.username }}</dd></div>
          <div><dt>{{ i18n.t('col.role') }}</dt><dd>{{ i18n.t(roleKey(person.role)) }}</dd></div>
        </dl>
      }
      <div class="fields">
        <div class="field">
          <label for="uf-name">{{ i18n.t('col.name') }}</label>
          <input #first id="uf-name" class="in" type="text" autocomplete="off" maxlength="80" [value]="name()" (input)="name.set(typed($event))"
                 [attr.aria-invalid]="checks.invalid('name')" [attr.aria-describedby]="checks.describedBy('name')" />
          @if (checks.shown().name; as message) { <small class="err" id="uf-name-err">{{ i18n.t(message) }}</small> }
        </div>
        @if (!user()) {
          <div class="field">
            <label for="uf-username">{{ i18n.t('col.username') }}</label>
            <input id="uf-username" class="in" type="text" autocomplete="off" autocapitalize="none" spellcheck="false" maxlength="32" [value]="username()" (input)="username.set(typed($event))"
                   [attr.aria-invalid]="checks.invalid('username')" [attr.aria-describedby]="checks.describedBy('username')" />
            @if (checks.shown().username; as message) { <small class="err" id="uf-username-err">{{ i18n.t(message) }}</small> }
          </div>
        }
        <div class="field">
          <label for="uf-email">{{ i18n.t('col.email') }}</label>
          <input id="uf-email" class="in" type="email" autocomplete="off" spellcheck="false" maxlength="120" [value]="email()" (input)="email.set(typed($event))"
                 [attr.aria-invalid]="checks.invalid('email')" [attr.aria-describedby]="checks.describedBy('email')" />
          @if (checks.shown().email; as message) { <small class="err" id="uf-email-err">{{ i18n.t(message) }}</small> }
        </div>
        <div class="field">
          <label for="uf-phone">{{ i18n.t('col.phone') }}</label>
          <input id="uf-phone" class="in" type="tel" autocomplete="off" maxlength="16" [value]="phone()" (input)="phone.set(typed($event))"
                 [attr.aria-invalid]="checks.invalid('phone')" [attr.aria-describedby]="checks.describedBy('phone')" />
          @if (checks.shown().phone; as message) { <small class="err" id="uf-phone-err">{{ i18n.t(message) }}</small> }
        </div>
        @if (!user()) {
          <div class="field">
            <label for="uf-role">{{ i18n.t('col.role') }}</label>
            <select id="uf-role" class="in" [attr.aria-invalid]="checks.invalid('role')" [attr.aria-describedby]="checks.describedBy('role')" (change)="chooseRole($event)">
              <option value="" [selected]="role() === ''">{{ i18n.t('users.choose') }}</option>
              @for (r of roles; track r) { <option [value]="r" [selected]="role() === r">{{ i18n.t(roleKey(r)) }}</option> }
            </select>
            @if (checks.shown().role; as message) { <small class="err" id="uf-role-err">{{ i18n.t(message) }}</small> }
          </div>
        }
        @if (asksForLevel()) {
          <div class="field">
            <label for="uf-level">{{ i18n.t('col.level') }}</label>
            <select id="uf-level" class="in" [attr.aria-invalid]="checks.invalid('level')" [attr.aria-describedby]="checks.describedBy('level')" (change)="chooseLevel($event)">
              <option value="" [selected]="level() === null">{{ i18n.t('users.choose') }}</option>
              @for (l of store.levels(); track l) { <option [value]="l" [selected]="level() === l">{{ l }} {{ i18n.t(levelKey(l)) }}</option> }
            </select>
            @if (checks.shown().level; as message) { <small class="err" id="uf-level-err">{{ i18n.t(message) }}</small> }
          </div>
        }
      </div>
      @if (asksForCode()) {
        <div class="field">
          <g-code-field [id]="code.id" [(value)]="code.value" [invalid]="code.invalid(checks.invalid('admin-code'))" errorId="uf-admin-code-err" />
          @if (code.problemText(); as message) { <small class="err" id="uf-admin-code-err" role="alert">{{ i18n.t(message) }}</small> }
          @else if (checks.shown()['admin-code']; as message) { <small class="err" id="uf-admin-code-err">{{ i18n.t(message) }}</small> }
        </div>
      }
      @if (checks.failure(); as message) { <p class="error" role="alert">{{ i18n.t(message) }}</p> }
      <div class="actions">
        <button type="submit" class="g-btn primary" [disabled]="store.busy()" [attr.aria-busy]="store.busy()">{{ i18n.t(user() ? 'common.save' : 'users.addSubmit') }}</button>
        <button type="button" class="g-btn ghost" [disabled]="store.busy()" (click)="checks.leave()">{{ i18n.t('common.back') }}</button>
      </div>
    </form>`,
  styles: `:host { display: block; }`
})
export class UserForm {
  protected readonly i18n = inject(I18n);
  protected readonly store = inject(UsersStore);
  private readonly first = viewChild<ElementRef<HTMLInputElement>>('first');
  private readonly form = viewChild<ElementRef<HTMLFormElement>>('form');

  /** The person to change; none to add a new one. */
  readonly user = input<AdminUser | null>(null);
  /** A user was added: they are in it, with the one-time password to hand over. */
  readonly added = output<AddedUser>();
  /** The changes were saved. */
  readonly saved = output<void>();
  readonly closed = output<void>();

  /** What is wrong, from the first try on, and the rest of what the forms of the admin screens do with their checks. */
  protected readonly checks = new FormChecks<Field>({ prefix: 'uf', errors: () => this.errors(), form: () => this.form()?.nativeElement, busy: this.store.busy, closed: this.closed });

  protected readonly roles = ROLES;
  protected readonly name = linkedSignal(() => this.user()?.displayName ?? '');
  protected readonly username = signal('');
  protected readonly email = linkedSignal(() => this.user()?.email ?? '');
  protected readonly phone = linkedSignal(() => this.user()?.phoneNumber ?? '');
  protected readonly role = signal<Role | ''>('');
  protected readonly level = linkedSignal<number | null>(() => this.user()?.approvalLevel ?? null);

  /** An approver has a level, which a person who is there has by their role, and a new user by the role that is chosen. */
  protected readonly asksForLevel = computed(() => (this.user()?.role ?? this.role()) === 'APPROVER');
  /** Adding an approver or an admin takes the admin's code; adding anyone else, or changing a person, does not. */
  protected readonly asksForCode = computed(() => {
    const role = this.role();
    return !this.user() && role !== '' && roleAsksForCode(role);
  });
  protected readonly code = new AdminCode('uf-admin-code');
  protected readonly errors = computed(() => {
    const found: Partial<Record<Field, MessageKey>> = {};
    const name = this.name().trim();
    if (!name || name.length > NAME_MAX) found.name = 'users.errName';
    if (!this.user()) {
      const username = this.username().trim();
      if (!USERNAME.test(username)) found.username = 'users.errUsername';
      else if (username === this.checks.taken()) found.username = 'refusal.USERNAME_TAKEN';
      if (!this.role()) found.role = 'users.errRole';
    }
    if (!EMAIL.test(this.email().trim())) found.email = 'users.errEmail';
    if (!PHONE.test(this.phone().trim())) found.phone = 'users.errPhone';
    if (this.asksForLevel() && !this.store.levels().includes(this.level() ?? 0)) found.level = 'users.errLevel';
    if (this.asksForCode() && !this.code.complete()) found['admin-code'] = 'code.errLength';
    return found;
  });

  constructor() {
    afterNextRender(() => this.first()?.nativeElement.focus());
  }

  protected typed(event: Event): string {
    return (event.target as HTMLInputElement | HTMLSelectElement).value;
  }

  protected chooseRole(event: Event): void {
    const chosen = this.typed(event);
    this.role.set(ROLES.find(role => role === chosen) ?? '');
  }

  protected chooseLevel(event: Event): void {
    this.level.set(Number(this.typed(event)) || null);
  }

  protected roleKey(role: Role): MessageKey {
    return `roleName.${role}`;
  }

  protected levelKey(level: number): MessageKey {
    return `level.${level}` as MessageKey;
  }

  protected async submit(): Promise<void> {
    this.code.begin();
    if (!this.checks.begin()) return;
    const code = this.asksForCode() ? this.code.value() : undefined;
    try {
      const person = this.user();
      if (person) {
        await this.store.change(person.id, this.change());
        this.saved.emit();
      } else {
        const added = await this.store.add(this.newUser(), code);
        if (code) this.code.used();
        this.added.emit(added);
      }
    } catch (e) {
      if (code && this.code.failed(e)) return;
      if (reasonOf(e) === 'USERNAME_TAKEN') {
        this.checks.taken.set(this.username().trim());
        this.checks.focusFirstError();
      } else {
        this.checks.failure.set(refusalText(e, 'users.saveFailed'));
      }
    }
  }

  /** The level of an approver only: nobody else has one, whatever was chosen before the role changed. */
  private newUser(): NewUser {
    const role = this.role() as Role;
    return {
      displayName: this.name().trim(), username: this.username().trim(), email: this.email().trim(), phoneNumber: this.phone().trim(), role,
      ...(role === 'APPROVER' && { approvalLevel: this.level()! })
    };
  }

  private change(): UserChange {
    return {
      displayName: this.name().trim(), email: this.email().trim(), phoneNumber: this.phone().trim(),
      ...(this.asksForLevel() && { approvalLevel: this.level()! })
    };
  }
}
