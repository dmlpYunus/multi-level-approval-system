import { DestroyRef, Injectable, computed, inject, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';

import { ApprovalView, OrderView, RequesterContext, UserSummary } from '../../api/models';
import { Api } from '../../core/api.service';
import { QueueCount } from '../../core/queue-count';

const REFRESH_MS = 10_000;

export type Row = { approval: ApprovalView; order: OrderView | null; context: RequesterContext | null };

function startOfToday(): Date {
  const d = new Date();
  d.setHours(0, 0, 0, 0);
  return d;
}

/**
 * What an approver works with: the requests waiting for them, the order and requester context behind each,
 * and what they decided. Refreshed every ten seconds; a request that leaves the queue while open stays open.
 */
@Injectable()
export class ApproverStore {
  private readonly api = inject(Api);
  private readonly queueCount = inject(QueueCount);

  readonly queue = signal<ApprovalView[]>([]);
  readonly decided = signal<ApprovalView[]>([]);
  readonly orders = signal<Record<string, OrderView>>({});
  readonly contexts = signal<Record<string, RequesterContext>>({});
  readonly users = signal<Record<string, UserSummary>>({});
  readonly loaded = signal(false);
  readonly failed = signal(false);
  /** The request opened by id that is no longer (or never was) in the queue. */
  readonly extra = signal<ApprovalView | null>(null);
  readonly notFound = signal(false);
  decidedSince = startOfToday();

  readonly rows = computed<Row[]>(() => this.queue().map(a => this.row(a)));

  constructor() {
    void this.load();
    const timer = setInterval(() => { if (!document.hidden) void this.load(); }, REFRESH_MS);
    inject(DestroyRef).onDestroy(() => clearInterval(timer));
  }

  row(approval: ApprovalView): Row {
    const orderId = approval.subject.id;
    return { approval, order: this.orders()[orderId] ?? null, context: this.contexts()[orderId] ?? null };
  }

  /** The request with {@code id}: from the queue, from my decisions, or loaded on its own. */
  find(id: string | null): Row | null {
    if (!id) return null;
    const approval = this.queue().find(a => a.id === id) ?? this.decided().find(a => a.id === id)
      ?? (this.extra()?.id === id ? this.extra() : null);
    return approval ? this.row(approval) : null;
  }

  async load(): Promise<void> {
    try {
      const [queue, decided] = await Promise.all([
        firstValueFrom(this.api.pendingForMe()), firstValueFrom(this.api.decidedSince(this.decidedSince))
      ]);
      if (!Object.keys(this.users()).length) {
        const users = await firstValueFrom(this.api.users());
        this.users.set(Object.fromEntries(users.map(u => [u.id, u])));
      }
      await this.loadOrders([...queue, ...decided]);
      this.queue.set(queue);
      this.queueCount.count.set(queue.length);
      this.decided.set(decided);
      this.failed.set(false);
    } catch {
      this.failed.set(true);
    } finally {
      this.loaded.set(true);
    }
  }

  /** Loads a request that is not in the queue, such as one opened from a link. */
  async open(id: string): Promise<void> {
    if (this.find(id)) return;
    try {
      const approval = await firstValueFrom(this.api.approval(id));
      await this.loadOrders([approval]);
      // a request opened from a link keeps its counterfoil even after it closed
      await this.context(approval.subject.id);
      this.extra.set(approval);
      this.notFound.set(false);
    } catch {
      this.notFound.set(true);
    }
  }

  async refresh(id: string): Promise<ApprovalView> {
    const approval = await firstValueFrom(this.api.approval(id));
    this.queue.update(q => q.map(a => (a.id === id ? approval : a)));
    if (this.extra()?.id === id) this.extra.set(approval);
    await this.load();
    return approval;
  }

  private async loadOrders(approvals: ApprovalView[]): Promise<void> {
    const missing = [...new Set(approvals.map(a => a.subject.id))].filter(id => !this.orders()[id]);
    const pendingIds = approvals.filter(a => a.status === 'PENDING_APPROVAL').map(a => a.subject.id);
    const [orders, contexts] = await Promise.all([
      Promise.all(missing.map(id => firstValueFrom(this.api.order(id)))),
      Promise.all(pendingIds.filter(id => !this.contexts()[id]).map(async id => [id, await firstValueFrom(this.api.requesterContext(id))] as const))
    ]);
    if (orders.length) this.orders.update(m => ({ ...m, ...Object.fromEntries(orders.map(o => [o.id, o])) }));
    if (contexts.length) this.contexts.update(m => ({ ...m, ...Object.fromEntries(contexts) }));
  }

  async context(orderId: string): Promise<void> {
    if (this.contexts()[orderId]) return;
    const context = await firstValueFrom(this.api.requesterContext(orderId));
    this.contexts.update(m => ({ ...m, [orderId]: context }));
  }
}
