import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { providePrimeNG } from 'primeng/config';
import { Subject } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { AuditEntryView, ChainCheck, OrderView, UserSummary } from '../../api/models';
import { Live, LiveMessage } from '../../core/live.service';
import { AuditPage } from './audit.page';

const REQUEST = 'e602aa4b-a9f1-42cb-ad8e-c1bfda84fb0b';
const ORDER = '4fc0fc55-6c80-4222-9b62-82dbe4a11988';

function entry(seq: number, fields: Partial<AuditEntryView>): AuditEntryView {
  return {
    seq, occurredAt: '2026-11-01T00:21:3' + seq + 'Z', recordedAt: '2026-11-01T00:21:3' + seq + 'Z', action: 'SUBMITTED',
    requestId: REQUEST, subject: { type: 'trade-order', id: ORDER }, actorId: null, level: null, requiredApprovals: null,
    eligibleApprovers: null, deadline: null, verdict: null, reason: null, bypass: false, title: 'GARAN BUY 1000 @ 120.00', details: null, changes: null,
    previousHash: String(seq - 1).repeat(64).slice(0, 64), hash: String(seq).repeat(64).slice(0, 64), ...fields
  };
}

const entries: AuditEntryView[] = [
  entry(3, { action: 'APPROVED', actorId: 'a', bypass: true, reason: 'Seviye 5 onaycısı izinde' }),
  entry(2, { action: 'DECIDED', actorId: 'p', verdict: 'REJECT', reason: 'Aynı gün benzer emirler var' }),
  entry(1, { action: 'SUBMITTED', actorId: 't', level: 3, requiredApprovals: 2, eligibleApprovers: 3, deadline: '2026-11-01T00:51:31Z' })
];
const users: UserSummary[] = [
  { id: 't', username: 'trader', displayName: 'Deniz Yılmaz', role: 'TRADER', approvalLevel: null, memberSince: '2024-03-04T09:00:00Z' },
  { id: 'p', username: 'approver4', displayName: 'Mert Kaya', role: 'APPROVER', approvalLevel: 4, memberSince: '2024-03-04T09:00:00Z' },
  { id: 'a', username: 'admin', displayName: 'Admin', role: 'ADMIN', approvalLevel: null, memberSince: '2024-03-04T09:00:00Z' }
] as UserSummary[];
const order: OrderView = {
  id: ORDER, traderId: 't', symbol: 'GARAN', side: 'BUY', quantity: 1000, price: 120, amount: 120000,
  status: 'APPROVED', createdAt: '2026-11-01T00:21:31Z', closedAt: '2026-11-01T00:21:33Z'
};
const PRICE_CHANGE = 'a1b2c3d4-0000-4000-8000-000000000042';
const TYPES = [{ type: 'price-change', name: 'Fiyat değişikliği', system: 'Online mağaza' }];

