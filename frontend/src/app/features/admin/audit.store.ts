import { Injectable, inject, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';

import { AuditEntryView, ChainCheck, OrderView, UserSummary } from '../../api/models';
import { Api } from '../../core/api.service';
import { refreshOnChange } from '../../core/live.service';
import { RequestTypes } from '../../core/request-types';
import { isOrder } from '../../core/subject';
import { isAdminChange } from './audit-changes';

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
  private readonly types = inject(RequestTypes);

  readonly entries = signal<AuditEntryView[]>([]);
  /** Orders by id; null for an order that could not be loaded. */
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
      await this.loadSubjects(entries);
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
      await this.loadSubjects(page);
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

  /**
   * Loads the order behind each entry about an order, and the names of the other kinds of request. An order that
   * cannot be loaded is kept as null, so it is not asked for again and the trail still shows. What an admin changed
   * is no request: its subject is a user, a system or a level, none of them a kind of request to be named, and asking
   * for the names would go out again at every refresh, as they are never in the list.
   */
  private async loadSubjects(entries: AuditEntryView[]): Promise<void> {
    const known = this.orders();
    const ids = [...new Set(entries.filter(e => isOrder(e.subject)).map(e => e.subject.id))].filter(id => !(id in known));
    const [found] = await Promise.all([
      Promise.all(ids.map(id => firstValueFrom(this.api.order(id)).catch(() => null))),
      this.types.ensure(entries.filter(e => !isAdminChange(e)).map(e => e.subject.type))
    ]);
    if (ids.length) this.orders.update(m => ({ ...m, ...Object.fromEntries(ids.map((id, i) => [id, found[i]])) }));
  }
}
