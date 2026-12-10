import { signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';

import { ApprovalView, OrderView, RequesterContext } from '../api/models';
import { Api } from './api.service';
import { RequestTypes } from './request-types';
import { isOrder } from './subject';

/** The order and the requester context are there for an order only, and only once they have loaded. */
export type Row = { approval: ApprovalView; order: OrderView | null; context: RequesterContext | null };

/** Everyone a request names: who sent it, who may vote on it and who did. */
export function peopleOf(approvals: ApprovalView[]): string[] {
  return approvals.flatMap(a => [a.requesterId, ...(a.eligibleApproverIds ?? []), ...(a.votes ?? []).map(v => v.approverId)]);
}

/**
 * What stands behind the requests a store lists: for an order, the order and, while it is pending, its requester
 * context; for any other kind, the name of its type.
 */
export class RequestSubjects {
  readonly orders = signal<Record<string, OrderView>>({});
  readonly contexts = signal<Record<string, RequesterContext>>({});

  constructor(private readonly api: Api, private readonly types: RequestTypes) {}

  /** Only an order has an order and a context: the id of any other kind of request is a system's, and means nothing here. */
  row(approval: ApprovalView): Row {
    if (!isOrder(approval.subject)) return { approval, order: null, context: null };
    const orderId = approval.subject.id;
    return { approval, order: this.orders()[orderId] ?? null, context: this.contexts()[orderId] ?? null };
  }

  /** The request with {@code id}: in one of {@code lists}, or else the {@code extra} kept on screen. */
  find(id: string | null, lists: ApprovalView[][], extra: ApprovalView | null): Row | null {
    if (!id) return null;
    const approval = lists.flat().find(a => a.id === id) ?? (extra?.id === id ? extra : null);
    return approval ? this.row(approval) : null;
  }

  /** Loads what is missing for {@code approvals}. A call that fails leaves just its request without it. */
  async load(approvals: ApprovalView[]): Promise<void> {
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

  /**
   * The request on screen if it is in none of the lists, loaded again unless it has already closed; {@code known} is
   * what the store holds of it.
   */
  async kept(id: string | null, listed: ApprovalView[], known: ApprovalView | null): Promise<ApprovalView | null> {
    if (!id || listed.some(a => a.id === id)) return null;
    if (known && known.status !== 'PENDING_APPROVAL') return known;
    try {
      const approval = await firstValueFrom(this.api.approval(id));
      await this.load([approval]);
      return approval;
    } catch {
      return known;
    }
  }
}
