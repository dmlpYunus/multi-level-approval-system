import { Injectable, computed, inject, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';

import { MyRequest } from '../../api/models';
import { Api } from '../../core/api.service';
import { refreshOnChange } from '../../core/live.service';

/** The requester's own requests, reloaded the moment one of them opens or closes. */
@Injectable()
export class MyRequestsStore {
  private readonly api = inject(Api);

  /** The requests awaiting approval, then up to ten settled ones, as the server sends them. */
  readonly rows = signal<MyRequest[]>([]);
  readonly loaded = signal(false);
  readonly failed = signal(false);
  readonly pending = computed(() => this.rows().filter(r => r.status === 'PENDING_APPROVAL'));
  readonly settled = computed(() => this.rows().filter(r => r.status !== 'PENDING_APPROVAL'));

  constructor() {
    void this.load();
    refreshOnChange(() => this.load(), message => message.kind === 'mine');
  }

  async load(): Promise<void> {
    try {
      this.rows.set(await firstValueFrom(this.api.myRequests()));
      this.failed.set(false);
    } catch {
      this.failed.set(true);
    } finally {
      this.loaded.set(true);
    }
  }
}
