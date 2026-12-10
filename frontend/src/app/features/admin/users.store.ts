import { Injectable, inject, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';

import { AddedUser, AdminUser, NewUser, PolicyView, ResetPassword, UserChange } from '../../api/models';
import { Api } from '../../core/api.service';
import { refreshOnChange } from '../../core/live.service';

/** The levels an approver may have: from 1 to the highest level that has a rule (level 0 asks for no approver). */
function levelsOf(policies: PolicyView[]): number[] {
  const highest = Math.max(0, ...policies.map(p => p.level));
  return Array.from({ length: highest }, (_, i) => i + 1);
}

/**
 * Every user for the admin, closed ones too, in the order the server sends them (by name, as the Turkish alphabet has
 * it), and what the admin does with them. A change loads the list again, so that the order and what the server now
 * says of the user show. A call that the server turns down fails, for the screen to say why; what a call hands over once,
 * a one-time password, goes to whoever asked and is kept nowhere here.
 *
 * One thing is changed at a time ({@link busy}). A change that hands a password over returns as soon as the server has
 * answered, and the list follows without holding it up: the password must reach the screen while the screen that asked
 * for it is still there.
 */
@Injectable()
export class UsersStore {
  private readonly api = inject(Api);
  private readonly working = signal(false);
  /** How many times the list was asked for: only the answer to the last question is shown. */
  private asked = 0;

  readonly users = signal<AdminUser[]>([]);
  /** The levels an approver may have, read from the rules once. */
  readonly levels = signal<number[]>([]);
  readonly failed = signal(false);
  /** Something is being changed: what answers must find the screen as it was, so nothing else is offered until it has. */
  readonly busy = this.working.asReadonly();

  constructor() {
    void this.load();
    refreshOnChange(() => this.load(), message => message.kind === 'users');
  }

  async load(): Promise<void> {
    const question = ++this.asked;
    try {
      const [users, policies] = await Promise.all([
        firstValueFrom(this.api.adminUsers()),
        this.levels().length ? null : firstValueFrom(this.api.policies())
      ]);
      // a later question was asked meanwhile: its answer is the one to show, however late this one comes
      if (question !== this.asked) return;
      this.users.set(users);
      if (policies) this.levels.set(levelsOf(policies));
      this.failed.set(false);
    } catch {
      if (question === this.asked) this.failed.set(true);
    }
  }

  /**
   * The user that was added, with the one-time password to hand over (null with the demo data). An approver or an admin
   * is added with the admin's one-time code.
   */
  add(user: NewUser, code?: string): Promise<AddedUser> {
    return this.mutate(async () => {
      const added = await firstValueFrom(this.api.addUser(user, code));
      void this.load();
      return added;
    });
  }

  change(id: string, change: UserChange): Promise<void> {
    return this.mutate(async () => {
      await firstValueFrom(this.api.changeUser(id, change));
      await this.load();
    });
  }

  close(id: string): Promise<void> {
    return this.mutate(async () => {
      await firstValueFrom(this.api.closeUser(id));
      await this.load();
    });
  }

  /** The account of an approver or an admin is opened again with the admin's one-time code. */
  reopen(id: string, code?: string): Promise<void> {
    return this.mutate(async () => {
      await firstValueFrom(this.api.reopenUser(id, code));
      await this.load();
    });
  }

  /** The new one-time password of the person, to hand over. It takes the admin's one-time code. */
  resetPassword(id: string, code: string): Promise<ResetPassword> {
    return this.mutate(async () => {
      const reset = await firstValueFrom(this.api.resetPassword(id, code));
      void this.load();
      return reset;
    });
  }

  /**
   * Takes the person's phone away, with the admin's one-time code. The list is loaded again unless {@code reload} is
   * false, as for the admin's own phone: that ends the admin's own session, and the list would be refused.
   */
  resetCode(id: string, code: string, reload = true): Promise<void> {
    return this.mutate(async () => {
      await firstValueFrom(this.api.resetCode(id, code));
      if (reload) await this.load();
    });
  }

  /** Does something to the users, alone: {@link busy} says so while it is on its way. */
  private async mutate<T>(call: () => Promise<T>): Promise<T> {
    this.working.set(true);
    try {
      return await call();
    } finally {
      this.working.set(false);
    }
  }
}
