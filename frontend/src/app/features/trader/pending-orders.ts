import { HttpErrorResponse } from '@angular/common/http';
import { NgTemplateOutlet } from '@angular/common';
import { ChangeDetectionStrategy, Component, ElementRef, Injector, afterNextRender, computed, inject, input, output, signal } from '@angular/core';
import { TableModule } from 'primeng/table';

import { OrderView } from '../../api/models';
import { I18n } from '../../core/i18n/i18n.service';
import { media } from '../../core/media';
import { trackById } from '../../core/track';
import { JustAsked } from '../../ui/just-asked';
import { AmountBlock } from '../../ui/amount-block';
import { Countdown } from '../../ui/countdown';
import { StatusChip } from '../../ui/status-chip';
import { TraderStore } from './trader.store';

/** Orders still waiting: status and estimated result time only. Never counts, names, level or reasons. */
@Component({
  selector: 'g-pending-orders',
  imports: [NgTemplateOutlet, TableModule, AmountBlock, Countdown, JustAsked, StatusChip],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './pending-orders.html',
  styleUrl: './pending-orders.css'
})
export class PendingOrders {
  protected readonly i18n = inject(I18n);
  protected readonly store = inject(TraderStore);
  readonly selectedId = input<string | null>(null);
  readonly selectedIdChange = output<string>();

  private readonly host = inject(ElementRef<HTMLElement>);
  private readonly injector = inject(Injector);
  protected readonly phone = media('(max-width: 720px)');
  protected readonly trackById = trackById;
  protected readonly confirming = signal<string | null>(null);
  /** Whether a cancellation is on its way: a second one for the same order would be refused after the first went through. */
  private cancelling = false;
  /** Why the last cancellation did not go through: the order's time had run out, or any other failure. */
  protected readonly cancelProblem = signal<'late' | 'failed' | null>(null);
  protected readonly selected = computed(() => {
    const pending = this.store.pending();
    return pending.find(o => o.id === this.selectedId()) ?? pending.at(0) ?? null;
  });

  /** Asking puts focus on the confirm button; going back returns it to İptal et. */
  protected ask(id: string | null, focus: string): void {
    this.confirming.set(id);
    afterNextRender(() => (this.host.nativeElement.querySelector(focus) as HTMLElement | null)?.focus(), { injector: this.injector });
  }

  protected async cancel(order: OrderView): Promise<void> {
    if (this.cancelling) return;
    this.cancelling = true;
    this.confirming.set(null);
    this.cancelProblem.set(null);
    try {
      await this.store.cancel(order.id);
    } catch (e) {
      this.cancelProblem.set(e instanceof HttpErrorResponse && e.error?.violation === 'DEADLINE_PASSED' ? 'late' : 'failed');
      await this.store.load();
    } finally {
      this.cancelling = false;
    }
  }
}
