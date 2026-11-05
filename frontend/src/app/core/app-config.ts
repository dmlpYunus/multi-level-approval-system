import { Injectable, inject, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';

import { Api } from './api.service';

/** How this installation runs, asked of the server once, when the app starts. */
@Injectable({ providedIn: 'root' })
export class AppConfig {
  private readonly api = inject(Api);
  private readonly known = signal<boolean | null>(null);

  /**
   * Whether the demo data is on: the demo people exist, and their one-time codes can be shown on screen. Null until
   * the server has said, and for good if it cannot: the screens take that for "not the demo".
   */
  readonly demo = this.known.asReadonly();

  /** Asks the server. A server that cannot say fails nothing: the answer stays unknown. */
  async load(): Promise<void> {
    try {
      this.known.set((await firstValueFrom(this.api.config())).demo);
    } catch {
      // unknown stays unknown
    }
  }
}
