import { ChangeDetectionStrategy, Component, ElementRef, Injector, afterNextRender, computed, inject, input, linkedSignal, output, signal, viewChild } from '@angular/core';

import { AddedUser, AdminUser, NewUser, Role, UserChange } from '../../api/models';
import { I18n } from '../../core/i18n/i18n.service';
import { MessageKey } from '../../core/i18n/tr';
import { reasonOf, refusalText } from '../../core/refusal';
import { UsersStore } from './users.store';

/** What the server takes of a user, so that a 400 is rare: the limits of `UserRules` in the backend. */
const NAME_MAX = 80;
const USERNAME = /^[a-z0-9][a-z0-9._-]{2,31}$/;
const PHONE = /^\+[1-9][0-9]{7,14}$/;
/** In ASCII: words of atom characters separated by single dots, an at sign, and a domain of at least two labels; at most 120 characters. */
const EMAIL = /^(?=.{1,120}$)[A-Za-z0-9!#$%&'*+/=?^_`{|}~-]+(?:\.[A-Za-z0-9!#$%&'*+/=?^_`{|}~-]+)*@[A-Za-z0-9]+(?:-+[A-Za-z0-9]+)*(?:\.[A-Za-z0-9]+(?:-+[A-Za-z0-9]+)*)+$/;

const ROLES: Role[] = ['TRADER', 'REQUESTER', 'APPROVER', 'ADMIN'];

type Field = 'name' | 'username' | 'email' | 'phone' | 'role' | 'level';

/**
 * The fields of a user: all of `NewUser` to add one, and those of `UserChange` for a person who is there, whose user
 * name and role are told and cannot be typed, as they never change. An approver has a level, from 1 to the highest
 * level that has a rule, and nobody else has one. What is wrong shows from the first try on, under its field; what the
 * server turns down shows in the words of this app (its own `detail` is English), under the user name when the user
 * name is taken and above the buttons otherwise.
 */
@Component({
  selector: 'g-user-form',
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
                 [attr.aria-invalid]="invalid('name')" [attr.aria-describedby]="describedBy('name')" />
          @if (shown().name; as message) { <small class="err" id="uf-name-err">{{ i18n.t(message) }}</small> }
        </div>
        @if (!user()) {
          <div class="field">
            <label for="uf-username">{{ i18n.t('col.username') }}</label>
            <input id="uf-username" class="in" type="text" autocomplete="off" autocapitalize="none" spellcheck="false" maxlength="32" [value]="username()" (input)="username.set(typed($event))"
                   [attr.aria-invalid]="invalid('username')" [attr.aria-describedby]="describedBy('username')" />
            @if (shown().username; as message) { <small class="err" id="uf-username-err">{{ i18n.t(message) }}</small> }
          </div>
        }
        <div class="field">
          <label for="uf-email">{{ i18n.t('col.email') }}</label>
          <input id="uf-email" class="in" type="email" autocomplete="off" spellcheck="false" maxlength="120" [value]="email()" (input)="email.set(typed($event))"
                 [attr.aria-invalid]="invalid('email')" [attr.aria-describedby]="describedBy('email')" />
          @if (shown().email; as message) { <small class="err" id="uf-email-err">{{ i18n.t(message) }}</small> }
        </div>
        <div class="field">
          <label for="uf-phone">{{ i18n.t('col.phone') }}</label>
          <input id="uf-phone" class="in" type="tel" autocomplete="off" maxlength="16" [value]="phone()" (input)="phone.set(typed($event))"
                 [attr.aria-invalid]="invalid('phone')" [attr.aria-describedby]="describedBy('phone')" />
          @if (shown().phone; as message) { <small class="err" id="uf-phone-err">{{ i18n.t(message) }}</small> }
        </div>
        @if (!user()) {
          <div class="field">
            <label for="uf-role">{{ i18n.t('col.role') }}</label>
            <select id="uf-role" class="in" [attr.aria-invalid]="invalid('role')" [attr.aria-describedby]="describedBy('role')" (change)="chooseRole($event)">
              <option value="" [selected]="role() === ''">{{ i18n.t('users.choose') }}</option>
              @for (r of roles; track r) { <option [value]="r" [selected]="role() === r">{{ i18n.t(roleKey(r)) }}</option> }
            </select>
            @if (shown().role; as message) { <small class="err" id="uf-role-err">{{ i18n.t(message) }}</small> }
          </div>
        }
        @if (asksForLevel()) {
          <div class="field">
            <label for="uf-level">{{ i18n.t('col.level') }}</label>
            <select id="uf-level" class="in" [attr.aria-invalid]="invalid('level')" [attr.aria-describedby]="describedBy('level')" (change)="chooseLevel($event)">
              <option value="" [selected]="level() === null">{{ i18n.t('users.choose') }}</option>
              @for (l of store.levels(); track l) { <option [value]="l" [selected]="level() === l">{{ l }} {{ i18n.t(levelKey(l)) }}</option> }
            </select>
            @if (shown().level; as message) { <small class="err" id="uf-level-err">{{ i18n.t(message) }}</small> }
          </div>
        }
      </div>
      @if (failure(); as message) { <p class="error" role="alert">{{ i18n.t(message) }}</p> }
      <div class="actions">
        <button type="submit" class="g-btn primary" [disabled]="store.busy()" [attr.aria-busy]="store.busy()">{{ i18n.t(user() ? 'common.save' : 'users.addSubmit') }}</button>
        <button type="button" class="g-btn ghost" [disabled]="store.busy()" (click)="leave()">{{ i18n.t('common.back') }}</button>
      </div>
    </form>`,
  styles: `:host { display: block; }`
})
export class UserForm {
  protected readonly i18n = inject(I18n);
  protected readonly store = inject(UsersStore);
  private readonly injector = inject(Injector);
  private readonly first = viewChild<ElementRef<HTMLInputElement>>('first');
  private readonly form = viewChild<ElementRef<HTMLFormElement>>('form');

  /** The person to change; none to add a new one. */
  readonly user = input<AdminUser | null>(null);
  /** A user was added: they are in it, with the one-time password to hand over. */
  readonly added = output<AddedUser>();
  /** The changes were saved. */
  readonly saved = output<void>();
  readonly closed = output<void>();

  protected readonly roles = ROLES;
  protected readonly name = linkedSignal(() => this.user()?.displayName ?? '');
  protected readonly username = signal('');
  protected readonly email = linkedSignal(() => this.user()?.email ?? '');
  protected readonly phone = linkedSignal(() => this.user()?.phoneNumber ?? '');
  protected readonly role = signal<Role | ''>('');
  protected readonly level = linkedSignal<number | null>(() => this.user()?.approvalLevel ?? null);
  protected readonly attempted = signal(false);
  /** What the server turned the save down for, when it was no field of the form's. */
  protected readonly failure = signal<MessageKey | null>(null);
  /** The user name that the server said is taken: it stays wrong until another is typed. */
  private readonly taken = signal<string | null>(null);

  /** An approver has a level, which a person who is there has by their role, and a new user by the role that is chosen. */
  protected readonly asksForLevel = computed(() => (this.user()?.role ?? this.role()) === 'APPROVER');
  protected readonly errors = computed(() => {
    const found: Partial<Record<Field, MessageKey>> = {};
    const name = this.name().trim();
    if (!name || name.length > NAME_MAX) found.name = 'users.errName';
    if (!this.user()) {
      const username = this.username().trim();
      if (!USERNAME.test(username)) found.username = 'users.errUsername';
      else if (username === this.taken()) found.username = 'refusal.USERNAME_TAKEN';
      if (!this.role()) found.role = 'users.errRole';
    }
    if (!EMAIL.test(this.email().trim())) found.email = 'users.errEmail';
    if (!PHONE.test(this.phone().trim())) found.phone = 'users.errPhone';
    if (this.asksForLevel() && !this.store.levels().includes(this.level() ?? 0)) found.level = 'users.errLevel';
    return found;
  });
  /** What is wrong, from the first try on. */
  protected readonly shown = computed<Partial<Record<Field, MessageKey>>>(() => (this.attempted() ? this.errors() : {}));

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

  protected invalid(field: Field): true | null {
    return this.shown()[field] ? true : null;
  }

  protected describedBy(field: Field): string | null {
    return this.shown()[field] ? `uf-${field}-err` : null;
  }

  protected roleKey(role: Role): MessageKey {
    return `roleName.${role}`;
  }

  protected levelKey(level: number): MessageKey {
    return `level.${level}` as MessageKey;
  }

  /**
   * Gives the form up. Not while the store is changing something: an add that is on its way has an answer, a one-time
   * password, that needs this form to be there to be shown, and the owner makes the screen over when it has the answer.
   */
  protected leave(): void {
    if (!this.store.busy()) this.closed.emit();
  }

  protected async submit(): Promise<void> {
    if (this.store.busy()) return;
    this.attempted.set(true);
    this.failure.set(null);
    if (Object.keys(this.errors()).length) {
      this.focusFirstError();
      return;
    }
    try {
      const person = this.user();
      if (person) {
        await this.store.change(person.id, this.change());
        this.saved.emit();
      } else {
        this.added.emit(await this.store.add(this.newUser()));
      }
    } catch (e) {
      if (reasonOf(e) === 'USERNAME_TAKEN') {
        this.taken.set(this.username().trim());
        this.focusFirstError();
      } else {
        this.failure.set(refusalText(e, 'users.saveFailed'));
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

  /** Puts the cursor in the first field that is wrong, once its message is on the screen. */
  private focusFirstError(): void {
    afterNextRender(() => this.form()?.nativeElement.querySelector<HTMLElement>('[aria-invalid="true"]')?.focus(), { injector: this.injector });
  }
}
