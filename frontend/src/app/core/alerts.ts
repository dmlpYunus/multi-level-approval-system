import { Injectable, inject } from '@angular/core';
import { Subscription, firstValueFrom } from 'rxjs';

import { ApprovalView } from '../api/models';
import { Toasts } from '../ui/toasts';
import { Api } from './api.service';
import { Auth } from './auth/auth.service';
import { BrowserNotices } from './browser-notices';
import { I18n } from './i18n/i18n.service';
import { MessageKey } from './i18n/tr';
import { Live, LiveMessage } from './live.service';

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
      if (request) this.newRequest(message.requestId, request);
    } else if (user.role === 'ADMIN' && message.kind === 'alert' && Object.hasOwn(ALERTS, message.alert)) {
      const request = await this.load(message.requestId, user.id);
      if (request) this.toasts.show({ title: this.i18n.t(ALERTS[message.alert].title, { title: request.title }), open: ALERTS[message.alert].open });
    }
  }

  private newRequest(id: string, request: ApprovalView): void {
    const title = this.i18n.t('alerts.newRequest', { title: request.title });
    const detail = this.i18n.t('alerts.deadline', { time: this.deadline(request.deadline) });
    const open = `/approvals/${id}`;
    this.toasts.show({ title, detail, open });
    this.notices.show(title, detail, open);
  }

  /** The time of a deadline later today, and the day with it otherwise, as a time limit can reach into tomorrow. */
  private deadline(iso: string): string {
    const at = new Date(iso), now = new Date();
    const today = at.getFullYear() === now.getFullYear() && at.getMonth() === now.getMonth() && at.getDate() === now.getDate();
    return today ? this.i18n.time(at) : `${this.i18n.day(at)} ${this.i18n.time(at)}`;
  }

  /**
   * The request, or nothing when it cannot be loaded or the person who heard of it, {@code by}, has gone while it was:
   * a logout and the next login can both come while it loads, and what was heard for one is not for the next.
   */
  private async load(id: string, by: string): Promise<ApprovalView | null> {
    try {
      const request = await firstValueFrom(this.api.approval(id));
      return this.listening && this.auth.user()?.id === by ? request : null;
    } catch {
      return null;
    }
  }
}
