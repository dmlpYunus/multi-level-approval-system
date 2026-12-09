import { Injectable, InjectionToken, computed, inject, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';

import { ApprovalView } from '../../api/models';
import { Api } from '../../core/api.service';
import { Auth } from '../../core/auth/auth.service';
import { Latest } from '../../core/latest';
import { refreshOnChange } from '../../core/live.service';
import { QueueCount } from '../../core/queue-count';
import { RequestSubjects, Row, peopleOf } from '../../core/request-subjects';
import { RequestTypes } from '../../core/request-types';
import { isOrder } from '../../core/subject';
import { UserDirectory } from '../../core/user-directory';

/** How many days back the decisions are loaded; without it, only today's. */
export const DECIDED_DAYS = new InjectionToken<number>('DECIDED_DAYS');

/** Where the decisions begin: the start of today as of this load, or {@link DECIDED_DAYS} days back when the page asks for them. */
function daysBack(days: number | null): Date {
  if (days) return new Date(Date.now() - days * 24 * 3600 * 1000);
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
  private readonly auth = inject(Auth);
  private readonly queueCount = inject(QueueCount);
  private readonly latest = new Latest();
  private readonly subjects = new RequestSubjects(this.api, inject(RequestTypes));
  private readonly directory = new UserDirectory(this.api);

  readonly queue = signal<ApprovalView[]>([]);
  readonly decided = signal<ApprovalView[]>([]);
  readonly orders = this.subjects.orders;
  readonly contexts = this.subjects.contexts;
  readonly users = this.directory.users;
  readonly loaded = signal(false);
  readonly failed = signal(false);
  /** Whether a load has ended well: the one rule for saying a list is empty, which a failed load does not show. */
  readonly ready = computed(() => this.loaded() && !this.failed());
  /** The request on screen. It stays loaded after it leaves the queue, so its outcome shows in place. */
  readonly focus = signal<string | null>(null);
  /** The request on screen when it is in neither list: closed by others, or opened from a link. */
  readonly extra = signal<ApprovalView | null>(null);
  readonly notFound = signal(false);
  private readonly decidedDays = inject(DECIDED_DAYS, { optional: true });

  readonly rows = computed<Row[]>(() => this.queue().map(a => this.row(a)));

  constructor() {
    void this.load();
    refreshOnChange(() => this.load(), message => message.kind === 'request'
      && (message.change === 'SUBMITTED' || this.find(message.requestId) !== null));
  }

  row(approval: ApprovalView): Row {
    return this.subjects.row(approval);
  }

  /** The request with {@code id}: from the queue, from my decisions, or loaded on its own. */
  find(id: string | null): Row | null {
    return this.subjects.find(id, [this.queue(), this.decided()], this.extra());
  }

  /**
   * Loads both lists. Only the newest load applies its answer, and one that finishes after the person logged out or
   * the store was destroyed applies nothing, neither rows nor the queue count.
   */
  async load(): Promise<void> {
    const load = this.latest.begin();
    const token = this.auth.token();
    const live = () => load.live() && this.auth.token() === token;
    try {
      const [queue, decided] = await Promise.all([
        firstValueFrom(this.api.pendingForMe()), firstValueFrom(this.api.decidedSince(daysBack(this.decidedDays)))
      ]);
      if (!live()) return;
      await this.directory.know(peopleOf([...queue, ...decided]));
      if (!live()) return;
      await this.subjects.load([...queue, ...decided]);
      if (!live()) return;
      const extra = await this.subjects.kept(this.focus(), [...queue, ...decided], this.find(this.focus())?.approval ?? null);
      if (extra) await this.directory.know(peopleOf([extra]));
      if (!live() || !load.apply()) return;
      // set together, so the request on screen never drops out between two lists
      this.queue.set(queue);
      this.queueCount.count.set(queue.length);
      this.decided.set(decided);
      this.extra.set(extra);
      this.failed.set(false);
    } catch {
      if (live()) this.failed.set(true);
    } finally {
      if (live()) this.loaded.set(true);
    }
  }

  /** Loads a request that is not in the queue, such as one opened from a link. */
  async open(id: string): Promise<void> {
    if (this.find(id)) return;
    try {
      const approval = await firstValueFrom(this.api.approval(id));
      await this.directory.know(peopleOf([approval]));
      await this.subjects.load([approval]);
      // a request opened from a link keeps its counterfoil even after it closed
      if (isOrder(approval.subject)) await this.context(approval.subject.id);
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
