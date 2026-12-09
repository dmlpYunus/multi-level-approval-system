import { Injectable, computed, inject, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';

import { ApprovalView, SentSample } from '../../api/models';
import { Api, LIST_LIMIT } from '../../core/api.service';
import { Latest } from '../../core/latest';
import { refreshOnChange } from '../../core/live.service';
import { RequestSubjects, Row, peopleOf } from '../../core/request-subjects';
import { RequestTypes } from '../../core/request-types';
import { UserDirectory } from '../../core/user-directory';

/** Every pending request with every vote, for the admin, reloaded when a request arrives, gets a vote or closes. */
@Injectable()
export class AdminStore {
  private readonly api = inject(Api);
  private readonly latest = new Latest();
  private readonly subjects = new RequestSubjects(this.api, inject(RequestTypes));
  private readonly directory = new UserDirectory(this.api);

  readonly pending = signal<ApprovalView[]>([]);
  readonly orders = this.subjects.orders;
  readonly contexts = this.subjects.contexts;
  readonly users = this.directory.users;
  /** Whether the last load that ended well was as long as the server gives: it may hold more, the least urgent. */
  readonly capped = signal(false);
  readonly loaded = signal(false);
  readonly failed = signal(false);
  /** Whether a load has ended well: the one rule for saying a list is empty, which a failed load does not show. */
  readonly ready = computed(() => this.loaded() && !this.failed());
  /** The request on screen. It stays after it leaves the pending list, so its outcome shows in place. */
  readonly focus = signal<string | null>(null);
  /** The request on screen once it closed. */
  readonly extra = signal<ApprovalView | null>(null);
  readonly rows = computed<Row[]>(() => this.pending().map(a => this.row(a)));

  constructor() {
    void this.load();
    refreshOnChange(() => this.load(), message => message.kind === 'request'
      && (message.change === 'SUBMITTED' || this.pending().some(a => a.id === message.requestId)));
  }

  /** Loads the pending list. Only the newest load applies its answer. */
  async load(): Promise<void> {
    const load = this.latest.begin();
    try {
      const pending = await firstValueFrom(this.api.allPending());
      if (!load.live()) return;
      await this.directory.know(peopleOf(pending));
      if (!load.live()) return;
      await this.subjects.load(pending);
      if (!load.live()) return;
      const extra = await this.subjects.kept(this.focus(), pending, this.find(this.focus())?.approval ?? null);
      if (extra) await this.directory.know(peopleOf([extra]));
      if (!load.apply()) return;
      // set together, so the request on screen never drops out
      this.pending.set(pending);
      this.capped.set(pending.length >= LIST_LIMIT);
      this.extra.set(extra);
      this.failed.set(false);
    } catch {
      if (load.live()) this.failed.set(true);
    } finally {
      if (load.live()) this.loaded.set(true);
    }
  }

  row(approval: ApprovalView): Row {
    return this.subjects.row(approval);
  }

  /** The pending request with {@code id}, or the closed one kept on screen. */
  find(id: string | null): Row | null {
    return this.subjects.find(id, [this.pending()], this.extra());
  }

  /** Has a demo system send a sample request, and says which one it sent. It reaches the list through the live stream, like any request. */
  sendSample(): Promise<SentSample> {
    return firstValueFrom(this.api.sendSampleRequest());
  }

  async reject(id: string, reason: string): Promise<void> {
    await firstValueFrom(this.api.adminReject(id, reason));
    await this.load();
  }

  /** Approves alone, with the admin's one-time code. A code the server turns down fails the call, and nothing is loaded. */
  async bypass(id: string, reason: string, code: string): Promise<void> {
    await firstValueFrom(this.api.bypass(id, reason, code));
    await this.load();
  }
}
