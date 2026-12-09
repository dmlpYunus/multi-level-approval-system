import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { providePrimeNG } from 'primeng/config';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { ApprovalView, OrderView, RequesterContext, UserSummary } from '../../api/models';
import { AppConfig } from '../../core/app-config';
import { AdminPendingPage } from './admin-pending.page';
import { Live } from '../../core/live.service';
import { Body, liveStub, quiet } from '../../ui/page.testing';

function request(id: string, subject: ApprovalView['subject'], title: string): ApprovalView {
  return {
    id, subject, title, details: [], level: 3, status: 'PENDING_APPROVAL', requesterId: 'u1',
    submittedAt: '2026-11-04T09:00:00Z', deadline: '2099-01-01T00:00:00Z', eligibleApprovers: 2, requiredApprovals: 2,
    approvals: 1, rejections: 0, quorumReduced: false, adminOnly: false, otpRequired: false, decidedByMe: false,
    eligibleApproverIds: [], votes: []
  };
}

const orderRequest = request('r1', { type: 'trade-order', id: 'o1' }, 'THYAO BUY 1000 @ 60.00');
const priceChange = request('r2', { type: 'price-change', id: 'shop-17' }, 'Kulaklık indirimi %20');
const order: OrderView = {
  id: 'o1', traderId: 't', symbol: 'THYAO', side: 'BUY', quantity: 1000, price: 60, amount: 60000,
  status: 'PENDING_APPROVAL', createdAt: '2026-11-04T09:00:00Z', level: 3
};
const context: RequesterContext = { requester: null, recent: [], averageAmount: 25000, ratio: 2.4, otherPending: [], signals: [] };
const users = [{ id: 'u1', username: 'requester', displayName: 'Ayşe Şahin', role: 'REQUESTER', approvalLevel: null, memberSince: '2024-03-04T09:00:00Z' }];
const TYPES = [{ type: 'price-change', nameTr: 'Fiyat değişikliği', nameEn: 'Price change', system: 'Online mağaza' }];


/** The answer {@code window.matchMedia} gives: a phone's screen. jsdom has none, and a list that finds none is a desk's. */
function phoneScreen(): void {
  vi.stubGlobal('matchMedia', (query: string) => ({
    matches: true, media: query, addEventListener: () => undefined, removeEventListener: () => undefined
  }));
}

