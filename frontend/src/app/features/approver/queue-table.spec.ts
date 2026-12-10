import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { providePrimeNG } from 'primeng/config';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { ApprovalView, OrderView, RequesterContext, UserSummary } from '../../api/models';
import { RequestTypes } from '../../core/request-types';
import { Row } from '../../core/request-subjects';
import { QueueTable } from './queue-table';

function approval(id: string, subject: ApprovalView['subject'], title: string): ApprovalView {
  return {
    id, subject, title, details: [], level: 3, status: 'PENDING_APPROVAL', requesterId: 'u1',
    submittedAt: '2026-11-04T09:00:00Z', deadline: '2099-01-01T00:00:00Z', eligibleApprovers: 2, requiredApprovals: 2,
    approvals: 1, rejections: 0, quorumReduced: false, adminOnly: false, otpRequired: false, decidedByMe: false,
    eligibleApproverIds: null, votes: null
  };
}

const order: OrderView = {
  id: 'o1', traderId: 't', symbol: 'THYAO', side: 'BUY', quantity: 1000, price: 60, amount: 60000,
  status: 'PENDING_APPROVAL', createdAt: '2026-11-04T09:00:00Z', level: 3
};
const context = (ratio: number | null): RequesterContext =>
  ({ requester: null, recent: [], averageAmount: null, ratio, otherPending: [], signals: [] });

const orderApproval = approval('r1', { type: 'trade-order', id: 'o1' }, 'THYAO BUY 1000 @ 60.00');
const priceChange = approval('r2', { type: 'price-change', id: 'shop-17' }, 'Kulaklık indirimi %20');
const users = { u1: { id: 'u1', displayName: 'Ayşe Şahin' } as UserSummary };
const TYPES = [{ type: 'price-change', nameTr: 'Fiyat değişikliği', nameEn: 'Price change', system: 'Online mağaza' }];


/** The answer {@code window.matchMedia} gives: a phone's screen. jsdom has none, and a list that finds none is a desk's. */
function phoneScreen(): void {
  vi.stubGlobal('matchMedia', (query: string) => ({
    matches: true, media: query, addEventListener: () => undefined, removeEventListener: () => undefined
  }));
}

