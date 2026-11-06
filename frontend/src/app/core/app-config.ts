import { Injectable, inject, signal } from '@angular/core';
import { firstValueFrom, timeout } from 'rxjs';

import { Api } from './api.service';

/** How long the app waits at its start for the server to say how it runs. The start waits for the answer, so this bounds it. */
const ANSWER_WITHIN_MS = 5_000;

/**
 * How this installation runs, asked of the server when the app starts, and once more at a login if the start could
 * not find out.
 */
@Injectable({ providedIn: 'root' })
export class AppConfig {
  private readonly api = inject(Api);
  private readonly known = signal<boolean | null>(null);

  /**
   * Whether the demo data is on: the demo people exist, and their one-time codes can be shown on screen. Null until
   * the server has said: the screens take that for "not the demo", except the login, which keeps offering the demo
   * people.
   */
  readonly demo = this.known.asReadonly();

  /**
   * Asks the server, for no longer than a few seconds: the app does not start before this is through, and a server
   * that never answers must not keep it from starting. A server that cannot say, or does not in time, fails nothing:
   * the answer stays unknown.
   */
  async load(): Promise<void> {
    try {
      this.known.set((await firstValueFrom(this.api.config().pipe(timeout(ANSWER_WITHIN_MS)))).demo);
    } catch {
      // unknown stays unknown
    }
  }
}
