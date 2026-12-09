import { DestroyRef, inject } from '@angular/core';

/**
 * Lets a load apply its answer only if it is newer than the last one applied: an older load that answers after a newer
 * one is discarded, but when loads answer in order each applies, so that loads started faster than they finish (the
 * fallback timer while the live stream is down) never starve the screen. Nothing applies once the owner is destroyed.
 * Create it in an injection context.
 */
export class Latest {
  private sequence = 0;
  private applied = 0;
  private open = true;

  constructor() {
    inject(DestroyRef).onDestroy(() => { this.open = false; });
  }

  /** Starts a load. The returned check says whether its answer may be applied; a yes makes it the last applied. */
  begin(): () => boolean {
    const mine = ++this.sequence;
    return () => {
      if (!this.open || mine < this.applied) return false;
      this.applied = mine;
      return true;
    };
  }
}
