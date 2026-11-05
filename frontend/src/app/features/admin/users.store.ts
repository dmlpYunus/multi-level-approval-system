import { Injectable, inject, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';

import { AddedUser, AdminUser, NewUser, PolicyView, ResetPassword, UserChange } from '../../api/models';
import { Api } from '../../core/api.service';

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
 */
@Injectable()
export class UsersStore {
  private readonly api = inject(Api);

  readonly users = signal<AdminUser[]>([]);
  /** The levels an approver may have, read from the rules once. */
  readonly levels = signal<number[]>([]);
  readonly failed = signal(false);

  constructor() {
    void this.load();
  }

  async load(): Promise<void> {
    try {
      const [users, policies] = await Promise.all([
        firstValueFrom(this.api.adminUsers()),
        this.levels().length ? null : firstValueFrom(this.api.policies())
      ]);
      this.users.set(users);
      if (policies) this.levels.set(levelsOf(policies));
      this.failed.set(false);
    } catch {
      this.failed.set(true);
    }
  }

  /** The user that was added, with the one-time password to hand over (null with the demo data). */
  async add(user: NewUser): Promise<AddedUser> {
    const added = await firstValueFrom(this.api.addUser(user));
    await this.load();
    return added;
  }

  async change(id: string, change: UserChange): Promise<void> {
    await firstValueFrom(this.api.changeUser(id, change));
    await this.load();
  }

  async close(id: string): Promise<void> {
    await firstValueFrom(this.api.closeUser(id));
    await this.load();
  }

  async reopen(id: string): Promise<void> {
    await firstValueFrom(this.api.reopenUser(id));
    await this.load();
  }

  /** The new one-time password of the person, to hand over. */
  async resetPassword(id: string): Promise<ResetPassword> {
    const reset = await firstValueFrom(this.api.resetPassword(id));
    await this.load();
    return reset;
  }

  async resetCode(id: string): Promise<void> {
    await firstValueFrom(this.api.resetCode(id));
    await this.load();
  }
}
