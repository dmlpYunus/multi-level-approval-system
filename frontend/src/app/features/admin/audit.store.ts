import { Injectable, inject, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';

import { AuditEntryView, ChainCheck, OrderView, UserSummary } from '../../api/models';
import { Api } from '../../core/api.service';
import { refreshOnChange } from '../../core/live.service';

/** A page of the trail, as the backend sends it by default. */
const PAGE = 50;

/**
 * The audit trail for the admin: the latest entries first and older pages on demand, or every entry of one
 * request; the order behind each request; and the result of the last check of the chain.
 * New entries arrive with the live stream.
 */
@Injectable()
export class AuditStore {
  private readonly api = inject(Api);

  readonly entries = signal<AuditEntryView[]>([]);
  /** Orders by id; null when the subject is not an order this app can show. */
  readonly orders = signal<Record<string, OrderView | null>>({});
  readonly users = signal<Record<string, UserSummary>>({});
  readonly loaded = signal(false);
  readonly failed = signal(false);
  /** Whether entries older than the loaded ones exist. */
  readonly more = signal(false);
  /** When set, only the entries about this request. */
  readonly request = signal<string | null>(null);
  readonly check = signal<ChainCheck | null>(null);
  readonly checking = signal(false);
  readonly checkFailed = signal(false);

  constructor() {
    void this.verify();
    refreshOnChange(() => this.load(), message => message.kind === 'audit');
  }

  /** Shows every entry, or only those about {@code request}. */
  async show(request: string | null): Promise<void> {
    this.request.set(request);
    this.entries.set([]);
    this.loaded.set(false);
    await this.load();
  }

  /** The latest page, kept joined to older pages already loaded; or every entry of the chosen request. */
  async load(): Promise<void> {
    const request = this.request();
    try {
      const page = await firstValueFrom(request ? this.api.auditOf(request) : this.api.audit());
      if (!Object.keys(this.users()).length) {
        const users = await firstValueFrom(this.api.users());
        this.users.set(Object.fromEntries(users.map(u => [u.id, u])));
      }
      const entries = request ? [...page].reverse() : this.joined(page);
      await this.loadOrders(entries);
      // the admin chose another request while this one loaded
      if (request !== this.request()) return;
      this.entries.set(entries);
      if (request) this.more.set(false);
      else if (entries.length === page.length) this.more.set(page.length === PAGE);
      this.failed.set(false);
    } catch {
      this.failed.set(true);
    } finally {
      this.loaded.set(true);
    }
  }

  async older(): Promise<void> {
    const last = this.entries().at(-1);
    if (!last) return;
    try {
      const page = await firstValueFrom(this.api.audit(last.seq));
      await this.loadOrders(page);
      this.entries.update(entries => [...entries, ...page.filter(e => e.seq < (entries.at(-1)?.seq ?? Infinity))]);
      this.more.set(page.length === PAGE);
    } catch {
      this.failed.set(true);
    }
  }

  /** Has the backend walk the whole chain again. */
  async verify(): Promise<void> {
    this.checking.set(true);
    try {
      this.check.set(await firstValueFrom(this.api.auditCheck()));
      this.checkFailed.set(false);
    } catch {
      this.checkFailed.set(true);
    } finally {
      this.checking.set(false);
    }
  }

  /** The latest page, followed by the older entries already loaded, unless so many arrived that a gap would open. */
  private joined(latest: AuditEntryView[]): AuditEntryView[] {
    const lowest = latest.at(-1)?.seq ?? Infinity;
    const older = this.entries().filter(e => e.seq < lowest);
    if (older.length && older[0].seq !== lowest - 1) return latest;
    return [...latest, ...older];
  }

  private async loadOrders(entries: AuditEntryView[]): Promise<void> {
    const known = this.orders();
    const ids = [...new Set(entries.filter(e => e.subject.type === 'trade-order').map(e => e.subject.id))].filter(id => !(id in known));
    if (!ids.length) return;
    const found = await Promise.all(ids.map(id => firstValueFrom(this.api.order(id)).catch(() => null)));
    this.orders.update(m => ({ ...m, ...Object.fromEntries(ids.map((id, i) => [id, found[i]])) }));
  }
}
