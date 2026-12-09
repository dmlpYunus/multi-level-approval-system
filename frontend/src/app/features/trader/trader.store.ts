import { Injectable, computed, inject, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';

import { OrderView, PlaceOrder } from '../../api/models';
import { Api } from '../../core/api.service';
import { Latest } from '../../core/latest';
import { refreshOnChange } from '../../core/live.service';

/** The trader's orders, reloaded the moment one of them settles. */
@Injectable()
export class TraderStore {
  private readonly api = inject(Api);
  private readonly latest = new Latest();

  readonly orders = signal<OrderView[]>([]);
  readonly loaded = signal(false);
  readonly failed = signal(false);
  /** Whether a load has ended well: the one rule for saying a list is empty, which a failed load does not show. */
  readonly ready = computed(() => this.loaded() && !this.failed());
  readonly pending = computed(() => this.orders().filter(o => o.status === 'PENDING_APPROVAL'));
  readonly settled = computed(() => this.orders().filter(o => o.status !== 'PENDING_APPROVAL').slice(0, 10));

  constructor() {
    void this.load();
    refreshOnChange(() => this.load(), message => message.kind === 'order');
  }

  async load(): Promise<void> {
    const load = this.latest.begin();
    try {
      const orders = await firstValueFrom(this.api.myOrders());
      if (!load.apply()) return;
      this.orders.set(orders);
      this.failed.set(false);
    } catch {
      if (load.live()) this.failed.set(true);
    } finally {
      if (load.live()) this.loaded.set(true);
    }
  }

  async place(order: PlaceOrder): Promise<OrderView> {
    const placed = await firstValueFrom(this.api.placeOrder(order));
    await this.load();
    return placed;
  }

  /** The order settles a moment later, when the approval engine's event arrives; the live stream reports it. */
  async cancel(id: string): Promise<void> {
    await firstValueFrom(this.api.cancelOrder(id));
    await this.load();
  }
}
