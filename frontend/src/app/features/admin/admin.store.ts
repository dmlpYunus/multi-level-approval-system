import { Injectable, computed, inject, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';

import { ApprovalView, OrderView, RequesterContext, SentSample, UserSummary } from '../../api/models';
import { Api } from '../../core/api.service';
import { refreshOnChange } from '../../core/live.service';
import { RequestTypes } from '../../core/request-types';
import { isOrder } from '../../core/subject';
import { Row } from '../approver/approver.store';

/** Every pending request with every vote, for the admin, reloaded when a request arrives, gets a vote or closes. */
@Injectable()
export class AdminStore {
  private readonly api = inject(Api);
  private readonly types = inject(RequestTypes);

  readonly pending = signal<ApprovalView[]>([]);
  readonly orders = signal<Record<string, OrderView>>({});
  readonly contexts = signal<Record<string, RequesterContext>>({});
  readonly users = signal<Record<string, UserSummary>>({});
  readonly loaded = signal(false);
  readonly failed = signal(false);
  /** Whether a load has ended well: the one rule for saying a list is empty, which a failed load does not show. */
  readonly ready = computed(() => this.loaded() && !this.failed());
  /** The request on screen. It stays after it leaves the pending list, so its outcome shows in place. */
  readonly focus = signal<string | null>(null);
  /** The request on screen once it closed. */
  readonly extra = signal<ApprovalView | null>(null);
  readonly rows = computed<Row[]>(() => this.pending().map(a => this.row(a)));

  constructor() {
    void this.load();
    refreshOnChange(() => this.load(), message => message.kind === 'request'
      && (message.change === 'SUBMITTED' || this.pending().some(a => a.id === message.requestId)));
  }

  async load(): Promise<void> {
    try {
      const pending = await firstValueFrom(this.api.allPending());
      if (!Object.keys(this.users()).length) {
        const users = await firstValueFrom(this.api.users());
        this.users.set(Object.fromEntries(users.map(u => [u.id, u])));
      }
      await this.loadSubjects(pending);
      const extra = await this.kept(pending);
      // set together, so the request on screen never drops out
      this.pending.set(pending);
      this.extra.set(extra);
      this.failed.set(false);
    } catch {
      this.failed.set(true);
    } finally {
      this.loaded.set(true);
    }
  }

  /** Only an order has an order and a context: the id of any other kind of request is a system's, and means nothing here. */
  row(approval: ApprovalView): Row {
    if (!isOrder(approval.subject)) return { approval, order: null, context: null };
    const orderId = approval.subject.id;
    return { approval, order: this.orders()[orderId] ?? null, context: this.contexts()[orderId] ?? null };
  }

  /** The pending request with {@code id}, or the closed one kept on screen. */
  find(id: string | null): Row | null {
    if (!id) return null;
    const approval = this.pending().find(a => a.id === id) ?? (this.extra()?.id === id ? this.extra() : null);
    return approval ? this.row(approval) : null;
  }

  /**
   * Loads what stands behind the pending requests: for an order, the order and its requester context; for any other
   * kind, the name of its type. A call that fails leaves just its request without it.
   */
  private async loadSubjects(pending: ApprovalView[]): Promise<void> {
    const ids = pending.filter(a => isOrder(a.subject)).map(a => a.subject.id);
    const [orders, contexts] = await Promise.all([
      Promise.allSettled(ids.filter(id => !this.orders()[id]).map(id => firstValueFrom(this.api.order(id)))),
      Promise.allSettled(ids.filter(id => !this.contexts()[id]).map(async id => [id, await firstValueFrom(this.api.requesterContext(id))] as const)),
      this.types.ensure(pending.map(a => a.subject.type))
    ]);
    const loadedOrders = orders.filter(r => r.status === 'fulfilled').map(r => r.value);
    const loadedContexts = contexts.filter(r => r.status === 'fulfilled').map(r => r.value);
    if (loadedOrders.length) this.orders.update(m => ({ ...m, ...Object.fromEntries(loadedOrders.map(o => [o.id, o])) }));
    if (loadedContexts.length) this.contexts.update(m => ({ ...m, ...Object.fromEntries(loadedContexts) }));
  }

  /** The request on screen once it left the pending list, loaded once to show how it ended. */
  private async kept(pending: ApprovalView[]): Promise<ApprovalView | null> {
    const id = this.focus();
    if (!id || pending.some(a => a.id === id)) return null;
    const known = this.find(id)?.approval ?? null;
    if (known && known.status !== 'PENDING_APPROVAL') return known;
    try {
      return await firstValueFrom(this.api.approval(id));
    } catch {
      return known;
    }
  }

  /** Has a demo system send a sample request, and says which one it sent. It reaches the list through the live stream, like any request. */
  sendSample(): Promise<SentSample> {
    return firstValueFrom(this.api.sendSampleRequest());
  }

  async reject(id: string, reason: string): Promise<void> {
    await firstValueFrom(this.api.adminReject(id, reason));
    await this.load();
  }

  /** Approves alone, with the admin's one-time code. A code the server turns down fails the call, and nothing is loaded. */
  async bypass(id: string, reason: string, code: string): Promise<void> {
    await firstValueFrom(this.api.bypass(id, reason, code));
    await this.load();
  }
}
