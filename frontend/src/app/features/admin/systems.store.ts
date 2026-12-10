import { Injectable, inject, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';

import { AddedSystem, AdminSystem, NewSystem, RenewedKey, SystemChange } from '../../api/models';
import { Api } from '../../core/api.service';
import { refreshOnChange } from '../../core/live.service';
import { RequestTypes } from '../../core/request-types';

/**
 * Every connected system for the admin, closed ones too, in the order the server sends them (by name, as the Turkish
 * alphabet has it), and what the admin does with them. A change loads the list again, so that the order and what the
 * server now says of the system show; an add or a change also loads the request types again, so that the desk and the
 * requests show the names as they now are. A call that the server turns down fails, for the screen to say why; what a
 * call hands over once, a key and a webhook secret, goes to whoever asked and is kept nowhere here.
 *
 * One thing is changed at a time ({@link busy}). A change that hands a key over returns as soon as the server has
 * answered, and the list follows without holding it up: the key must reach the screen while the screen that asked for it
 * is still there.
 */
@Injectable()
export class SystemsStore {
  private readonly api = inject(Api);
  private readonly types = inject(RequestTypes);
  private readonly working = signal(false);
  /** How many times the list was asked for: only the answer to the last question is shown. */
  private asked = 0;

  readonly systems = signal<AdminSystem[]>([]);
  readonly failed = signal(false);
  /** Something is being changed: what answers must find the screen as it was, so nothing else is offered until it has. */
  readonly busy = this.working.asReadonly();

  constructor() {
    void this.load();
    refreshOnChange(() => this.load(), message => message.kind === 'systems');
  }

  async load(): Promise<void> {
    const question = ++this.asked;
    try {
      const systems = await firstValueFrom(this.api.adminSystems());
      // a later question was asked meanwhile: its answer is the one to show, however late this one comes
      if (question !== this.asked) return;
      this.systems.set(systems);
      this.failed.set(false);
    } catch {
      if (question === this.asked) this.failed.set(true);
    }
  }

  /** The system that was connected with the admin's one-time code, with its key and its webhook secret to hand over. */
  add(system: NewSystem, code: string): Promise<AddedSystem> {
    return this.mutate(async () => {
      const added = await firstValueFrom(this.api.addSystem(system, code));
      void this.load();
      void this.types.refresh();
      return added;
    });
  }

  change(id: string, change: SystemChange): Promise<void> {
    return this.mutate(async () => {
      await firstValueFrom(this.api.changeSystem(id, change));
      void this.types.refresh();
      await this.load();
    });
  }

  /**
   * The new key and the new webhook secret of the system, given with the admin's one-time code, to hand over. The old
   * ones are refused from now on.
   */
  renewKey(id: string, code: string): Promise<RenewedKey> {
    return this.mutate(async () => {
      const renewed = await firstValueFrom(this.api.renewKey(id, code));
      void this.load();
      return renewed;
    });
  }

  close(id: string): Promise<void> {
    return this.mutate(async () => {
      await firstValueFrom(this.api.closeSystem(id));
      await this.load();
    });
  }

  /** Opens the system again, with the admin's one-time code: the key it has is accepted again. */
  reopen(id: string, code: string): Promise<void> {
    return this.mutate(async () => {
      await firstValueFrom(this.api.reopenSystem(id, code));
      await this.load();
    });
  }

  /** Does something to the systems, alone: {@link busy} says so while it is on its way. */
  private async mutate<T>(call: () => Promise<T>): Promise<T> {
    this.working.set(true);
    try {
      return await call();
    } finally {
      this.working.set(false);
    }
  }
}
