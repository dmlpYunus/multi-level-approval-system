import { Injectable, OnDestroy, signal } from '@angular/core';

/** The current time, ticking once a second, for live countdowns. */
@Injectable({ providedIn: 'root' })
export class Clock implements OnDestroy {
  readonly now = signal(Date.now());
  private readonly timer = setInterval(() => this.now.set(Date.now()), 1000);

  /** Whole seconds until {@code iso}, never below zero. */
  secondsUntil(iso: string): number {
    return Math.max(0, Math.floor((new Date(iso).getTime() - this.now()) / 1000));
  }

  ngOnDestroy(): void {
    clearInterval(this.timer);
  }
}
