import { DestroyRef, Injectable, computed, inject, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';

import { OrderView, PlaceOrder } from '../../api/models';
import { Api } from '../../core/api.service';

const REFRESH_MS = 10_000;

/** The trader's orders, refreshed every ten seconds so a decision shows without a reload. */
@Injectable()
export class TraderStore {
  private readonly api = inject(Api);

  readonly orders = signal<OrderView[]>([]);
  readonly loaded = signal(false);
  readonly failed = signal(false);
  readonly pending = computed(() => this.orders().filter(o => o.status === 'PENDING_APPROVAL'));
  readonly settled = computed(() => this.orders().filter(o => o.status !== 'PENDING_APPROVAL').slice(0, 10));

  constructor() {
    void this.load();
    const timer = setInterval(() => { if (!document.hidden) void this.load(); }, REFRESH_MS);
    inject(DestroyRef).onDestroy(() => clearInterval(timer));
  }

  async load(): Promise<void> {
    try {
      this.orders.set(await firstValueFrom(this.api.myOrders()));
      this.failed.set(false);
    } catch {
      this.failed.set(true);
    } finally {
      this.loaded.set(true);
    }
  }

  async place(order: PlaceOrder): Promise<OrderView> {
    const placed = await firstValueFrom(this.api.placeOrder(order));
    await this.load();
    return placed;
  }

  async cancel(id: string): Promise<void> {
    await firstValueFrom(this.api.cancelOrder(id));
    // the order settles when the approval engine's event arrives; look again shortly
    await this.load();
    setTimeout(() => void this.load(), 800);
  }
}
