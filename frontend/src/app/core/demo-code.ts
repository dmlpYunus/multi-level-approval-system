import { HttpErrorResponse } from '@angular/common/http';
import { Injectable, inject, signal } from '@angular/core';
import { Subscription } from 'rxjs';

import { Api } from './api.service';

/** The longest the code goes without being asked for again. */
const LONGEST_WAIT_MS = 30_000;
/** The shortest between two questions: a clock that runs ahead of the server's would otherwise ask over and over. */
const SHORTEST_WAIT_MS = 1_000;

/**
 * The caller's own one-time code, which only the demo shows on screen: its people have no phone to read it from.
 * While something {@link watch}es, the server is asked for it when the 30-second step it belongs to ends, and in any
 * case at least every 30 seconds. The code is null where there is none to show: while the server has none to give
 * until the step turns, when it cannot be asked (asked again in 30 seconds), and when it has no code for the caller
 * at all (a 404: outside the demo, or no phone linked), which is not asked again until someone watches or refreshes.
 * Of those, only the first is {@link waiting}: a code is on its way, and the others have none to wait for.
 */
@Injectable({ providedIn: 'root' })
export class DemoCode {
  private readonly api = inject(Api);
  private readonly shown = signal<string | null>(null);
  private readonly expected = signal(false);
  private watchers = 0;
  /** The server said it has no code for the caller (404): asking again would change nothing. */
  private missing = false;
  private timer: ReturnType<typeof setTimeout> | undefined;
  private question: Subscription | undefined;

  /** The code to type, in two groups of three: {@code 482 913}. */
  readonly code = this.shown.asReadonly();

  /**
   * Whether the server said it has no code to give until the step turns, because the next one was used already: the
   * code is null and will come. False wherever the code is null for another reason, and before the first answer.
   */
  readonly waiting = this.expected.asReadonly();

  /** Starts keeping the code current. The function it returns ends this watch, and only this one. */
  watch(): () => void {
    if (this.watchers++ === 0 || this.missing) this.refresh();
    let watching = true;
    return () => {
      if (!watching) return;
      watching = false;
      if (--this.watchers === 0) this.stop();
    };
  }

  /** Asks for the code now, as when the one shown was used. Does nothing while nobody watches. */
  refresh(): void {
    if (this.watchers === 0) return;
    this.question?.unsubscribe();
    clearTimeout(this.timer);
    this.missing = false;
    this.question = this.api.demoCode().subscribe({
      next: answer => {
        const code = DemoCode.grouped(answer.code);
        this.shown.set(code);
        this.expected.set(!code);
        this.askAgainIn(DemoCode.waitUntil(answer.validUntil));
      },
      error: (error: unknown) => {
        this.shown.set(null);
        this.expected.set(false);
        if (error instanceof HttpErrorResponse && error.status === 404) this.missing = true;
        else this.askAgainIn(LONGEST_WAIT_MS);
      }
    });
  }

  private askAgainIn(milliseconds: number): void {
    this.timer = setTimeout(() => this.refresh(), milliseconds);
  }

  /** Nobody watches any more: no question is asked, and the code, which would be old by the next watch, goes. */
  private stop(): void {
    this.question?.unsubscribe();
    this.question = undefined;
    clearTimeout(this.timer);
    this.missing = false;
    this.shown.set(null);
    this.expected.set(false);
  }

  /** How long to wait for the step to end, between the shortest and the longest wait; the longest if the server's time is not one. */
  private static waitUntil(validUntil: string): number {
    const wait = Date.parse(validUntil) - Date.now();
    return Number.isNaN(wait) ? LONGEST_WAIT_MS : Math.min(LONGEST_WAIT_MS, Math.max(SHORTEST_WAIT_MS, wait));
  }

  /** 482913 as 482 913; anything that is not six digits as it is. */
  private static grouped(code: string | null): string | null {
    return code && /^\d{6}$/.test(code) ? `${code.slice(0, 3)} ${code.slice(3)}` : code;
  }
}
