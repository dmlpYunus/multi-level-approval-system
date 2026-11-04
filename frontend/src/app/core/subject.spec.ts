import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { OrderView } from '../api/models';
import { I18n } from './i18n/i18n.service';
import { requestText } from './subject';

const order: OrderView = {
  id: 'o1', traderId: 't', symbol: 'THYAO', side: 'BUY', quantity: 1000, price: 60, amount: 60000,
  status: 'PENDING_APPROVAL', createdAt: '2026-11-04T09:00:00Z', level: 3
};
const orderRequest = { subject: { type: 'trade-order' }, title: 'THYAO BUY 1000 @ 60.00' };
const priceChange = { subject: { type: 'price-change' }, title: 'Kulaklık indirimi %20' };

describe('requestText', () => {
  let i18n: I18n;

  beforeEach(() => {
    localStorage.setItem('mlas.lang', 'tr');
    TestBed.configureTestingModule({});
    i18n = TestBed.inject(I18n);
  });

  afterEach(() => TestBed.resetTestingModule());

  it('writes an order from its symbol, side and amount, in the interface language', () => {
    expect(requestText(i18n, orderRequest, order)).toBe('THYAO Al ₺60.000,00');
    expect(requestText(i18n, orderRequest, { ...order, side: 'SELL', amount: 1250.5 })).toBe('THYAO Sat ₺1.250,50');

    i18n.setLang('en');

    expect(requestText(i18n, orderRequest, order)).toBe('THYAO Buy ₺60,000.00');
  });

  it('is the title of an order whose data is missing, as it is of any other request', () => {
    expect(requestText(i18n, orderRequest, null)).toBe('THYAO BUY 1000 @ 60.00');
    expect(requestText(i18n, priceChange, null)).toBe('Kulaklık indirimi %20');
  });

  it('does not take a request that is not an order for one, whatever order it is given', () => {
    expect(requestText(i18n, priceChange, order)).toBe('Kulaklık indirimi %20');
  });

  it('is empty for a request recorded without a title', () => {
    expect(requestText(i18n, { subject: { type: 'trade-order' }, title: null }, null)).toBe('');
    expect(requestText(i18n, { subject: { type: 'price-change' }, title: null }, null)).toBe('');
  });
});