describe('QueueTable', () => {
  let backend: HttpTestingController;

  beforeEach(() => {
    localStorage.setItem('mlas.lang', 'tr');
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(), providePrimeNG({ theme: 'none' })]
    });
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => { vi.unstubAllGlobals(); TestBed.resetTestingModule(); });

  /** The queue, with the kinds of request its stores would already have asked the server to name. */
  async function render(rows: Row[]): Promise<ComponentFixture<QueueTable>> {
    const loaded = TestBed.inject(RequestTypes).ensure(['price-change']);
    backend.expectOne('/api/request-types').flush(TYPES);
    await loaded;
    const fixture = TestBed.createComponent(QueueTable);
    fixture.componentRef.setInput('rows', rows);
    fixture.componentRef.setInput('users', users);
    fixture.componentRef.setInput('loaded', true);
    fixture.detectChanges();
    return fixture;
  }

  const texts = (cells: ArrayLike<Element>) => Array.from(cells).map(cell => cell.textContent?.trim());
  const body = (fixture: ComponentFixture<QueueTable>) =>
    Array.from<HTMLTableRowElement>(fixture.nativeElement.querySelectorAll('tbody tr'));

  it('heads the columns with the level, the kind, the request, its requester, the approvals and the time left', async () => {
    const fixture = await render([{ approval: priceChange, order: null, context: null }]);

    expect(texts(fixture.nativeElement.querySelectorAll('thead th')))
      .toEqual(['Seviye', 'Tür', 'Talep', 'Talep sahibi', 'Onay', 'Kalan süre']);
  });

  it('shows an order as its symbol, side and amount, under the kind Emir', async () => {
    const fixture = await render([{ approval: orderApproval, order, context: context(1.1) }]);

    const [row] = body(fixture);
    expect(texts(row.querySelectorAll('td')).slice(1, 4)).toEqual(['Emir', 'THYAO Al ₺60.000,00', 'Ayşe Şahin']);
    expect(row.querySelector('button')?.textContent?.trim()).toBe('THYAO Al ₺60.000,00');
  });

  it('shows any other request as its title, under the kind its system gives it', async () => {
    const fixture = await render([{ approval: priceChange, order: null, context: null }]);

    const [row] = body(fixture);
    expect(texts(row.querySelectorAll('td')).slice(1, 3)).toEqual(['Fiyat değişikliği', 'Kulaklık indirimi %20']);
    expect(row.querySelector('button')?.textContent?.trim()).toBe('Kulaklık indirimi %20');
  });

  it('shows the title of an order that could not be loaded', async () => {
    const fixture = await render([{ approval: orderApproval, order: null, context: null }]);

    const [row] = body(fixture);
    expect(row.querySelector('button')?.textContent?.trim()).toBe('THYAO BUY 1000 @ 60.00');
    expect(texts(row.querySelectorAll('td'))[1]).toBe('Emir');
  });

  it('puts the warning about a high amount in the button of the request, before its text', async () => {
    const fixture = await render([
      { approval: orderApproval, order, context: context(2.3) },
      { approval: priceChange, order: null, context: null }
    ]);

    const [warned, plain] = body(fixture);
    const button = warned.querySelectorAll('td')[2].querySelector('button') as HTMLElement;
    const warning = button.querySelector('.g-mark') as HTMLElement;
    const text = button.querySelector('.txt') as HTMLElement;
    expect(warning.textContent).toContain('Dikkat: ortalama tutarın 2,3 katı');
    expect(warning.textContent).toContain('2,3×');
    expect(warning.compareDocumentPosition(text) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(text.textContent?.trim()).toBe('THYAO Al ₺60.000,00');
    expect(plain.querySelector('.g-mark')).toBeNull();
  });

  it('marks a request whose approvals needed were reduced in the button of its row, beside the other warnings and before its text', async () => {
    const reduced: ApprovalView = { ...orderApproval, eligibleApprovers: 3, requiredApprovals: 2, quorumReduced: true };
    const fixture = await render([
      { approval: reduced, order, context: context(2.3) },
      { approval: priceChange, order: null, context: null }
    ]);

    const [marked, plain] = body(fixture);
    const button = marked.querySelectorAll('td')[2].querySelector('button') as HTMLElement;
    const marks = Array.from(button.querySelectorAll('.g-mark'));
    expect(marks.map(m => m.textContent?.trim())).toEqual(['Dikkat: ortalama tutarın 2,3 katı2,3×', 'Onay sayısı düşürüldü']);
    expect(marks[1].querySelector('.pi-arrow-down')?.getAttribute('aria-hidden')).toBe('true');
    expect(marks[0].querySelector('.pi-arrow-down')).toBeNull();
    expect(marks[1].getAttribute('title')).toBe('Onay sayısı düşürüldü');
    expect(marks[1].querySelector('.sr-only')?.textContent).toBe('Onay sayısı düşürüldü');
    expect(marks[1].compareDocumentPosition(button.querySelector('.txt') as Element) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    expect(plain.querySelector('.g-mark')).toBeNull();
  });

  it('opens a request from the button in its row', async () => {
    const fixture = await render([{ approval: priceChange, order: null, context: null }]);
    const opened: string[] = [];
    fixture.componentInstance.selected.subscribe(id => opened.push(id));

    (body(fixture)[0].querySelector('button') as HTMLButtonElement).click();

    expect(opened).toEqual(['r2']);
  });

  it('says the queue is empty only once it has loaded', async () => {
    const fixture = await render([]);
    expect(fixture.nativeElement.querySelector('.empty')?.textContent).toContain('Onayınızı bekleyen talep yok');

    fixture.componentRef.setInput('loaded', false);
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('.empty')).toBeNull();
  });
  describe('on a phone', () => {
    const items = (fixture: ComponentFixture<QueueTable>) => Array.from<HTMLElement>(fixture.nativeElement.querySelectorAll('ul.rows > li'));
    const flat = (el: Element) => el.textContent?.replace(/\s+/g, ' ').trim();

    it('lists the requests as items, with the facts of the columns and no table', async () => {
      phoneScreen();
      const reduced: ApprovalView = { ...orderApproval, quorumReduced: true };
      const fixture = await render([{ approval: reduced, order, context: context(2.3) }, { approval: priceChange, order: null, context: null }]);

      expect(fixture.nativeElement.querySelector('table')).toBeNull();
      const [first, second] = items(fixture);
      expect(flat(first)).toContain('THYAO Al ₺60.000,00');
      expect(flat(first)).toContain('Emir');
      expect(flat(first)).toContain('Talep sahibi Ayşe Şahin');
      expect(flat(first)).toContain('1 / 2 onay, 0 ret')
      expect(flat(first)).not.toContain('Onay 1 / 2');
      expect(first.querySelector('g-level-badge')).not.toBeNull();
      expect(first.querySelector('g-countdown')).not.toBeNull();
      expect(first.querySelectorAll('.g-mark')).toHaveLength(2);
      expect(flat(second)).toContain('Kulaklık indirimi %20');
      expect(flat(second)).toContain('Fiyat değişikliği');
      expect(second.querySelector('.g-mark')).toBeNull();
    });

    it('marks the item of the request that is open as the table marks its row', async () => {
      phoneScreen();
      const fixture = await render([{ approval: orderApproval, order, context: null }, { approval: priceChange, order: null, context: null }]);
      fixture.componentRef.setInput('selectedId', 'r2');
      fixture.detectChanges();

      expect(items(fixture).map(li => li.classList.contains('is-current'))).toEqual([false, true]);
    });

    it('opens a request from the button of its item, which the item is named by', async () => {
      phoneScreen();
      const fixture = await render([{ approval: priceChange, order: null, context: null }]);
      const opened: string[] = [];
      fixture.componentInstance.selected.subscribe(id => opened.push(id));

      const button = items(fixture)[0].querySelector('button') as HTMLButtonElement;
      expect(button.textContent?.trim()).toBe('Kulaklık indirimi %20');
      button.click();

      expect(opened).toEqual(['r2']);
    });

    it('says the queue is empty only once it has loaded', async () => {
      phoneScreen();
      const fixture = await render([]);
      expect(fixture.nativeElement.querySelector('.empty')).not.toBeNull();

      fixture.componentRef.setInput('loaded', false);
      fixture.detectChanges();
      expect(fixture.nativeElement.querySelector('.empty')).toBeNull();
    });
  });
});
