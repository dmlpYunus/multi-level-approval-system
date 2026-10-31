import { Injectable, signal } from '@angular/core';

/** How many requests wait for the logged-in approver; the approver store keeps it, the nav shows it. */
@Injectable({ providedIn: 'root' })
export class QueueCount {
  readonly count = signal<number | null>(null);
}