describe('AuditPage', () => {
  let backend: HttpTestingController;

  beforeEach(() => {
    localStorage.setItem('mlas.lang', 'tr');
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting(), providePrimeNG({ theme: 'none' }),
        { provide: Live, useValue: { changes: new Subject<LiveMessage>().asObservable(), connected: signal(true) } }]
    });
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => TestBed.resetTestingModule());

  const settle = () => new Promise(resolve => setTimeout(resolve));

  async function render(check: ChainCheck, list = entries): Promise<ComponentFixture<AuditPage>> {
    const fixture = TestBed.createComponent(AuditPage);
    fixture.detectChanges();
    await settle();
    backend.expectOne('/api/audit/check').flush(check);
    backend.expectOne(r => r.url === '/api/audit' && !r.params.has('requestId')).flush(list);
    await settle();
    backend.expectOne('/api/users').flush(users);
    await settle();
    if (list.some(e => e.subject.type === 'trade-order')) backend.expectOne(`/api/orders/${ORDER}`).flush(order);
    if (list.some(e => e.subject.type !== 'trade-order')) backend.expectOne('/api/request-types').flush(TYPES);
    await settle();
    fixture.detectChanges();
    backend.verify();
    return fixture;
  }

  it('shows who did what, with the reasons and the bypass flagged', async () => {
    const fixture = await render({ intact: true, entries: 3, lastHash: '3'.repeat(64), brokenAt: null, checkedAt: '2026-11-01T00:22:00Z' });
    const text: string = fixture.nativeElement.textContent;

    expect(text).toContain('Doğrulandı');
    expect(text).toContain('Talep açıldı');
    expect(text).toContain('Seviye 3 (Orta), 2 / 3 yetkili onaycı');
    expect(text).toContain('Ret verdi');
    expect([...fixture.nativeElement.querySelectorAll('q')].map((q: Element) => q.textContent))
      .toEqual(['Seviye 5 onaycısı izinde', 'Aynı gün benzer emirler var']);
    expect(text).toContain('Bypass');
    expect(text).toContain('Mert Kaya');
    expect(text).toContain('GARAN Al');
    expect(text).toContain('₺120.000,00');
    expect(fixture.nativeElement.querySelector('tr.is-broken')).toBeNull();
  });

  it('marks the entry where the chain breaks', async () => {
    const fixture = await render({ intact: false, entries: 1, lastHash: '1'.repeat(64), brokenAt: 2, checkedAt: '2026-11-01T00:22:00Z' });
    const text: string = fixture.nativeElement.textContent;

    expect(text).toContain('Bozuk');
    expect(text).toContain('İlk bozuk kayıt');
    expect(text).not.toContain('Son özet değeri');
    const broken = fixture.nativeElement.querySelector('tr.is-broken') as HTMLElement;
    expect(broken.textContent).toContain('Ret verdi');
  });

  const intact: ChainCheck = { intact: true, entries: 2, lastHash: '3'.repeat(64), brokenAt: null, checkedAt: '2026-11-01T00:22:00Z' };
  const priceChange = (seq: number, fields: Partial<AuditEntryView>) => entry(seq, {
    requestId: PRICE_CHANGE, subject: { type: 'price-change', id: 'shop-17' }, title: 'Kulaklık indirimi %20', ...fields
  });
  const rowsOf = (fixture: ComponentFixture<AuditPage>) =>
    Array.from<HTMLTableRowElement>(fixture.nativeElement.querySelectorAll('tbody tr')).map(row => Array.from(row.querySelectorAll('td')));

  it('heads the columns without an amount of its own, the request carrying it', async () => {
    const fixture = await render(intact);

    const heads = Array.from<HTMLTableCellElement>(fixture.nativeElement.querySelectorAll('thead th')).map(th => th.textContent?.trim());
    expect(heads).toEqual(['No', 'Zaman', 'Olay', 'Kişi', 'Talep', 'Ayrıntı', 'Özet değeri']);
    expect(heads).not.toContain('Tutar');
  });

  it('shows a request that is not an order by its title, with its details after how it was opened', async () => {
    const fixture = await render(intact, [
      priceChange(3, { action: 'DECIDED', actorId: 'p', verdict: 'APPROVE' }),
      priceChange(2, {
        action: 'SUBMITTED', actorId: 't', level: 3, requiredApprovals: 2, eligibleApprovers: 3,
        details: [{ label: 'Ürün', value: 'Kulaklık' }, { label: 'İndirim', value: '%20' }]
      })
    ]);

    const [decided, submitted] = rowsOf(fixture);
    expect(submitted[4].textContent).toContain('A1B2C3');
    expect(submitted[4].textContent).toContain('Kulaklık indirimi %20');
    const opened = submitted[5].textContent as string;
    expect(opened).toContain('Seviye 3 (Orta), 2 / 3 yetkili onaycı');
    expect(opened).toContain('Ürün: Kulaklık; İndirim: %20');
    expect(opened.indexOf('Ürün')).toBeGreaterThan(opened.indexOf('yetkili onaycı'));
    expect(decided[4].textContent).toContain('Kulaklık indirimi %20');
    expect(decided[5].textContent).not.toContain('Ürün');
  });

  it('keeps the line break of a detail value in the row that opened the request', async () => {
    const fixture = await render(intact, [
      priceChange(2, {
        action: 'SUBMITTED', actorId: 't', level: 3, requiredApprovals: 2, eligibleApprovers: 3,
        details: [{ label: 'Not', value: 'satır 1\nsatır 2' }]
      })
    ]);

    const facts: HTMLElement = rowsOf(fixture)[0][5].querySelector('.facts')!;
    expect(facts.textContent).toBe('Not: satır 1\nsatır 2');
    // The text has its line break in any case; the eye sees it only when the style keeps it
    expect(getComputedStyle(facts).whiteSpace).toBe('pre-line');
  });

  it('shows an order as its own text, its amount once, and leaves its details out', async () => {
    const fixture = await render(intact, [
      entry(2, {
        action: 'SUBMITTED', actorId: 't', level: 3, requiredApprovals: 2, eligibleApprovers: 3,
        details: [{ label: 'Adet', value: '1000' }]
      })
    ]);

    const [row] = rowsOf(fixture);
    const [request, detail] = [row[4], row[5]];
    expect(request.textContent).toContain('GARAN Al ₺120.000,00');
    expect(row.map(cell => cell.textContent).join(' ').match(/₺120\.000,00/g)).toHaveLength(1);
    expect(detail.textContent).toContain('Seviye 3 (Orta), 2 / 3 yetkili onaycı');
    expect(detail.textContent).not.toContain('Adet');
  });
});
