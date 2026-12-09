import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { providePrimeNG } from 'primeng/config';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { ApprovalView, OrderView } from '../../api/models';
import { RequestTypes } from '../../core/request-types';
import { DecisionsTable } from './decisions-table';

function approval(id: string, subject: ApprovalView['subject'], title: string): ApprovalView {
  return {
    id, subject, title, details: [], level: 3, status: 'APPROVED', requesterId: 'u1',
    submittedAt: '2026-11-04T09:00:00Z', deadline: '2099-01-01T00:00:00Z', eligibleApprovers: 2, requiredApprovals: 2,
    approvals: 2, rejections: 0, quorumReduced: false, adminOnly: false, otpRequired: false, decidedByMe: true,
    eligibleApproverIds: null, votes: []
  };
}

const order: OrderView = {
  id: 'o1', traderId: 't', symbol: 'THYAO', side: 'SELL', quantity: 1000, price: 60, amount: 60000,
  status: 'APPROVED', createdAt: '2026-11-04T09:00:00Z', level: 3
};
const orderApproval = approval('r1', { type: 'trade-order', id: 'o1' }, 'THYAO SELL 1000 @ 60.00');
const priceChange = approval('r2', { type: 'price-change', id: 'shop-17' }, 'Kulaklık indirimi %20');
const TYPES = [{ type: 'price-change', nameTr: 'Fiyat değişikliği', nameEn: 'Price change', system: 'Online mağaza' }];


/** The answer {@code window.matchMedia} gives: a phone's screen. jsdom has none, and a list that finds none is a desk's. */
function phoneScreen(): void {
  vi.stubGlobal('matchMedia', (query: string) => ({
    matches: true, media: query, addEventListener: () => undefined, removeEventListener: () => undefined
  }));
}