describe('AdminPendingPage', () => {
  let backend: HttpTestingController;

  const demo = signal<boolean | null>(null);
  let live: ReturnType<typeof liveStub>;

  beforeEach(() => {
    localStorage.setItem('mlas.lang', 'tr');
    demo.set(null);
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting(), providePrimeNG({ theme: 'none' }),
        { provide: AppConfig, useValue: { demo } }, { provide: Live, useValue: live = liveStub() }]
    });
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => { vi.unstubAllGlobals(); TestBed.resetTestingModule(); });

  const settle = () => new Promise(resolve => setTimeout(resolve));

  /** Answers the request the page's store has made to {@code url}. */
  async function answer(url: string, body: Body): Promise<void> {
    await settle();
    backend.expectOne(r => r.url === url).flush(body);
  }

  /** The page with {@code approvals} pending, the first of them the order and opened. */
  async function render(approvals: ApprovalView[] = [orderRequest, priceChange]): Promise<ComponentFixture<AdminPendingPage>> {
    const fixture = TestBed.createComponent(AdminPendingPage);
    await answer('/api/approvals', approvals);
    await answer('/api/users', users as UserSummary[]);
    await answer('/api/orders/o1', order);
    await answer('/api/orders/o1/requester-context', context);
    await answer('/api/request-types', TYPES);
    await settle();
    fixture.detectChanges();
    return fixture;
  }

  const texts = (cells: ArrayLike<Element>) => Array.from(cells).map(cell => cell.textContent?.trim());
  const rows = (fixture: ComponentFixture<AdminPendingPage>) =>
    Array.from<HTMLTableRowElement>(fixture.nativeElement.querySelector('p-table').querySelectorAll('tbody tr'));

  it('heads the columns with the level, the kind, the request, its requester, the eligible approvers, the approvals and the time left', async () => {
    const fixture = await render();

    expect(texts(fixture.nativeElement.querySelector('p-table').querySelectorAll('thead th')))
      .toEqual(['Seviye', 'Tür', 'Talep', 'Talep sahibi', 'Yetkili onaycılar ve oyları', 'Onay', 'Kalan süre']);
  });

  it('sets its columns to fit a 1280-pixel window, which leaves the table 1230 pixels, or 1213 beside a scrollbar', async () => {
    const fixture = await render();

    const widths = Array.from<HTMLElement>(fixture.nativeElement.querySelectorAll('p-table thead th'))
      .map(th => Number.parseInt(th.style.width, 10));
    expect(widths.every(Number.isFinite)).toBe(true);
    // The page has 1232 pixels there, 1230 inside the panel's borders, and 17 fewer beside a scrollbar that takes room
    // (Chrome on Windows). Wider columns scroll the last one, the time left, out of sight.
    expect(widths.reduce((sum, width) => sum + width, 0)).toBeLessThanOrEqual(1210);
  });

  it('lists an order and another kind of request side by side, each by its kind and its text', async () => {
    const fixture = await render();

    const [first, second] = rows(fixture).map(row => {
      const cells = row.querySelectorAll('td');
      return [cells[1].textContent?.trim(), cells[2].querySelector('.txt')?.textContent?.trim(), cells[3].textContent?.trim()];
    });
    expect(first).toEqual(['Emir', 'THYAO Al ₺60.000,00', 'Ayşe Şahin']);
    expect(second).toEqual(['Fiyat değişikliği', 'Kulaklık indirimi %20', 'Ayşe Şahin']);
  });

  it('warns of a high amount in the button of the order, before its text', async () => {
    const fixture = await render();

    const [warned, plain] = rows(fixture);
    const button = warned.querySelectorAll('td')[2].querySelector('button') as HTMLElement;
    expect(button.querySelector('.g-mark')?.textContent).toContain('Dikkat: ortalama tutarın 2,4 katı');
    expect(button.querySelector('.txt')?.textContent?.trim()).toBe('THYAO Al ₺60.000,00');
    expect(plain.querySelector('.g-mark')).toBeNull();
  });

  it('marks a request that has no eligible approver in its column of eligible approvers, and under the label of its leaf', async () => {
    const nobody: ApprovalView = { ...orderRequest, eligibleApprovers: 0, adminOnly: true };
    const fixture = await render([nobody, priceChange]);

    const [marked, plain] = rows(fixture).map(row => row.querySelectorAll('td')[4]);
    expect(marked.querySelector('.g-flag')?.textContent?.trim()).toBe('Yetkili onaycı yok');
    expect(plain.querySelector('.g-flag')).toBeNull();
    // the row has no label of its own and says it in full; the leaf's value stands under the label Yetkili onaycı
    expect(fixture.nativeElement.querySelector('g-request-spread .g-flag')?.textContent?.trim()).toBe('Yok');
  });

  it('marks a request whose approvals needed were reduced beside its count in its row, and on its leaf', async () => {
    const reduced: ApprovalView = { ...orderRequest, eligibleApprovers: 3, requiredApprovals: 2, quorumReduced: true };
    const fixture = await render([reduced, priceChange]);

    const [marked, plain] = rows(fixture).map(row => row.querySelectorAll('td')[5]);
    expect(marked.textContent?.replace(/\s+/g, ' ').trim()).toBe('1 / 2 onay, 0 ret Onay sayısı düşürüldü');
    expect(marked.querySelector('.g-mark .pi-arrow-down')?.getAttribute('aria-hidden')).toBe('true');
    expect(marked.querySelector('.g-mark')?.getAttribute('title')).toBe('Onay sayısı düşürüldü');
    expect(marked.querySelector('.g-mark .sr-only')?.textContent).toBe('Onay sayısı düşürüldü');
    expect(marked.querySelector('.count > .g-mark')).not.toBeNull();
    expect(plain.querySelector('.g-mark')).toBeNull();
    expect(fixture.nativeElement.querySelector('g-request-spread .g-flag')?.textContent?.trim()).toBe('Onay sayısı düşürüldü');
  });

  describe('the sample request', () => {
    const button = (fixture: ComponentFixture<AdminPendingPage>) =>
      Array.from<HTMLButtonElement>(fixture.nativeElement.querySelectorAll('header button'))
        .find(b => b.textContent?.trim() === 'Örnek talep gönder') ?? null;

    it('offers the sample button only in the demo', async () => {
      const fixture = await render();
      expect(button(fixture)).toBeNull();

      demo.set(true);
      fixture.detectChanges();
      expect(button(fixture)).not.toBeNull();
    });

    it('posts once while busy', async () => {
      demo.set(true);
      const fixture = await render();
      fixture.detectChanges();

      button(fixture)!.click();
      button(fixture)!.click();
      fixture.detectChanges();
      await settle();

      const posts = backend.match('/api/admin/sample-requests');
      expect(posts.length).toBe(1);
      expect(button(fixture)!.disabled).toBe(true);
      expect(button(fixture)!.getAttribute('aria-busy')).toBe('true');
      posts[0].flush({ system: 'Duyuru sistemi', title: 'Bakım duyurusu', requestId: 'r9' }, { status: 201, statusText: 'Created' });
      await settle();
      fixture.detectChanges();
      expect(button(fixture)!.disabled).toBe(false);
      expect(button(fixture)!.getAttribute('aria-busy')).toBe('false');
      expect(fixture.nativeElement.querySelector('.g-error')).toBeNull();
    });

    it('leaves the open request and a half-typed reason as they are, and tells a screen reader the title it sent', async () => {
      demo.set(true);
      const fixture = await render();
      const status = () => fixture.nativeElement.querySelector('[role="status"]')?.textContent?.trim();
      const reason = () => fixture.nativeElement.querySelector('g-admin-actions input.in') as HTMLInputElement;
      expect(rows(fixture)[0].classList).toContain('is-current');
      expect(status()).toBe('');
      reason().value = 'Müşteri teyidi yok';
      reason().dispatchEvent(new Event('input'));
      fixture.detectChanges();

      button(fixture)!.click();
      await settle();
      backend.expectOne('/api/admin/sample-requests').flush({ system: 'Online mağaza', title: 'Hafta sonu kampanyası', requestId: 'r9' }, { status: 201, statusText: 'Created' });
      await settle();
      fixture.detectChanges();

      // nothing is loaded again: the request reaches the list through the live stream, like any request
      backend.expectNone('/api/approvals');
      expect(rows(fixture).map(row => row.classList.contains('is-current'))).toEqual([true, false]);
      expect(reason().value).toBe('Müşteri teyidi yok');
      expect(status()).toBe('Örnek talep gönderildi: Hafta sonu kampanyası');
    });

    it('says when no sample could be sent', async () => {
      demo.set(true);
      const fixture = await render();
      fixture.detectChanges();

      button(fixture)!.click();
      await settle();
      backend.expectOne('/api/admin/sample-requests').flush({}, { status: 409, statusText: 'Conflict' });
      await settle();
      fixture.detectChanges();

      expect(fixture.nativeElement.querySelector('.g-error')?.textContent).toContain('Örnek talep gönderilemedi.');
      expect(button(fixture)!.disabled).toBe(false);
    });
  });

  it('shows the banner and not the empty sentence when the first load failed, and the sentence when it came back empty', async () => {
    const failing = TestBed.createComponent(AdminPendingPage);
    await settle();
    backend.expectOne(r => r.url === '/api/approvals').flush(null, { status: 500, statusText: 'Server Error' });
    await settle();
    failing.detectChanges();
    expect(failing.nativeElement.querySelector('.g-error')).not.toBeNull();
    expect(failing.nativeElement.textContent).not.toContain('Bekleyen talep yok.');
  });

  describe('a list as long as the server gives', () => {
    /** {@code count} pending requests that are no orders, so that the page asks for nothing else of them. */
    async function renderMany(count: number): Promise<ComponentFixture<AdminPendingPage>> {
      const fixture = TestBed.createComponent(AdminPendingPage);
      await answer('/api/approvals', Array.from({ length: count }, (_, i) => request(`r${i}`, { type: 'price-change', id: `shop-${i}` }, `İndirim ${i}`)));
      await answer('/api/users', users as UserSummary[]);
      await answer('/api/request-types', TYPES);
      await settle();
      fixture.detectChanges();
      return fixture;
    }

    const header = (fixture: ComponentFixture<AdminPendingPage>) => fixture.nativeElement.querySelector('header')?.textContent ?? '';

    it('says it shows the 200 most urgent when the server gave 200, the most it gives', async () => {
      const fixture = await renderMany(200);

      expect(header(fixture)).toContain('En acil 200 talep gösteriliyor.');
    });

    it('says it in English too', async () => {
      localStorage.setItem('mlas.lang', 'en');
      const fixture = await renderMany(200);

      expect(header(fixture)).toContain('Showing the 200 most urgent requests.');
    });

    it('follows what the server answered to the last load: a live reload that gives 199 drops it, one that gives 200 keeps it', async () => {
      const fixture = await renderMany(200);
      const requests = (count: number) => Array.from({ length: count }, (_, i) => request(`r${i}`, { type: 'price-change', id: `shop-${i}` }, `İndirim ${i}`));

      live.send({ kind: 'resync' });
      await quiet();
      backend.expectOne(r => r.url === '/api/approvals').flush(requests(200).slice(1).concat(request('r200', { type: 'price-change', id: 'shop-200' }, 'İndirim 200')));
      await settle();
      fixture.detectChanges();
      expect(header(fixture)).toContain('En acil 200 talep gösteriliyor.');

      live.send({ kind: 'resync' });
      await quiet();
      backend.expectOne(r => r.url === '/api/approvals').flush(requests(199));
      await settle();
      fixture.detectChanges();
      expect(header(fixture)).not.toContain('200');
    });

    it('says nothing of it for a shorter list, which is every pending request', async () => {
      const fixture = await renderMany(199);

      expect(header(fixture)).not.toContain('200');
    });
  });

  it('says there are no pending requests once the list has loaded empty', async () => {
    const fixture = TestBed.createComponent(AdminPendingPage);
    await answer('/api/approvals', []);
    await answer('/api/users', users as UserSummary[]);
    await settle();
    fixture.detectChanges();

    expect(fixture.nativeElement.querySelector('.empty')?.textContent).toContain('Bekleyen talep yok.');
  });
  describe('on a phone', () => {
    const items = (fixture: ComponentFixture<AdminPendingPage>) => Array.from<HTMLElement>(fixture.nativeElement.querySelectorAll('ul.rows > li'));
    const flat = (el: Element) => el.textContent?.replace(/\s+/g, ' ').trim();

    it('lists the pending requests as items, with the level, the kind, the requester, the votes and the time left, and no table', async () => {
      phoneScreen();
      const voted: ApprovalView = {
        ...priceChange, eligibleApproverIds: ['u1'], quorumReduced: true,
        votes: [{ approverId: 'u1', verdict: 'APPROVE', reason: null, decidedAt: '2026-11-04T10:15:00Z' }]
      };
      const fixture = await render([orderRequest, voted]);

      expect(fixture.nativeElement.querySelector('p-table')).toBeNull();
      expect(fixture.nativeElement.querySelector('table')).toBeNull();
      const [first, second] = items(fixture);
      expect(flat(first)).toContain('THYAO Al ₺60.000,00');
      expect(flat(first)).toContain('Emir');
      expect(flat(first)).toContain('Talep sahibi Ayşe Şahin');
      expect(flat(first)).toContain('1 / 2 onay, 0 ret')
      expect(flat(first)).not.toContain('Onay 1 / 2');
      expect(first.querySelector('g-level-badge')).not.toBeNull();
      expect(first.querySelector('g-countdown')).not.toBeNull();
      expect(first.querySelector('.g-mark')?.textContent).toContain('2,4');
      expect(flat(second)).toContain('Kulaklık indirimi %20');
      expect(second.querySelector('.vote.approve')?.textContent).toContain('Ayşe Şahin');
      expect(second.querySelector('.count .g-mark')).not.toBeNull();
    });

    it('marks the item of the request that is open as the table marks its row', async () => {
      phoneScreen();
      const fixture = await render([orderRequest, priceChange]);

      expect(items(fixture).map(li => li.classList.contains('is-current'))).toEqual([true, false]);
    });

    it('opens a request in the spread from the button of its item', async () => {
      phoneScreen();
      const fixture = await render([orderRequest, priceChange]);

      (items(fixture)[1].querySelector('button') as HTMLButtonElement).click();
      await settle();
      fixture.detectChanges();

      expect(items(fixture)[1].querySelector('button')?.getAttribute('aria-current')).toBe('true');
      expect(items(fixture)[0].querySelector('button')?.getAttribute('aria-current')).toBe('false');
    });
  });
});
