import { ChangeDetectionStrategy, Component, computed, inject, output, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ButtonModule } from 'primeng/button';
import { InputNumberModule } from 'primeng/inputnumber';
import { InputTextModule } from 'primeng/inputtext';
import { SelectButtonModule } from 'primeng/selectbutton';

import { OrderSide, OrderView } from '../../api/models';
import { I18n } from '../../core/i18n/i18n.service';
import { media } from '../../core/media';
import { MessageKey } from '../../core/i18n/tr';
import { AmountBlock } from '../../ui/amount-block';
import { CounterfoilStrip } from '../../ui/counterfoil-strip';
import { TraderStore } from './trader.store';

const SYMBOL = /^[A-Z]{3,6}$/;
/** The server's limits, from `trading/PlaceOrder.java`: quantity `@Max(1_000_000_000)`, price `@Digits(integer = 7, fraction = 2)`. */
const MAX_QUANTITY = 1_000_000_000;
const MAX_PRICE = 9_999_999.99;

/** The blank cheque leaf on top, the trader's counterfoil torn along the perforation below. */
@Component({
  selector: 'g-new-order',
  imports: [FormsModule, ButtonModule, InputNumberModule, InputTextModule, SelectButtonModule, AmountBlock, CounterfoilStrip],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './new-order.html',
  styleUrl: './new-order.css'
})
export class NewOrder {
  protected readonly i18n = inject(I18n);
  protected readonly store = inject(TraderStore);
  readonly placed = output<OrderView>();
  /** Below a laptop width the eleven stubs no longer fit, so the strip scrolls. */
  protected readonly narrow = media('(max-width: 1024px)');

  protected readonly symbol = signal('EREGL');
  protected readonly side = signal<OrderSide>('BUY');
  protected readonly quantity = signal<number | null>(1500);
  protected readonly price = signal<number | null>(48.2);
  protected readonly attempted = signal(false);
  protected readonly sending = signal(false);
  protected readonly result = signal<'sent' | 'sentDone' | 'failed' | null>(null);

  protected readonly sides = computed(() => [
    { label: this.i18n.t('side.BUY'), value: 'BUY' }, { label: this.i18n.t('side.SELL'), value: 'SELL' }
  ]);
  protected readonly amount = computed(() => Math.round((this.quantity() ?? 0) * (this.price() ?? 0) * 100) / 100);
  protected readonly errors = computed(() => {
    const e: Partial<Record<'symbol' | 'quantity' | 'price', MessageKey>> = {};
    if (!SYMBOL.test(this.symbol())) e.symbol = 'trader.invalidSymbol';
    const q = this.quantity();
    if (q == null || q < 1 || q > MAX_QUANTITY || !Number.isInteger(q)) e.quantity = 'trader.invalidQuantity';
    const p = this.price();
    if (p == null || p <= 0 || p > MAX_PRICE || !hasTwoDecimalsAtMost(p)) e.price = 'trader.invalidPrice';
    return e;
  });
  /** The limits, formatted for the interface language, for the field errors' text. */
  protected readonly limits = computed(() => ({
    maxQuantity: this.i18n.number(MAX_QUANTITY), maxPrice: this.i18n.number(MAX_PRICE, 2)
  }));
  /**
   * Right after a send the fields are empty, and Send is off: an empty order is not sent by a second press. The first edit
   * of the next order ends it, so that Send, or Enter, shows what is wrong with what is being typed, as it does for the
   * first order.
   */
  protected readonly sentOnce = signal(false);
  protected readonly valid = computed(() => Object.keys(this.errors()).length === 0);
  protected readonly leaf = computed(() => ({
    amount: this.amount(), date: this.i18n.t('common.today'), symbol: this.symbol() || '—', side: this.side(),
    label: this.i18n.t('trader.legendNew')
  }));

  /** The box shows exactly the cleaned symbol that will be sent, even when the signal's value did not change. */
  protected onSymbol(box: HTMLInputElement): void {
    const cleaned = box.value.toUpperCase().replace(/[^A-Z]/g, '').slice(0, 6);
    if (box.value !== cleaned) box.value = cleaned;
    this.symbol.set(cleaned);
    this.touched();
  }

  /** The next order is being typed: the note of the last one goes, and Send is on again. */
  protected touched(): void {
    this.result.set(null);
    this.sentOnce.set(false);
  }

  protected async send(): Promise<void> {
    this.attempted.set(true);
    if (!this.valid() || this.sending()) return;
    this.sending.set(true);
    try {
      const order = await this.store.place({ symbol: this.symbol(), side: this.side(), quantity: this.quantity()!, price: this.price()! });
      this.result.set(order.status === 'PENDING_APPROVAL' ? 'sent' : 'sentDone');
      this.attempted.set(false);
      this.symbol.set('');
      this.quantity.set(null);
      this.price.set(null);
      this.sentOnce.set(true);
      this.placed.emit(order);
    } catch {
      this.result.set('failed');
    } finally {
      this.sending.set(false);
    }
  }
}

/** Whether the price has at most two decimals; compared in whole cents with a tolerance, never by float equality. */
function hasTwoDecimalsAtMost(price: number): boolean {
  const cents = price * 100;
  return Math.abs(Math.round(cents) - cents) < 1e-6;
}
