import { Injectable, inject } from '@angular/core';
import { Subscription, firstValueFrom } from 'rxjs';

import { ApprovalView, OrderView } from '../api/models';
import { Toasts } from '../ui/toasts';
import { Api } from './api.service';
import { Auth } from './auth/auth.service';
import { BrowserNotices } from './browser-notices';
import { I18n } from './i18n/i18n.service';
import { MessageKey } from './i18n/tr';
import { Live, LiveMessage } from './live.service';
import { isOrder, requestText } from './subject';

type Alert = Extract<LiveMessage, { kind: 'alert' }>['alert'];

/** What an admin is told of each alert, and the page that deals with it. */
const ALERTS: Record<Alert, { title: MessageKey; open: string }> = {
  BYPASS: { title: 'alerts.bypass', open: '/admin/audit' },
  QUORUM_REDUCED: { title: 'alerts.quorumReduced', open: '/admin' },
  NO_APPROVER: { title: 'alerts.noApprover', open: '/admin' }
};

/**
 * Turns what the live stream says into toasts: an approver sees a new request, with its deadline, and an admin the
 * alerts (a bypass, approvals needed reduced, no eligible approver). The stream names only the request, so the request
 * is loaded for its title. The app shell starts this and stops it, as it does the stream.
 */
@Injectable({ providedIn: 'root' })
export class Alerts {
  private readonly live = inject(Live);
  private readonly auth = inject(Auth);
  private readonly api = inject(Api);
  private readonly toasts = inject(Toasts);
  private readonly notices = inject(BrowserNotices);
  private readonly i18n = inject(I18n);
  private listening: Subscription | null = null;

  start(): void {
    this.listening ??= this.live.changes.subscribe(message => void this.hear(message));
  }

  stop(): void {
    this.listening?.unsubscribe();
    this.listening = null;
  }

  private async hear(message: LiveMessage): Promise<void> {
    const user = this.auth.user();
    if (!user) return;
    if (user.role === 'APPROVER' && message.kind === 'request' && message.change === 'SUBMITTED') {
      const request = await this.load(message.requestId, user.id);
      const text = request ? await this.text(request) : '';
      if (request && this.stillFor(user.id)) this.newRequest(message.requestId, request, text);
    } else if (user.role === 'ADMIN' && message.kind === 'alert' && Object.hasOwn(ALERTS, message.alert)) {
      const request = await this.load(message.requestId, user.id);
      const text = request ? await this.text(request) : '';
      if (request && this.stillFor(user.id)) {
        this.toasts.show({ title: this.i18n.t(ALERTS[message.alert].title, { title: text }), open: ALERTS[message.alert].open });
      }
    }
  }

  /** Whether the stream is still heard, and by the same person: what loads for one is not shown to the next. */
  private stillFor(by: string): boolean {
    return this.listening !== null && this.auth.user()?.id === by;
  }

  private newRequest(id: string, request: ApprovalView, text: string): void {
    const title = this.i18n.t('alerts.newRequest', { title: text });
    const detail = this.i18n.t('alerts.deadline', { time: this.i18n.when(request.deadline) });
    const open = `/approvals/${id}`;
    this.toasts.show({ title, detail, open });
    this.notices.show(title, detail, open);
  }

  /**
   * What the request is called, as the screens call it: an order by its symbol, side and amount in the interface
   * language, any other request by its title. An order that cannot be loaded keeps the title it was sent with.
   */
  private async text(request: ApprovalView): Promise<string> {
    let order: OrderView | null = null;
    if (isOrder(request.subject)) {
      try {
        order = await firstValueFrom(this.api.order(request.subject.id));
      } catch { /* the title stands in */ }
    }
    return requestText(this.i18n, request, order);
  }

  /**
   * The request, or nothing when it cannot be loaded or the person who heard of it, {@code by}, has gone while it was:
   * a logout and the next login can both come while it loads, and what was heard for one is not for the next.
   */
  private async load(id: string, by: string): Promise<ApprovalView | null> {
    try {
      const request = await firstValueFrom(this.api.approval(id));
      return this.stillFor(by) ? request : null;
    } catch {
      return null;
    }
  }
}
