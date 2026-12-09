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

  /** The pending order the note of the last send is about, when the store listed it: the note goes when the order is no longer pending. */
  private readonly followed = signal<string | null>(null);
  /** What the note says: the result of the last send, which for an order awaiting approval lasts as long as the order does. */
  protected readonly note = computed(() => {
    const result = this.result();
    const id = this.followed();
    return result === 'sent' && id !== null && !this.store.pending().some(o => o.id === id) ? null : result;
  });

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
    amount: this.amount(), date: this.i18n.day(Date.now()), symbol: this.symbol() || '—', side: this.side(),
    label: this.i18n.t('trader.legendNew')
  }));

  /**
   * The box shows exactly the cleaned symbol that will be sent, even when the signal's value did not change. The caret
   * stays where it was among the letters that stay; nothing is rewritten while an IME composition is going on, and the
   * end of the composition cleans what it made.
   */
  protected onSymbol(event: Event): void {
    if ((event as InputEvent).isComposing) return;
    const box = event.target as HTMLInputElement;
    const cleaned = clean(box.value);
    if (box.value !== cleaned) {
      const start = box.selectionStart;
      const end = box.selectionEnd;
      const before = box.value;
      box.value = cleaned;
      if (start !== null && end !== null) {
        box.setSelectionRange(Math.min(clean(before.slice(0, start), false).length, cleaned.length), Math.min(clean(before.slice(0, end), false).length, cleaned.length));
      }
    }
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
      this.followed.set(order.status === 'PENDING_APPROVAL' && this.store.pending().some(o => o.id === order.id) ? order.id : null);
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

/** The letters a symbol keeps, in capitals: the first six unless {@code cut} is off (the part before the caret is not cut). */
function clean(text: string, cut = true): string {
  const letters = text.toUpperCase().replace(/[^A-Z]/g, '');
  return cut ? letters.slice(0, 6) : letters;
}

/** Whether the price has at most two decimals; compared in whole cents with a tolerance, never by float equality. */
function hasTwoDecimalsAtMost(price: number): boolean {
  const cents = price * 100;
  return Math.abs(Math.round(cents) - cents) < 1e-6;
}
