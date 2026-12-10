import { DestroyRef, Injectable, inject, signal } from '@angular/core';
import { Subject, debounceTime, filter } from 'rxjs';

import { Auth } from './auth/auth.service';
import { SseEvent, SseParser } from './sse';

export type LiveMessage =
  | { kind: 'request'; requestId: string; change: 'SUBMITTED' | 'DECIDED' | 'CLOSED' }
  | { kind: 'order'; orderId: string }
  /** For requesters: one of their requests opened or closed. */
  | { kind: 'mine' }
  /** For admins: an entry joined the audit trail. */
  | { kind: 'audit'; seq: number }
  /** For admins: a request was settled by a bypass, had its approvals needed reduced, or has no eligible approver. */
  | { kind: 'alert'; requestId: string; alert: 'BYPASS' | 'QUORUM_REDUCED' | 'NO_APPROVER' }
  /** For approvers and admins, with the demo data: their test mailbox or phone has a new message. */
  | { kind: 'inbox' }
  /** For admins: a user changed, by an admin or by a person's own account event. */
  | { kind: 'users' }
  /** For admins: a connected system was added, changed, closed, reopened or given a new key. */
  | { kind: 'systems' }
  /** For everyone: the request type names may have changed, as a system did. */
  | { kind: 'types' }
  /** For admins: a level's rule changed. */
  | { kind: 'policies' }
  /** The stream (re)opened: anything may have changed while it was closed. */
  | { kind: 'resync' };

/** How long to wait before each new attempt after the stream dropped. */
const RETRY_MS = [1_000, 2_000, 5_000, 10_000, 15_000];
/** How often screens refresh on their own while the stream is down. */
const FALLBACK_MS = 10_000;
/** How often to look whether the steps of the first login are taken, which the stream waits for. */
const SETUP_CHECK_MS = 1_000;
/** The server writes at least every 20 seconds; a stream silent for longer was cut off without being closed. */
const SILENCE_MS = 45_000;

/**
 * The server's live stream: says what changed (a request, an order, a requester's own requests, an admin's alerts or a
 * person's test mailbox) while someone is logged in.
 * The app shell opens it, though not before the person's first login is through; screens subscribe through
 * {@link refreshOnChange}.
 */
@Injectable({ providedIn: 'root' })
export class Live {
  private readonly auth = inject(Auth);
  private readonly messages = new Subject<LiveMessage>();
  private running: AbortController | null = null;

  /** Whether the stream is open. */
  readonly connected = signal(false);
  readonly changes = this.messages.asObservable();

  start(): void {
    if (this.running) return;
    this.running = new AbortController();
    void this.run(this.running.signal);
  }

  stop(): void {
    this.running?.abort();
    this.running = null;
    this.connected.set(false);
  }

  private async run(signal: AbortSignal): Promise<void> {
    let attempt = 0;
    while (!signal.aborted) {
      const token = this.auth.token();
      if (!token) return;
      if (this.auth.setup()) {
        // the token of a first login is refused the stream (403): it opens once the person has their roles
        await pause(SETUP_CHECK_MS, signal);
        continue;
      }
      try {
        const response = await fetch('/api/live', {
          headers: { Authorization: `Bearer ${token}`, Accept: 'text/event-stream' },
          cache: 'no-store',
          signal
        });
        if (response.status === 401) {
          // as the interceptor does: only a 401 to the token the person has now ends the session; one to a token that
          // came before it, which a sign-out or the person's own code reset ended, says nothing of the session after
          if (this.auth.token() === token) this.auth.logout('expired');
          return;
        }
        if (response.ok && response.body) {
          attempt = 0;
          this.connected.set(true);
          this.messages.next({ kind: 'resync' });
          await this.read(response.body);
        }
      } catch {
        // offline, server restarting, or stopped on purpose
      }
      if (signal.aborted) return;
      this.connected.set(false);
      await pause(RETRY_MS[Math.min(attempt++, RETRY_MS.length - 1)], signal);
    }
  }

  /** Reads until the stream ends, or until it has been silent too long to still be connected. */
  private async read(body: ReadableStream<Uint8Array>): Promise<void> {
    const reader = body.getReader();
    const decoder = new TextDecoder();
    const parser = new SseParser();
    for (;;) {
      const watchdog = setTimeout(() => void reader.cancel(), SILENCE_MS);
      const { value, done } = await reader.read().finally(() => clearTimeout(watchdog));
      if (done) return;
      parser.push(decoder.decode(value, { stream: true })).forEach(event => this.dispatch(event));
    }
  }

  private dispatch({ event, data }: SseEvent): void {
    try {
      const body = JSON.parse(data);
      if (event === 'request') this.messages.next({ kind: 'request', requestId: body.requestId, change: body.change });
      else if (event === 'order') this.messages.next({ kind: 'order', orderId: body.orderId });
      else if (event === 'mine') this.messages.next({ kind: 'mine' });
      else if (event === 'users' || event === 'systems' || event === 'types' || event === 'policies') this.messages.next({ kind: event });
      else if (event === 'audit') this.messages.next({ kind: 'audit', seq: body.seq });
      else if (event === 'alert') this.messages.next({ kind: 'alert', requestId: body.requestId, alert: body.alert });
      else if (event === 'inbox') this.messages.next({ kind: 'inbox' });
    } catch {
      // not a message this app knows
    }
  }
}

/** Waits {@code ms}, or until {@code signal} aborts; the abort listener is gone once the wait is over either way. */
export function pause(ms: number, signal: AbortSignal): Promise<void> {
  return new Promise(resolve => {
    if (signal.aborted) return resolve();
    const onAbort = () => { clearTimeout(timer); resolve(); };
    const timer = setTimeout(() => { signal.removeEventListener('abort', onAbort); resolve(); }, ms);
    signal.addEventListener('abort', onAbort, { once: true });
  });
}

/**
 * Keeps a screen's data current: runs {@code load} when the stream reports a change that {@code concerns} the
 * screen, and after every (re)connection. While the stream is down, {@code load} runs every ten seconds instead.
 * Call it from a store's constructor.
 */
export function refreshOnChange(load: () => unknown, concerns: (message: LiveMessage) => boolean): void {
  const live = inject(Live);
  const subscription = live.changes
    .pipe(filter(message => message.kind === 'resync' || concerns(message)), debounceTime(150))
    .subscribe(() => void load());
  const timer = setInterval(() => { if (!live.connected() && !document.hidden) void load(); }, FALLBACK_MS);
  inject(DestroyRef).onDestroy(() => {
    subscription.unsubscribe();
    clearInterval(timer);
  });
}
