import { DestroyRef, Injectable, computed, inject, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';

import { ApprovalView, OrderView, RequesterContext, UserSummary } from '../../api/models';
import { Api } from '../../core/api.service';
import { Row } from '../approver/approver.store';

const REFRESH_MS = 10_000;

/** Every pending request with every vote, for the admin. */
@Injectable()
export class AdminStore {
  private readonly api = inject(Api);

  readonly pending = signal<ApprovalView[]>([]);
  readonly orders = signal<Record<string, OrderView>>({});
  readonly contexts = signal<Record<string, RequesterContext>>({});
  readonly users = signal<Record<string, UserSummary>>({});
  readonly loaded = signal(false);
  readonly failed = signal(false);
  readonly rows = computed<Row[]>(() => this.pending().map(a => ({
    approval: a, order: this.orders()[a.subject.id] ?? null, context: this.contexts()[a.subject.id] ?? null
  })));

  constructor() {
    void this.load();
    const timer = setInterval(() => { if (!document.hidden) void this.load(); }, REFRESH_MS);
    inject(DestroyRef).onDestroy(() => clearInterval(timer));
  }

  async load(): Promise<void> {
    try {
      const pending = await firstValueFrom(this.api.allPending());
      if (!Object.keys(this.users()).length) {
        const users = await firstValueFrom(this.api.users());
        this.users.set(Object.fromEntries(users.map(u => [u.id, u])));
      }
      const ids = pending.map(a => a.subject.id);
      const [orders, contexts] = await Promise.all([
        Promise.all(ids.filter(id => !this.orders()[id]).map(id => firstValueFrom(this.api.order(id)))),
        Promise.all(ids.filter(id => !this.contexts()[id]).map(async id => [id, await firstValueFrom(this.api.requesterContext(id))] as const))
      ]);
      if (orders.length) this.orders.update(m => ({ ...m, ...Object.fromEntries(orders.map(o => [o.id, o])) }));
      if (contexts.length) this.contexts.update(m => ({ ...m, ...Object.fromEntries(contexts) }));
      this.pending.set(pending);
      this.failed.set(false);
    } catch {
      this.failed.set(true);
    } finally {
      this.loaded.set(true);
    }
  }

  async reject(id: string, reason: string): Promise<void> {
    await firstValueFrom(this.api.adminReject(id, reason));
    await this.load();
  }
}
