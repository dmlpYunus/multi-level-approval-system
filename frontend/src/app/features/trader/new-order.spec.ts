import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { providePrimeNG } from 'primeng/config';
import { Subject } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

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

  it('empties the fields after a send, keeps Send disabled, and drops the note once the next order is typed', async () => {
    const { fixture, c, el } = await render();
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
    expect(el.querySelector('button[type="submit"]')!.hasAttribute('disabled')).toBe(true);

    c.symbol.set('ASELS');
    c.quantity.set(5);
    c.price.set(1.1);
    fixture.detectChanges();
    expect(el.querySelector('button[type="submit"]')!.hasAttribute('disabled')).toBe(false);
  });
});
