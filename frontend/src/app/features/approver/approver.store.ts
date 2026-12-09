import { Injectable, computed, inject, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';

import { ApprovalView, OrderView, RequesterContext, UserSummary } from '../../api/models';
import { Api } from '../../core/api.service';
import { refreshOnChange } from '../../core/live.service';
import { QueueCount } from '../../core/queue-count';
import { RequestTypes } from '../../core/request-types';
import { isOrder } from '../../core/subject';

/** The order and the requester context are there for an order only, and only once they have loaded. */
export type Row = { approval: ApprovalView; order: OrderView | null; context: RequesterContext | null };

function startOfToday(): Date {
  const d = new Date();
  d.setHours(0, 0, 0, 0);
  return d;
}

/**
 * What an approver works with: the requests waiting for them, the order and requester context behind each one that
 * is an order, and what they decided. Reloaded when a request arrives, or one on screen gets a vote or closes;
 * a request that leaves the queue while open stays open.
 */
@Injectable()
export class ApproverStore {
  private readonly api = inject(Api);
  private readonly types = inject(RequestTypes);
  private readonly queueCount = inject(QueueCount);

  readonly queue = signal<ApprovalView[]>([]);
  readonly decided = signal<ApprovalView[]>([]);
  readonly orders = signal<Record<string, OrderView>>({});
  readonly contexts = signal<Record<string, RequesterContext>>({});
  readonly users = signal<Record<string, UserSummary>>({});
  readonly loaded = signal(false);
  readonly failed = signal(false);
  /** Whether a load has ended well: the one rule for saying a list is empty, which a failed load does not show. */
  readonly ready = computed(() => this.loaded() && !this.failed());
  /** The request on screen. It stays loaded after it leaves the queue, so its outcome shows in place. */
  readonly focus = signal<string | null>(null);
  /** The request on screen when it is in neither list: closed by others, or opened from a link. */
  readonly extra = signal<ApprovalView | null>(null);
  readonly notFound = signal(false);
  decidedSince = startOfToday();

  readonly rows = computed<Row[]>(() => this.queue().map(a => this.row(a)));

  constructor() {
    void this.load();
    refreshOnChange(() => this.load(), message => message.kind === 'request'
      && (message.change === 'SUBMITTED' || this.find(message.requestId) !== null));
  }

  /** Only an order has an order and a context: the id of any other kind of request is a system's, and means nothing here. */
  row(approval: ApprovalView): Row {
    if (!isOrder(approval.subject)) return { approval, order: null, context: null };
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
      await this.loadSubjects([...queue, ...decided]);
      const extra = await this.kept([...queue, ...decided]);
      // set together, so the request on screen never drops out between two lists
      this.queue.set(queue);
      this.queueCount.count.set(queue.length);
      this.decided.set(decided);
      this.extra.set(extra);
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
      await this.loadSubjects([approval]);
      // a request opened from a link keeps its counterfoil even after it closed
      if (isOrder(approval.subject)) await this.context(approval.subject.id);
      this.extra.set(approval);
      this.notFound.set(false);
    } catch {
      this.notFound.set(true);
    }
  }

  /** The request on screen if it is in neither list, loaded again unless it has already closed. */
  private async kept(listed: ApprovalView[]): Promise<ApprovalView | null> {
    const id = this.focus();
    if (!id || listed.some(a => a.id === id)) return null;
    const known = this.find(id)?.approval ?? null;
    if (known && known.status !== 'PENDING_APPROVAL') return known;
    try {
      const approval = await firstValueFrom(this.api.approval(id));
      await this.loadSubjects([approval]);
      return approval;
    } catch {
      return known;
    }
  }

  async refresh(id: string): Promise<ApprovalView> {
    const approval = await firstValueFrom(this.api.approval(id));
    this.queue.update(q => q.map(a => (a.id === id ? approval : a)));
    if (this.extra()?.id === id) this.extra.set(approval);
    await this.load();
    return approval;
  }

  /**
   * Loads what stands behind the requests: for an order, the order and, while it is pending, its requester context;
   * for any other kind, the name of its type. A call that fails leaves just its request without it.
   */
  private async loadSubjects(approvals: ApprovalView[]): Promise<void> {
    const aboutOrders = approvals.filter(a => isOrder(a.subject));
    const missing = [...new Set(aboutOrders.map(a => a.subject.id))].filter(id => !this.orders()[id]);
    const pendingIds = aboutOrders.filter(a => a.status === 'PENDING_APPROVAL').map(a => a.subject.id);
    const [orders, contexts] = await Promise.all([
      Promise.allSettled(missing.map(id => firstValueFrom(this.api.order(id)))),
      Promise.allSettled(pendingIds.filter(id => !this.contexts()[id]).map(async id => [id, await firstValueFrom(this.api.requesterContext(id))] as const)),
      this.types.ensure(approvals.map(a => a.subject.type))
    ]);
    const loadedOrders = orders.filter(r => r.status === 'fulfilled').map(r => r.value);
    const loadedContexts = contexts.filter(r => r.status === 'fulfilled').map(r => r.value);
    if (loadedOrders.length) this.orders.update(m => ({ ...m, ...Object.fromEntries(loadedOrders.map(o => [o.id, o])) }));
    if (loadedContexts.length) this.contexts.update(m => ({ ...m, ...Object.fromEntries(loadedContexts) }));
  }

  /** Loads the requester context of an order. A request that is not an order has none, and one that cannot be loaded shows without it. */
  async context(orderId: string): Promise<void> {
    if (this.contexts()[orderId] || this.isOtherKind(orderId)) return;
    try {
      const context = await firstValueFrom(this.api.requesterContext(orderId));
      this.contexts.update(m => ({ ...m, [orderId]: context }));
    } catch {
      // the request shows without its counterfoil
    }
  }

  /** Whether {@code subjectId} is the subject of a request this store holds that is not about an order. */
  private isOtherKind(subjectId: string): boolean {
    const known = [...this.queue(), ...this.decided(), this.extra()].find(a => a?.subject.id === subjectId);
    return !!known && !isOrder(known.subject);
  }
}
