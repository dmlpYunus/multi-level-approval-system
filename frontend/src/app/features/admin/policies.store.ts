import { Injectable, inject, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';

import { PolicyChange, PolicyView } from '../../api/models';
import { Api } from '../../core/api.service';
import { refreshOnChange } from '../../core/live.service';

/**
 * The time limit of a rule in minutes, from the hours, minutes and seconds it is sent in (`PT1H30M` is 90): 0 for none,
 * and part of a minute for the seconds that only a call to the server can set (`PT1M30S` is 1.5).
 */
export function minutesOf(timeout: string): number {
  const parts = /^PT(?:(\d+)H)?(?:(\d+)M)?(?:(\d+(?:\.\d+)?)S)?$/.exec(timeout);
  return parts ? (Number(parts[1] ?? 0) * 3600 + Number(parts[2] ?? 0) * 60 + Number(parts[3] ?? 0)) / 60 : 0;
}

/**
 * The rule of every level for the admin, in the order the server sends them, and what the admin does with them. A save
 * answers with the level as it is now, which takes the place of the one in the list, so the list is not asked for again. A
 * call that the server turns down fails, for the screen to say why.
 *
 * One thing is changed at a time ({@link busy}): what answers must find the screen as it was.
 */
@Injectable()
export class PoliciesStore {
  private readonly api = inject(Api);
  private readonly working = signal(false);
  /** How many times the list was asked for: only the answer to the last question is shown. */
  private asked = 0;

  readonly policies = signal<PolicyView[]>([]);
  readonly failed = signal(false);
  /** A rule is being saved: what answers must find the screen as it was, so nothing else is offered until it has. */
  readonly busy = this.working.asReadonly();

  constructor() {
    void this.load();
    refreshOnChange(() => this.load(), message => message.kind === 'policies');
  }

  async load(): Promise<void> {
    const question = ++this.asked;
    try {
      const policies = await firstValueFrom(this.api.policies());
      // a later question was asked meanwhile: its answer is the one to show, however late this one comes
      if (question !== this.asked) return;
      this.policies.set(policies);
      this.failed.set(false);
    } catch {
      if (question === this.asked) this.failed.set(true);
    }
  }

  /** Gives a level its rule, every part of it, with the admin's one-time code; the level then shows as the server answers. */
  async change(level: number, change: PolicyChange, code: string): Promise<void> {
    this.working.set(true);
    try {
      const changed = await firstValueFrom(this.api.changePolicy(level, change, code));
      this.policies.update(all => all.map(p => (p.level === changed.level ? changed : p)));
    } finally {
      this.working.set(false);
    }
  }
}
