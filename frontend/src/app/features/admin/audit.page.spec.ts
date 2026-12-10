import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { providePrimeNG } from 'primeng/config';
import { Subject } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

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
const TYPES = [{ type: 'price-change', nameTr: 'Fiyat değişikliği', nameEn: 'Price change', system: 'Online mağaza' }];


/** The answer {@code window.matchMedia} gives: a phone's screen. jsdom has none, and a list that finds none is a desk's. */
function phoneScreen(): void {
  vi.stubGlobal('matchMedia', (query: string) => ({
    matches: true, media: query, addEventListener: () => undefined, removeEventListener: () => undefined
  }));
}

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

  afterEach(() => { vi.unstubAllGlobals(); TestBed.resetTestingModule(); });

  const settle = () => new Promise(resolve => setTimeout(resolve));

  /** The page, with the trail the server sends, or with the entries of {@code request} as ?request=<id> asks for them. */
  async function render(check: ChainCheck, list = entries, request: string | null = null): Promise<ComponentFixture<AuditPage>> {
    const fixture = TestBed.createComponent(AuditPage);
    if (request) fixture.componentRef.setInput('request', request);
    fixture.detectChanges();
    await settle();
    backend.expectOne('/api/audit/check').flush(check);
    // the whole trail is asked for without a request id; one request's entries by its id, which this call must carry
    backend.expectOne(r => r.url === '/api/audit' && (r.params.get('requestId') ?? null) === request).flush(list);
    await settle();
    backend.expectOne('/api/users').flush(users);
    await settle();
    if (list.some(e => e.subject.type === 'trade-order')) backend.expectOne(`/api/orders/${ORDER}`).flush(order);
    // the subject of an admin's change is a user, a system or a level: not a kind of request, so nothing is asked for its name
    if (list.some(e => e.requestId !== null && e.subject.type !== 'trade-order')) backend.expectOne('/api/request-types').flush(TYPES);
    await settle();
    fixture.detectChanges();
    backend.verify();
    return fixture;
  }

  it('gives the day of a request deadline that is not today, as the other screens do', async () => {
    const fixture = await render({ intact: true, entries: 3, lastHash: '3'.repeat(64), brokenAt: null, checkedAt: '2026-11-01T00:22:00Z' });

    expect(fixture.nativeElement.textContent).toMatch(/son tarih \d{1,2} \S+ \d{2}:\d{2}/);
  });

  it('gives the date with the time of a request deadline, even when it is today', async () => {
    const now = new Date();
    const fixture = await render({ intact: true, entries: 1, lastHash: '1'.repeat(64), brokenAt: null, checkedAt: now.toISOString() },
      [entry(1, { action: 'SUBMITTED', actorId: 't', level: 3, requiredApprovals: 2, eligibleApprovers: 3, deadline: now.toISOString() })]);
    const day = new Intl.DateTimeFormat('tr-TR', { day: 'numeric', month: 'short' }).format(now);
    const time = new Intl.DateTimeFormat('tr-TR', { hour: '2-digit', minute: '2-digit' }).format(now);

    expect(fixture.nativeElement.textContent).toContain(`son tarih ${day} ${time}`);
  });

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

  /**
   * What an admin changed concerns no request: its requestId is null, its subject says what was changed (a user, a
   * system or a level) and its title names it. The mapping of what each change says, field by field, has its own spec
   * (audit-changes.spec.ts); these are what the page does with it.
   */
  describe('changes an admin made', () => {
    const adminChange = (seq: number, fields: Partial<AuditEntryView>) => entry(seq, {
      requestId: null, subject: { type: 'level', id: '3' }, actorId: 'a', title: 'Medium', changes: [], ...fields
    });
    const quorumChange = [{ field: 'quorum', before: 'COUNT 2', after: 'COUNT 3' }];
    const said = (node: Element | null) => node?.textContent?.replace(/\s+/g, ' ').trim();

    it('shows a changed rule: what happened, who did it, which level, and the values before and after, in the words of the screen', async () => {
      const fixture = await render(intact, [adminChange(2, {
        action: 'RULE_CHANGED',
        changes: [...quorumChange, { field: 'timeoutSeconds', before: '900', after: '1200' }]
      })]);

      const [row] = rowsOf(fixture);
      expect(said(row[2])).toBe('Kural değiştirildi');
      expect(said(row[3])).toBe('Admin');
      expect(said(row[4])).toBe('Seviye 3');
      expect(said(row[5])).toBe('Kural: 2 onay → 3 onay; Süre: 15 dk → 20 dk');
    });

    it('shows an account event as an admin change: the person themselves as the actor, or the system when the server acted', async () => {
      const fixture = await render(intact, [
        adminChange(3, { action: 'ADMIN_CREATED', actorId: null, subject: { type: 'user', id: 'u-ada' }, title: 'Ada Admin' }),
        adminChange(2, { action: 'CODE_LOCKED', actorId: 't', subject: { type: 'user', id: 't' }, title: 'Deniz Yılmaz' })
      ]);

      const rows = rowsOf(fixture);
      expect(rows.map(row => said(row[2]))).toEqual(['Yönetici oluşturuldu', 'Kod girişi kilitlendi']);
      expect(rows.map(row => said(row[3]))).toEqual(['Sistem', 'Deniz Yılmaz']);
      expect(rows.map(row => said(row[4]))).toEqual(['Kullanıcı: Ada Admin', 'Kullanıcı: Deniz Yılmaz']);
      expect(rows.map(row => said(row[5]))).toEqual(['', '']);
    });

    it('names what was changed in the request column: a user, a system, or a level by its number and not by its recorded name', async () => {
      const fixture = await render(intact, [
        adminChange(4, { action: 'USER_CLOSED', subject: { type: 'user', id: 'u-ayse' }, title: 'Ayşe Şahin' }),
        adminChange(3, { action: 'SYSTEM_CHANGED', subject: { type: 'system', id: 's-shop' }, title: 'Online mağaza' }),
        adminChange(2, { action: 'RULE_CHANGED', subject: { type: 'level', id: '4' }, title: 'High', changes: quorumChange })
      ]);

      expect(rowsOf(fixture).map(row => said(row[4]))).toEqual(['Kullanıcı: Ayşe Şahin', 'Sistem: Online mağaza', 'Seviye 4']);
      expect(fixture.nativeElement.textContent).not.toContain('High');
    });

    it('draws what was changed beside the action: a person, a link for a system, sliders for a level, and a pencil for any other', async () => {
      const fixture = await render(intact, [
        adminChange(5, { action: 'USER_CLOSED', subject: { type: 'user', id: 'u-ayse' }, title: 'Ayşe Şahin' }),
        adminChange(4, { action: 'SYSTEM_CLOSED', subject: { type: 'system', id: 's-shop' }, title: 'Online mağaza' }),
        adminChange(3, { action: 'RULE_CHANGED', changes: quorumChange }),
        adminChange(2, { action: 'SOMETHING_NEW' as AuditEntryView['action'], subject: { type: 'toString', id: 'x' }, title: 'y' })
      ]);

      const icons = rowsOf(fixture).map(row => row[2].querySelector('i.pi')?.className.replace('pi ', '').trim());
      expect(icons).toEqual(['pi-user', 'pi-link', 'pi-sliders-h', 'pi-pencil']);
      for (const row of rowsOf(fixture)) expect(row[2].querySelector('i.pi')?.getAttribute('aria-hidden')).toBe('true');
    });

    it('is no link to a request: no button, no reference and no status chip, where a request has all three', async () => {
      const fixture = await render(intact, [adminChange(2, { action: 'RULE_CHANGED', changes: quorumChange })]);

      const [row] = rowsOf(fixture);
      expect(row[4].querySelector('button')).toBeNull();
      expect(row[4].querySelector('.ref')).toBeNull();
      expect(row[2].querySelector('g-status-chip')).toBeNull();
    });

    it('sits among the entries of requests, which are as they were: a button to the request, its reference, its chip', async () => {
      const fixture = await render(intact, [
        adminChange(3, { action: 'RULE_CHANGED', changes: quorumChange }),
        entry(2, { action: 'APPROVED', actorId: 'a' }),
        entry(1, { action: 'SUBMITTED', actorId: 't', level: 3, requiredApprovals: 2, eligibleApprovers: 3 })
      ]);

      const [rule, approved, submitted] = rowsOf(fixture);
      expect(said(rule[2])).toBe('Kural değiştirildi');
      expect(said(approved[2])).toBe('Onaylandı');
      expect(said(approved[4].querySelector('button.g-pick .ref'))).toBe('E602AA');
      expect(said(submitted[2])).toBe('Talep açıldı');
    });

    it('opens the entries of a request when its row is pressed, as it did, and never for an admin change', async () => {
      const fixture = await render(intact, [
        adminChange(2, { action: 'RULE_CHANGED', changes: quorumChange }),
        entry(1, { action: 'SUBMITTED', actorId: 't', level: 3, requiredApprovals: 2, eligibleApprovers: 3 })
      ]);
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
      const [rule, submitted] = rowsOf(fixture);

      (rule[4] as HTMLElement).click();
      expect(navigate).not.toHaveBeenCalled();
      (submitted[4].querySelector('button.g-pick') as HTMLButtonElement).click();

      expect(navigate).toHaveBeenCalledOnce();
      expect(navigate).toHaveBeenCalledWith(['/admin/audit'], { queryParams: { request: REQUEST } });
    });

    it('takes a request id that is null in each of its helpers: no reference, the whole trail, never an automatic approval', async () => {
      const fixture = await render(intact, [adminChange(2, { action: 'RULE_CHANGED', changes: quorumChange })]);
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
      const page = fixture.componentInstance as unknown as {
        ref(id: string | null): string; only(request: string | null): void; isAutomatic(e: AuditEntryView): boolean; chip(e: AuditEntryView): string;
      };
      const rule = adminChange(2, { action: 'RULE_CHANGED' });

      expect(page.ref(null)).toBe('');
      page.only(null);
      expect(navigate).toHaveBeenCalledWith(['/admin/audit'], {});
      expect(page.isAutomatic(rule)).toBe(false);
      expect(() => page.chip(rule)).not.toThrow();
    });

    it('shows the entries of one request from ?request=<id>: its reference as text and no button to itself, and a stray admin change still an admin row', async () => {
      // the server sends the entries of a request earliest first, and no admin change among them: one is put in to see that it does no harm
      const fixture = await render(intact, [
        entry(1, { action: 'SUBMITTED', actorId: 't', level: 3, requiredApprovals: 2, eligibleApprovers: 3 }),
        entry(2, { action: 'APPROVED', actorId: 'a' }),
        adminChange(3, { action: 'RULE_CHANGED', changes: quorumChange })
      ], REQUEST);

      const only: HTMLElement = fixture.nativeElement.querySelector('.only');
      expect([said(only.querySelector('span')), said(only.querySelector('button'))]).toEqual(['Talep E602AA kayıtları', 'Tüm kayıtlar']);
      const [rule, approved, submitted] = rowsOf(fixture);
      for (const row of [approved, submitted]) {
        expect(said(row[4].querySelector('.ref'))).toBe('E602AA');
        expect(row[4].querySelector('button.g-pick')).toBeNull();
      }
      expect([said(approved[2]), said(submitted[2])]).toEqual(['Onaylandı', 'Talep açıldı']);
      expect([said(rule[2]), said(rule[4]), said(rule[5])]).toEqual(['Kural değiştirildi', 'Seviye 3', 'Kural: 2 onay → 3 onay']);
    });

    it('shows a user that was added as the values it began with, and leaves the arrow to what was replaced', async () => {
      const fixture = await render(intact, [adminChange(2, {
        action: 'USER_ADDED', subject: { type: 'user', id: 'u-ayse' }, title: 'Ayşe Şahin',
        changes: [
          { field: 'displayName', before: null, after: 'Ayşe Şahin' }, { field: 'username', before: null, after: 'ayse.sahin' },
          { field: 'email', before: null, after: 'ayse.sahin@sirket.com' }, { field: 'phoneNumber', before: null, after: '+905551234567' },
          { field: 'role', before: null, after: 'APPROVER' }, { field: 'approvalLevel', before: null, after: '3' }
        ]
      })]);

      const [row] = rowsOf(fixture);
      expect(said(row[2])).toBe('Kullanıcı eklendi');
      expect(said(row[5])).toBe('Ad: Ayşe Şahin; Kullanıcı adı: ayse.sahin; E-posta: ayse.sahin@sirket.com; Telefon: +905551234567; Rol: Onaycı; Seviye: 3');
    });

    it('has no details for a change that has no values: a key renewed, a user closed', async () => {
      const fixture = await render(intact, [
        adminChange(3, { action: 'SYSTEM_KEY_RENEWED', subject: { type: 'system', id: 's-shop' }, title: 'Online mağaza', changes: [] }),
        adminChange(2, { action: 'USER_CLOSED', subject: { type: 'user', id: 'u-ayse' }, title: 'Ayşe Şahin', changes: [] })
      ]);

      expect(rowsOf(fixture).map(row => [said(row[2]), said(row[5])])).toEqual([['Anahtar yenilendi', ''], ['Kullanıcı kapatıldı', '']]);
    });

    it('wraps a long value in its cell instead of cutting it off', async () => {
      const url = 'https://magaza.sirket.com/hooks/approval-outcomes/very-long-path-without-any-break';
      const fixture = await render(intact, [adminChange(2, {
        action: 'SYSTEM_CHANGED', subject: { type: 'system', id: 's-shop' }, title: 'Online mağaza',
        changes: [{ field: 'webhookUrl', before: null, after: url }]
      })]);

      const changes: HTMLElement = rowsOf(fixture)[0][5].querySelector('.changes')!;
      expect(changes.textContent).toBe(`Webhook: – → ${url}`);
      expect(getComputedStyle(changes).overflowWrap).toBe('anywhere');
    });

    it('speaks English on an English screen: the action, what was changed, the labels and the values', async () => {
      localStorage.setItem('mlas.lang', 'en');
      const fixture = await render(intact, [
        adminChange(3, { action: 'RULE_CHANGED', changes: [...quorumChange, { field: 'smsEnabled', before: 'false', after: 'true' }] }),
        adminChange(2, { action: 'USER_REOPENED', subject: { type: 'user', id: 'u-ayse' }, title: 'Ayşe Şahin', changes: [] })
      ]);

      const [rule, reopened] = rowsOf(fixture);
      expect(said(rule[2])).toBe('Rule changed');
      expect(said(rule[4])).toBe('Level 3');
      expect(said(rule[5])).toBe('Rule: 2 approvals → 3 approvals; SMS: No → Yes');
      expect(said(reopened[2])).toBe('User reopened');
      expect(said(reopened[4])).toBe('User: Ayşe Şahin');
    });

    it('shows what it has no words for as it was recorded, and does not break on it: an action, a kind of subject, a field', async () => {
      const fixture = await render(intact, [adminChange(2, {
        action: 'SOMETHING_NEW' as AuditEntryView['action'], subject: { type: 'galaxy', id: 'g1' }, title: 'Andromeda',
        changes: [{ field: 'brightness', before: '3', after: '4' }]
      })]);

      const [row] = rowsOf(fixture);
      expect(said(row[2])).toBe('SOMETHING_NEW');
      expect(said(row[4])).toBe('galaxy: Andromeda');
      expect(said(row[5])).toBe('brightness: 3 → 4');
    });
  });
  describe('on a phone', () => {
    const items = (fixture: ComponentFixture<AuditPage>) => Array.from<HTMLElement>(fixture.nativeElement.querySelectorAll('ul.rows > li'));
    const flat = (el: Element) => el.textContent?.replace(/\s+/g, ' ').trim();

    it('lists the steps as items, with the time, who, what was done and to what, and no table to scroll', async () => {
      phoneScreen();
      const fixture = await render(intact);

      expect(fixture.nativeElement.querySelector('table')).toBeNull();
      expect(fixture.nativeElement.querySelector('.g-scroll')).toBeNull();
      const [bypassed, rejected, opened] = items(fixture);
      expect(flat(bypassed)).toContain('Bypass');
      expect(flat(bypassed)).toContain('Kişi Admin');
      expect(flat(rejected)).toContain('Ret verdi');
      expect(flat(rejected)).toContain('Kişi Mert Kaya');
      expect(flat(rejected)).toContain('GARAN Al');
      expect(rejected.querySelector('q')?.textContent).toBe('Aynı gün benzer emirler var');
      expect(flat(opened)).toContain('Talep açıldı');
      expect(flat(opened)).toContain('Seviye 3 (Orta), 2 / 3 yetkili onaycı');
    });

    it('numbers each item as the table does, and names a step of the system without a person', async () => {
      phoneScreen();
      const fixture = await render(intact, [entry(2, { action: 'APPROVED' }), entry(1, { actorId: 't' })]);

      const [system, person] = items(fixture);
      expect(flat(system)).toContain('No 2');
      expect(flat(system)).toContain('Sistem');
      expect(flat(system)).not.toContain('Kişi');
      expect(flat(person)).toContain('No 1');
      expect(flat(person)).toContain('Kişi Deniz Yılmaz');
    });

    it('shows what an admin changed with its target and its values, and no link to a request', async () => {
      phoneScreen();
      const fixture = await render(intact, [entry(2, {
        action: 'RULE_CHANGED', requestId: null, actorId: 'a', subject: { type: 'level', id: '3' }, title: 'Seviye 3',
        changes: [{ field: 'quorum', before: 'COUNT 2', after: 'COUNT 3' }]
      })]);

      const [row] = items(fixture);
      expect(flat(row)).toContain('Kural değiştirildi');
      expect(flat(row)).toContain('Seviye 3');
      expect(flat(row)).toContain('2 onay → 3 onay');
      expect(row.querySelector('button')).toBeNull();
    });

    it('narrows the trail to a request from the button of its item', async () => {
      phoneScreen();
      const fixture = await render(intact);
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

      (items(fixture)[0].querySelector('button') as HTMLButtonElement).click();

      expect(navigate).toHaveBeenCalledWith(['/admin/audit'], { queryParams: { request: REQUEST } });
    });

    it('marks the entry where the chain breaks', async () => {
      phoneScreen();
      const fixture = await render({ ...intact, intact: false, brokenAt: 2 });

      expect(items(fixture).map(li => li.classList.contains('is-broken'))).toEqual([false, true, false]);
    });
  });
});
