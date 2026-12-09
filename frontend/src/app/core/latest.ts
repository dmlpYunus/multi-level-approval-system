import { DestroyRef, inject } from '@angular/core';

/**
 * Lets only the newest of overlapping loads apply its answer: a load that began earlier and answers last is
 * discarded, and so is every load that answers once the owner is destroyed. Create it in an injection context.
 */
export class Latest {
  private sequence = 0;
  private open = true;

  constructor() {
    inject(DestroyRef).onDestroy(() => { this.open = false; });
  }

  /** Starts a load. The returned check says whether its answer may still be applied. */
  begin(): () => boolean {
    const mine = ++this.sequence;
    return () => this.open && mine === this.sequence;
  }
}
