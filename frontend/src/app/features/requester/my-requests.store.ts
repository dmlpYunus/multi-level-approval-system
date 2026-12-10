import { Injectable, computed, inject, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';

import { MyRequest } from '../../api/models';
import { Api } from '../../core/api.service';
import { Latest } from '../../core/latest';
import { refreshOnChange } from '../../core/live.service';
import { RequestTypes } from '../../core/request-types';

/** The requester's own requests, reloaded the moment one of them opens or closes. */
@Injectable()
export class MyRequestsStore {
  private readonly api = inject(Api);
  private readonly types = inject(RequestTypes);
  private readonly latest = new Latest();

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
    const load = this.latest.begin();
    try {
      const rows = await firstValueFrom(this.api.myRequests());
      // the names come first, so that the rows are never shown with a type's code
      await this.types.ensure(rows.map(r => r.type));
      if (!load.apply()) return;
      this.rows.set(rows);
      this.failed.set(false);
    } catch {
      if (load.live()) this.failed.set(true);
    } finally {
      if (load.live()) this.loaded.set(true);
    }
  }
}
