import { NgTemplateOutlet } from '@angular/common';
import { ChangeDetectionStrategy, Component, ElementRef, afterRenderEffect, computed, inject, input, output, viewChild } from '@angular/core';

import { OrderSide, OrderView } from '../api/models';
import { I18n } from '../core/i18n/i18n.service';
import { MessageKey } from '../core/i18n/tr';
import { ChipStatus, chipStatusOf } from './status-chip';

/** The request at the end of the strip. */
export type Leaf = { amount: number; date: string; symbol: string; side: OrderSide; label: string };

/** Bar heights on one honest scale: the tallest of the past orders and the leaf fills {@code height}. */
export function barHeights(amounts: number[], leaf: number, height: number): { bars: number[]; leaf: number; max: number } {
  const max = Math.max(leaf, ...amounts);
  const px = (v: number) => Math.max(2, Math.round((v / max) * height));
  return { bars: amounts.map(px), leaf: px(leaf), max };
}

/**
 * The counterfoil strip (koçan şeridi): the past orders as narrow stubs, oldest first, and the request as the
 * last, accented leaf. With {@code pickable} each stub is a button that asks the parent to open its detail.
 */
@Component({
  selector: 'g-counterfoil-strip',
  imports: [NgTemplateOutlet],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './counterfoil-strip.html',
  styleUrl: './counterfoil-strip.css',
  host: { '[style.--bh.px]': 'barHeight()' }
})
export class CounterfoilStrip {
  protected readonly i18n = inject(I18n);

  /** Past orders, newest first. */
  readonly orders = input.required<OrderView[]>();
  readonly leaf = input.required<Leaf>();
  readonly average = input<number | null>(null);
  readonly ratio = input<number | null>(null);
  readonly barHeight = input(104);
  readonly fill = input(false);
  readonly scroll = input(false);
  readonly label = input('');
  /** The id of the region a picked stub opens; enables picking. */
  readonly controls = input<string | null>(null);
  readonly selectedId = input<string | null>(null);
  readonly picked = output<OrderView>();

  private readonly wrap = viewChild<ElementRef<HTMLElement>>('wrap');

  constructor() {
    // a scrolling strip opens at its end, on the request, with the latest orders beside it
    afterRenderEffect(() => {
      const el = this.wrap()?.nativeElement;
      if (el && this.scroll() && this.orders().length) el.scrollLeft = el.scrollWidth;
    });
  }

  protected readonly oldestFirst = computed(() => [...this.orders()].reverse());
  protected readonly scale = computed(() =>
    barHeights(this.oldestFirst().map(o => o.amount), this.leaf().amount, this.barHeight()));
  protected readonly averageAt = computed(() => {
    const avg = this.average();
    if (avg == null) return null;
    const at = Math.round((avg / this.scale().max) * this.barHeight());
    // a line this close to the baseline reads as a second rule; the legend still gives the average
    return at < 6 ? null : at;
  });

  protected statusOf(order: OrderView): ChipStatus {
    return chipStatusOf(order);
  }

  protected shortLabel(status: ChipStatus): string {
    return this.i18n.t(`status.${status}` as MessageKey);
  }

  protected sideLabel(side: OrderSide): string {
    return this.i18n.t(side === 'BUY' ? 'side.BUY' : 'side.SELL');
  }

  protected bare(amount: number): string {
    return this.i18n.number(amount, 2);
  }
}
