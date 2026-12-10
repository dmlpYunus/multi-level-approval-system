import { signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';

import { UserSummary } from '../api/models';
import { Api } from './api.service';

/** How long an id that the list did not have is left alone before the list is fetched again for it. */
const RETRY_MS = 60_000;

/**
 * The people a screen names, by id. The list is fetched with the first lookup; a lookup that meets an id the list
 * does not have fetches it again, as someone may have been added since (a name changed under a known id is read again
 * only when the screen is opened anew), but at most once per id per
 * minute and with one fetch in flight at a time.
 */
export class UserDirectory {
  readonly users = signal<Record<string, UserSummary>>({});
  private fetched = false;
  private inFlight: Promise<void> | null = null;
  private readonly tried = new Map<string, number>();

  constructor(private readonly api: Api, private readonly now: () => number = Date.now) {}

  /**
   * Makes sure the people with {@code ids} are known if the server knows them. The first fetch that fails fails the
   * call; a later one that fails keeps the list as it was.
   */
  async know(ids: Iterable<string | null | undefined>): Promise<void> {
    const unknown = [...new Set(ids)].filter((id): id is string => !!id && !this.users()[id]);
    const now = this.now();
    const due = !this.fetched || unknown.some(id => now - (this.tried.get(id) ?? -Infinity) >= RETRY_MS);
    if (!due) return;
    if (!this.inFlight) {
      this.inFlight = this.fetch().finally(() => { this.inFlight = null; });
    }
    await this.inFlight;
    for (const id of unknown) if (!this.users()[id]) this.tried.set(id, now);
  }

  private async fetch(): Promise<void> {
    try {
      const users = await firstValueFrom(this.api.users());
      this.users.set(Object.fromEntries(users.map(u => [u.id, u])));
      this.fetched = true;
    } catch (error) {
      if (!this.fetched) throw error;
    }
  }
}