describe('DecisionsTable', () => {
  let backend: HttpTestingController;

  beforeEach(() => {
    localStorage.setItem('mlas.lang', 'tr');
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting(), providePrimeNG({ theme: 'none' })]
    });
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => { vi.unstubAllGlobals(); TestBed.resetTestingModule(); });

  /** The table, with the kinds of request its store would already have asked the server to name. */
  async function render(decided: ApprovalView[], orders: Record<string, OrderView> = { o1: order }): Promise<ComponentFixture<DecisionsTable>> {
    const loaded = TestBed.inject(RequestTypes).ensure(['price-change']);
    backend.expectOne('/api/request-types').flush(TYPES);
    await loaded;
    const fixture = TestBed.createComponent(DecisionsTable);
    fixture.componentRef.setInput('decided', decided);
    fixture.componentRef.setInput('orders', orders);
    fixture.detectChanges();
    return fixture;
  }

  const texts = (cells: ArrayLike<Element>) => Array.from(cells).map(cell => cell.textContent?.trim());
  const body = (fixture: ComponentFixture<DecisionsTable>) =>
    Array.from<HTMLTableRowElement>(fixture.nativeElement.querySelectorAll('tbody tr'));

  it('heads the columns with the kind and the request in place of the request and its amount', async () => {
    const fixture = await render([priceChange]);

    expect(texts(fixture.nativeElement.querySelectorAll('thead th')))
      .toEqual(['Tür', 'Talep', 'Kararınız', 'Sonuç', 'Saat', 'Oylar ve gerekçe']);
  });

  it('gives the result its longest chip and the time its longest day whole, in the 1210 pixels a 1280-pixel window leaves', async () => {
    const fixture = await render([priceChange]);

    const widths = Array.from<HTMLElement>(fixture.nativeElement.querySelectorAll('thead th')).map(th => Number.parseInt(th.style.width, 10));
    expect(widths.reduce((sum, width) => sum + width, 0)).toBe(1210);
    // with 12 pixels of padding on each side of a cell: Awaiting approval takes about 137, and 28 Sept 23:59 about 87
    expect(widths[3]).toBeGreaterThanOrEqual(161);
    expect(widths[4]).toBeGreaterThanOrEqual(111);
  });

  it('shows an order as its symbol, side and amount, and any other request as its title', async () => {
    const fixture = await render([orderApproval, priceChange]);

    const [first, second] = body(fixture).map(row => texts(row.querySelectorAll('td')).slice(0, 2));
    expect(first).toEqual(['Emir', 'THYAO Sat ₺60.000,00']);
    expect(second).toEqual(['Fiyat değişikliği', 'Kulaklık indirimi %20']);
  });

  it('does not borrow an order for a request that is not one, whatever its id', async () => {
    const sameId = approval('r3', { type: 'price-change', id: 'o1' }, 'Kulaklık indirimi %30');
    const inherited = approval('r4', { type: 'price-change', id: 'constructor' }, 'Kulaklık indirimi %40');
    const fixture = await render([sameId, inherited]);

    expect(body(fixture).map(row => texts(row.querySelectorAll('td'))[1])).toEqual(['Kulaklık indirimi %30', 'Kulaklık indirimi %40']);
  });

  it('shows the title of an order that could not be loaded', async () => {
    const fixture = await render([orderApproval], {});

    expect(texts(body(fixture)[0].querySelectorAll('td')).slice(0, 2)).toEqual(['Emir', 'THYAO SELL 1000 @ 60.00']);
  });

  describe('with nothing decided', () => {
    async function renderEmpty(loaded: boolean): Promise<ComponentFixture<DecisionsTable>> {
      const fixture = TestBed.createComponent(DecisionsTable);
      fixture.componentRef.setInput('decided', []);
      fixture.componentRef.setInput('loaded', loaded);
      fixture.detectChanges();
      return fixture;
    }

    it('says nothing while the list has not loaded, or after it failed to', async () => {
      expect((await renderEmpty(false)).nativeElement.querySelector('.empty')).toBeNull();
    });

    it('says nothing was decided once the list has loaded', async () => {
      expect((await renderEmpty(true)).nativeElement.querySelector('.empty')?.textContent).toContain('Bugün henüz karar vermediniz');
    });
  });
  describe('on a phone', () => {
    const items = (fixture: ComponentFixture<DecisionsTable>) => Array.from<HTMLElement>(fixture.nativeElement.querySelectorAll('ul.rows > li'));
    const flat = (el: Element) => el.textContent?.replace(/\s+/g, ' ').trim();

    it('lists what was decided as items, with the kind, the decision, the result, the time and the votes, and no table', async () => {
      phoneScreen();
      const voted: ApprovalView = {
        ...priceChange, status: 'REJECTED',
        votes: [{ approverId: 'a1', verdict: 'REJECT', reason: 'Çok yüksek', decidedAt: '2026-11-04T10:15:00Z' }]
      };
      const fixture = await render([orderApproval, voted]);

      expect(fixture.nativeElement.querySelector('table')).toBeNull();
      const [first, second] = items(fixture);
      expect(flat(first)).toContain('THYAO Sat ₺60.000,00');
      expect(flat(first)).toContain('Emir');
      expect(first.querySelector('g-status-chip')).not.toBeNull();
      expect(flat(second)).toContain('Kulaklık indirimi %20');
      expect(flat(second)).toContain('Fiyat değişikliği');
      expect(flat(second)).toContain('Çok yüksek');
      expect(flat(second)).toContain('Reddedildi');
    });

    it('says nothing was decided only once the list has loaded', async () => {
      phoneScreen();
      const fixture = TestBed.createComponent(DecisionsTable);
      fixture.componentRef.setInput('decided', []);
      fixture.detectChanges();
      expect(fixture.nativeElement.querySelector('.empty')).toBeNull();

      fixture.componentRef.setInput('loaded', true);
      fixture.detectChanges();
      expect(fixture.nativeElement.querySelector('.empty')?.textContent).toContain('Bugün henüz karar vermediniz');
    });
  });
});
