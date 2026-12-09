import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { providePrimeNG } from 'primeng/config';
import { Subject } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { I18n } from '../../core/i18n/i18n.service';
import { Live } from '../../core/live.service';
import { NewOrder } from './new-order';
import { TraderStore } from './trader.store';

describe('NewOrder', () => {
  let backend: HttpTestingController;

  beforeEach(() => {
    localStorage.setItem('mlas.lang', 'en');
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), providePrimeNG({ theme: 'none' }), TraderStore,
      { provide: Live, useValue: { changes: new Subject().asObservable(), connected: signal(true) } }] });
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => TestBed.resetTestingModule());

  async function render() {
    const fixture = TestBed.createComponent(NewOrder);
    fixture.detectChanges();
    backend.expectOne('/api/orders').flush([]);
    await fixture.whenStable();
    fixture.detectChanges();
    // the component's protected signals are what the fields write to
    return { fixture, c: fixture.componentInstance as any, el: fixture.nativeElement as HTMLElement };
  }

  it('dates the new order in the strip as it dates the past ones, by the day, without the word Today', async () => {
    const { c } = await render();
    expect(c.leaf().date).toBe(TestBed.inject(I18n).day(Date.now()));
  });

  it.each([19.99, 1.1, 4.35, 0.01, 9999999.99, 48.2])('accepts the price %s', async price => {
    const { c } = await render();
    c.price.set(price);
    expect(c.errors().price).toBeUndefined();
  });

  it.each([1.005, 0, -1, 10000000, 0.001, 1234.567])('refuses the price %s', async price => {
    const { c } = await render();
    c.price.set(price);
    expect(c.errors().price).toBe('trader.invalidPrice');
  });

  it('refuses a quantity above the server limit and names the limit in the text', async () => {
    const { fixture, c, el } = await render();
    c.quantity.set(1_000_000_000);
    expect(c.errors().quantity).toBeUndefined();
    c.quantity.set(1_000_000_001);
    c.attempted.set(true);
    fixture.detectChanges();
    expect(c.errors().quantity).toBe('trader.invalidQuantity');
    expect(el.textContent).toContain('1,000,000,000');
  });

  it('shows the cleaned symbol in the box, also when the cleaned value did not change', async () => {
    const { fixture, c, el } = await render();
    const box = el.querySelector('input[name="symbol"]') as HTMLInputElement;
    for (const typed of ['thyao1', 'THYAO1']) {
      box.value = typed;
      box.dispatchEvent(new Event('input'));
      fixture.detectChanges();
      await fixture.whenStable();
      expect(box.value).toBe('THYAO');
      expect(c.symbol()).toBe('THYAO');
    }
  });

  /** Sends an order for THYAO as the trader does, and has the server take it: the form is empty again. */
  async function sendOne(fixture: { detectChanges(): void; whenStable(): Promise<unknown> }, c: any): Promise<void> {
    c.symbol.set('THYAO');
    c.quantity.set(10);
    c.price.set(19.99);
    const sending = c.send();
    backend.expectOne(r => r.method === 'POST' && r.url === '/api/orders')
      .flush({ id: 'n1', symbol: 'THYAO', side: 'BUY', quantity: 10, price: 19.99, amount: 199.9, status: 'PENDING_APPROVAL' });
    await new Promise(resolve => setTimeout(resolve));
    backend.expectOne('/api/orders').flush([]);
    await sending;
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
  }

  const sendButton = (el: HTMLElement) => el.querySelector('button[type="submit"]') as HTMLButtonElement;

  it('says what to fix in the next order too: once it is being typed, Send is on and pressing it shows each error', async () => {
    const { fixture, c, el } = await render();
    await sendOne(fixture, c);
    expect(sendButton(el).disabled).toBe(true);

    // a quantity above the limit is typed into the box
    fixture.debugElement.query(By.css('p-inputnumber[name="quantity"]')).triggerEventHandler('ngModelChange', 1_000_000_001);
    fixture.detectChanges();

    expect(sendButton(el).disabled).toBe(false);
    sendButton(el).click();
    fixture.detectChanges();

    backend.expectNone(r => r.method === 'POST');
    expect(el.textContent).toContain('1,000,000,000');
    expect(Array.from(el.querySelectorAll('small.err')).map(e => e.textContent?.trim())).toHaveLength(3);
  });

  it('empties the fields after a send, keeps Send disabled until the next order is typed, and drops the note then', async () => {
    const { fixture, c, el } = await render();
    await sendOne(fixture, c);

    expect(c.symbol()).toBe('');
    expect(c.quantity()).toBeNull();
    expect(c.price()).toBeNull();
    expect((el.querySelector('input[name="symbol"]') as HTMLInputElement).value).toBe('');
    expect(el.querySelector('button[type="submit"]')!.hasAttribute('disabled')).toBe(true);
    expect(el.textContent).toContain('awaiting approval');

    const box = el.querySelector('input[name="symbol"]') as HTMLInputElement;
    box.value = 'a';
    box.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    expect(el.textContent).not.toContain('awaiting approval');
    // the next order is being typed: Send is on, and a press shows what is still missing
    expect(el.querySelector('button[type="submit"]')!.hasAttribute('disabled')).toBe(false);

    c.symbol.set('ASELS');
    c.quantity.set(5);
    c.price.set(1.1);
    fixture.detectChanges();
    expect(el.querySelector('button[type="submit"]')!.hasAttribute('disabled')).toBe(false);
  });

  describe('the note of a send that awaits approval', () => {
    const placed = { id: 'n1', symbol: 'THYAO', side: 'BUY', quantity: 10, price: 19.99, amount: 199.9, createdAt: '2026-12-09T09:00:00Z' };

    /** The server holds the order of sendOne as pending: it is listed, and the note is for it. */
    async function sendListed(fixture: { detectChanges(): void; whenStable(): Promise<unknown> }, c: any): Promise<void> {
      c.symbol.set('THYAO');
      c.quantity.set(10);
      c.price.set(19.99);
      const sending = c.send();
      backend.expectOne(r => r.method === 'POST' && r.url === '/api/orders').flush({ ...placed, status: 'PENDING_APPROVAL' });
      await new Promise(resolve => setTimeout(resolve));
      backend.expectOne('/api/orders').flush([{ ...placed, status: 'PENDING_APPROVAL' }]);
      await sending;
      fixture.detectChanges();
    }

    it.each(['CANCELLED', 'APPROVED', 'REJECTED'])('goes when the order is %s, from the list or live', async status => {
      const { fixture, c, el } = await render();
      await sendListed(fixture, c);
      expect(el.textContent).toContain('awaiting approval');

      TestBed.inject(TraderStore).orders.set([{ ...placed, status } as any]);
      fixture.detectChanges();

      expect(el.textContent).not.toContain('awaiting approval');
    });

    it('stays while the order is still pending, and the next typing still clears it', async () => {
      const { fixture, c, el } = await render();
      await sendListed(fixture, c);

      TestBed.inject(TraderStore).orders.set([{ ...placed, status: 'PENDING_APPROVAL' } as any, { ...placed, id: 'n2', status: 'PENDING_APPROVAL' } as any]);
      fixture.detectChanges();
      expect(el.textContent).toContain('awaiting approval');

      const box = el.querySelector('input[name="symbol"]') as HTMLInputElement;
      box.value = 'a';
      box.dispatchEvent(new Event('input'));
      fixture.detectChanges();
      expect(el.textContent).not.toContain('awaiting approval');
    });
  });

  describe('the symbol box', () => {
    const symbolBox = (el: HTMLElement) => el.querySelector('input[name="symbol"]') as HTMLInputElement;

    it('keeps the caret among the letters that stay when characters are removed', async () => {
      const { c, el } = await render();
      const box = symbolBox(el);
      box.value = 'ab1cd';
      box.setSelectionRange(3, 3);
      box.dispatchEvent(new Event('input'));

      expect(box.value).toBe('ABCD');
      expect([box.selectionStart, box.selectionEnd]).toEqual([2, 2]);
      expect(c.symbol()).toBe('ABCD');
    });

    it('keeps the caret in the middle when only the case changes', async () => {
      const { el } = await render();
      const box = symbolBox(el);
      box.value = 'ERxEGL';
      box.setSelectionRange(3, 3);
      box.dispatchEvent(new Event('input'));

      expect(box.value).toBe('ERXEGL');
      expect(box.selectionStart).toBe(3);
    });

    it('does not rewrite the box while a composition is going on, and cleans it when it ends', async () => {
      const { c, el } = await render();
      const box = symbolBox(el);
      box.value = 'ab1';
      box.dispatchEvent(new InputEvent('input', { isComposing: true }));

      expect(box.value).toBe('ab1');
      expect(c.symbol()).toBe('EREGL');

      box.dispatchEvent(new Event('compositionend'));
      expect(box.value).toBe('AB');
      expect(c.symbol()).toBe('AB');
    });
  });
});
