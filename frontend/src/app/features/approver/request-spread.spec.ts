import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { ApprovalView, OrderView, RequesterContext, UserSummary } from '../../api/models';
import { I18n } from '../../core/i18n/i18n.service';
import { RequestTypes } from '../../core/request-types';
import { ApproverStore } from './approver.store';
import { RequestSpread } from './request-spread';

const user = (id: string, displayName: string, role: UserSummary['role']): UserSummary =>
  ({ id, username: id, displayName, role, approvalLevel: null, memberSince: '2024-03-04T09:00:00Z' });
const ayse = user('u1', 'Ayşe Şahin', 'REQUESTER');
const mehmet = user('t1', 'Mehmet Kaya', 'TRADER');
const elif = user('a1', 'Elif Demir', 'APPROVER');
const can = user('a2', 'Can Aksoy', 'APPROVER');
const users = { u1: ayse, t1: mehmet, a1: elif, a2: can };

function request(id: string, subject: ApprovalView['subject'], title: string, requesterId: string): ApprovalView {
  return {
    id, subject, title, details: [], level: 3, status: 'PENDING_APPROVAL', requesterId,
    submittedAt: '2026-11-04T09:00:00Z', deadline: '2099-01-01T00:30:00Z', eligibleApprovers: 2, requiredApprovals: 2,
    approvals: 1, rejections: 0, quorumReduced: false, adminOnly: false, otpRequired: false, decidedByMe: false,
    eligibleApproverIds: null, votes: null
  };
}

const priceChange: ApprovalView = {
  ...request('r2', { type: 'price-change', id: 'shop-17' }, 'Kulaklık indirimi %20', 'u1'),
  details: [{ label: 'Ürün', value: 'Kulaklık' }, { label: 'İndirim', value: '%20' }]
};
const orderRequest = request('r1', { type: 'trade-order', id: 'o1' }, 'ASELS BUY 2000 @ 142.30', 't1');

const order = (id: string, symbol: string, amount: number): OrderView => ({
  id, traderId: 't1', symbol, side: 'BUY', quantity: 1000, price: amount / 1000, amount,
  status: 'PENDING_APPROVAL', createdAt: '2026-11-04T09:00:00Z', level: 3
});
const context: RequesterContext = {
  requester: mehmet, recent: [], averageAmount: null, ratio: null, otherPending: [order('o2', 'GARAN', 50000)], signals: []
};
const TYPES = [{ type: 'price-change', nameTr: 'Fiyat değişikliği', nameEn: 'Price change', system: 'Online mağaza' }];

describe('RequestSpread', () => {
  let backend: HttpTestingController;

  beforeEach(() => {
    // the day the fixtures' times fall on, so they read as today's
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date('2026-11-04T09:00:00Z'));
    localStorage.setItem('mlas.lang', 'tr');
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting(), ApproverStore]
    });
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    TestBed.resetTestingModule();
    vi.useRealTimers();
  });

  /** The server has named the kinds of request, as the stores ask it to before a spread opens. */
  async function nameKinds(): Promise<void> {
    const loaded = TestBed.inject(RequestTypes).ensure(['price-change']);
    backend.expectOne('/api/request-types').flush(TYPES);
    await loaded;
  }

  function render(inputs: Record<string, unknown>): ComponentFixture<RequestSpread> {
    const fixture = TestBed.createComponent(RequestSpread);
    for (const [name, value] of Object.entries(inputs)) fixture.componentRef.setInput(name, value);
    fixture.detectChanges();
    return fixture;
  }

  const text = (el: Element | null | undefined) => el?.textContent?.trim() ?? '';
  /** The labels and values of a list of facts, in the order shown. */
  const pairs = (list: Element | undefined) =>
    Array.from(list?.querySelectorAll('dt') ?? []).map(dt => [text(dt), text(dt.nextElementSibling)]);
  const follows = (first: Element, second: Element) => !!(first.compareDocumentPosition(second) & Node.DOCUMENT_POSITION_FOLLOWING);

  describe('the requester\'s other pending orders', () => {
    it('opens the request in the queue that holds the order, found by the order and not by a request id the order carries', () => {
      const fixture = render({ approval: orderRequest, order: order('o1', 'ASELS', 284600), context, users, openable: new Map([['o2', 'r9']]) });
      const opened: string[] = [];
      fixture.componentInstance.opened.subscribe(id => opened.push(id));

      const open = fixture.nativeElement.querySelector('.other-row button') as HTMLButtonElement;
      open.click();

      expect(opened).toEqual(['r9']);
    });

    it('has no button for an order whose request is not in the queue', () => {
      const fixture = render({ approval: orderRequest, order: order('o1', 'ASELS', 284600), context, users });

      expect(fixture.nativeElement.querySelector('.other-row button')).toBeNull();
    });
  });

  describe('an order', () => {
    it('keeps its spread, with the counterfoil beside the leaf', () => {
      const fixture = TestBed.createComponent(RequestSpread);
      const host: HTMLElement = fixture.nativeElement;
      fixture.componentRef.setInput('approval', orderRequest);
      fixture.componentRef.setInput('order', order('o1', 'ASELS', 284600));
      fixture.componentRef.setInput('context', context);
      fixture.componentRef.setInput('users', users);
      fixture.detectChanges();

      const spread = host.querySelector('.spread') as HTMLElement;
      expect(spread.classList.contains('single')).toBe(false);
      // the two columns are the spread's own template; below 1180px it folds into one, as it always did
      expect(host.querySelector('.kocan g-counterfoil-strip')).not.toBeNull();
    });
  });

  describe('a request that is not an order', () => {
    it('heads its card with the title and the kind its system gives it', async () => {
      await nameKinds();
      const fixture = render({ approval: priceChange, users });

      const heading = fixture.nativeElement.querySelector('g-request-facts h2');
      expect(text(heading)).toContain('Kulaklık indirimi %20');
      expect(text(heading)).toContain('Fiyat değişikliği');
    });

    it('lists the facts every request has, with the system that sent it', async () => {
      await nameKinds();
      const fixture = render({ approval: priceChange, users });

      const time = (iso: string) => TestBed.inject(I18n).when(iso);
      const [facts] = fixture.nativeElement.querySelectorAll('g-request-facts dl');
      expect(pairs(facts)).toEqual([
        ['Talep sahibi', 'Ayşe Şahin'],
        ['Sistem', 'Online mağaza'],
        ['Gönderim', time(priceChange.submittedAt)],
        ['Onay kuralı', '2 / 2 yetkili onaycı'],
        ['Son tarih', time(priceChange.deadline)],
        ['Doğrulama', 'Gerekmez']
      ]);
    });

    it('names the code on its Doğrulama row when the request asks for one, with no word of what is planned', async () => {
      await nameKinds();
      const fixture = render({ approval: { ...priceChange, otpRequired: true }, users });

      const [facts] = fixture.nativeElement.querySelectorAll('g-request-facts dl');
      expect(pairs(facts).filter(([label]) => label === 'Doğrulama')).toEqual([['Doğrulama', 'Doğrulama kodu']]);
      expect(fixture.nativeElement.querySelector('g-request-facts').textContent).not.toContain('planlandı');
    });

    it('says it in English', async () => {
      await nameKinds();
      TestBed.inject(I18n).setLang('en');
      const asking = render({ approval: { ...priceChange, otpRequired: true }, users });
      const [asks] = asking.nativeElement.querySelectorAll('g-request-facts dl');
      const plain = render({ approval: priceChange, users });
      const [none] = plain.nativeElement.querySelectorAll('g-request-facts dl');

      expect(pairs(asks).filter(([label]) => label === 'Verification')).toEqual([['Verification', 'One-time code']]);
      expect(pairs(none).filter(([label]) => label === 'Verification')).toEqual([['Verification', 'Not required']]);
    });

    it('lists what the system sent under Ayrıntılar, in the order it sent it', async () => {
      await nameKinds();
      const fixture = render({ approval: priceChange, users });

      const [, details] = fixture.nativeElement.querySelectorAll('g-request-facts dl');
      expect(text(fixture.nativeElement.querySelector('g-request-facts h3'))).toBe('Ayrıntılar');
      expect(pairs(details)).toEqual([['Ürün', 'Kulaklık'], ['İndirim', '%20']]);
    });

    it('keeps the line break of a value the system sent', async () => {
      await nameKinds();
      const fixture = render({ approval: { ...priceChange, details: [{ label: 'Not', value: 'satır 1\nsatır 2' }] }, users });

      const [, details] = fixture.nativeElement.querySelectorAll('g-request-facts dl');
      expect(pairs(details)).toEqual([['Not', 'satır 1\nsatır 2']]);
      // The text has its line break in any case; the eye sees it only when the style keeps it
      expect(getComputedStyle(details.querySelector('dd')).whiteSpace).toBe('pre-line');
    });

    it('has no Ayrıntılar when the system sent no details', async () => {
      await nameKinds();
      const fixture = render({ approval: { ...priceChange, details: [] }, users });

      expect(fixture.nativeElement.querySelector('g-request-facts h3')).toBeNull();
      expect(fixture.nativeElement.querySelectorAll('g-request-facts dl')).toHaveLength(1);
    });

    it('leaves the system out while it is not known, and names the kind by its type', () => {
      const fixture = render({ approval: { ...priceChange, subject: { type: 'expense-claim', id: 'e-1' } }, users });

      const [facts] = fixture.nativeElement.querySelectorAll('g-request-facts dl');
      expect(pairs(facts).map(([label]) => label)).toEqual(['Talep sahibi', 'Gönderim', 'Onay kuralı', 'Son tarih', 'Doğrulama']);
      expect(text(fixture.nativeElement.querySelector('g-request-facts h2'))).toContain('expense-claim');
    });

    it('is one column: the person card on top, the details below it at a readable width', async () => {
      await nameKinds();
      const fixture = TestBed.createComponent(RequestSpread);
      const host: HTMLElement = fixture.nativeElement;
      fixture.componentRef.setInput('approval', priceChange);
      fixture.componentRef.setInput('users', users);
      fixture.detectChanges();

      const spread = host.querySelector('.spread') as HTMLElement;
      const stub = host.querySelector('.kocan') as HTMLElement, leaf = host.querySelector('.leaf') as HTMLElement;
      expect(spread.classList.contains('single')).toBe(true);
      expect(follows(stub, leaf)).toBe(true);
      // the leaf is no longer the fixed 340px column: it takes the width of the desk up to a readable line
      expect(getComputedStyle(spread).gridTemplateColumns).not.toContain('340px');
      const measure = getComputedStyle(spread).getPropertyValue('--g-measure').trim();
      expect(measure).toMatch(/^\d+px$/);
      // the line is as wide as the measure the spread sets, and follows it when the measure changes
      const line = leaf.querySelector('.leaf-in') as HTMLElement;
      expect(getComputedStyle(line).maxWidth).toBe(measure);
      spread.style.setProperty('--g-measure', '612px');
      expect(getComputedStyle(line).maxWidth).toBe('612px');
      expect(leaf.querySelector('.leaf-in .counts')).not.toBeNull();
    });

    it('keeps what an admin projects into the leaf inside the one column with the facts', async () => {
      await nameKinds();
      @Component({ imports: [RequestSpread], template: '<g-request-spread [approval]="a" [users]="u" [admin]="true"><button class="projected">Reject</button></g-request-spread>' })
      class Host { a = priceChange; u = users; }
      const fixture = TestBed.createComponent(Host);
      fixture.detectChanges();

      const inner = fixture.nativeElement.querySelector('.leaf .leaf-in') as HTMLElement;
      expect(inner.querySelector('g-request-facts')).not.toBeNull();
      expect(inner.querySelector('.projected')).not.toBeNull();
    });

    it('stands its requester above the card, without a counterfoil, signals or a profile to open', async () => {
      await nameKinds();
      const fixture = render({ approval: priceChange, users });

      const el: HTMLElement = fixture.nativeElement;
      const stub = el.querySelector('.kocan')!;
      expect(Array.from(stub.querySelectorAll('*')).map(e => e.tagName.toLowerCase()).filter(tag => tag.startsWith('g-')))
        .toEqual(['g-person-card']);
      const card = stub.querySelector('g-person-card')!;
      expect(text(card)).toContain('Ayşe Şahin');
      expect(text(card)).toContain('Talep sahibi, Üyelik');
      expect(card.querySelector('button')).toBeNull();
      expect(el.querySelector('g-counterfoil-strip')).toBeNull();
      expect(el.querySelector('g-signals')).toBeNull();
      expect(el.querySelector('g-person-profile')).toBeNull();
      expect(el.textContent).not.toContain('Yükleniyor');
    });

    it('names its requester once on a desk: the heading of the stub is for assistive technology and is not shown', async () => {
      await nameKinds();
      const fixture = render({ approval: priceChange, users });

      const stub = fixture.nativeElement.querySelector('.kocan');
      const heading = stub.querySelector('h2');
      expect(text(heading)).toBe('Talep sahibi');
      expect(heading.classList.contains('sr-only')).toBe(true);
      expect(stub.getAttribute('aria-labelledby')).toBe(heading.id);
    });

    it('puts the counts and then the decision panel on the leaf, after the card', async () => {
      await nameKinds();
      const fixture = render({ approval: priceChange, users });

      const leaf = fixture.nativeElement.querySelector('.leaf');
      const facts = leaf.querySelector('g-request-facts'), counts = leaf.querySelector('.counts');
      expect(facts).not.toBeNull();
      expect(text(counts)).toBe('1 / 2 onay, 0 ret');
      expect(follows(facts, counts)).toBe(true);
      expect(follows(counts, leaf.querySelector('g-decision-panel'))).toBe(true);
    });

    it('shows an admin the eligible approvers with their votes, and the actions the admin projects', async () => {
      await nameKinds();
      const voted: ApprovalView = {
        ...priceChange, eligibleApproverIds: ['a1', 'a2'],
        votes: [{ approverId: 'a1', verdict: 'APPROVE', reason: null, decidedAt: '2026-11-04T09:10:00Z' }]
      };
      const fixture = render({ approval: voted, users, admin: true });

      const el: HTMLElement = fixture.nativeElement;
      expect(el.querySelector('g-request-facts')).not.toBeNull();
      expect(el.querySelector('g-decision-panel')).toBeNull();
      expect(Array.from(el.querySelectorAll('.votes li')).map(li => text(li).replace(/\s+/g, ' ')))
        .toEqual([`Elif Demir: onayladı ${TestBed.inject(I18n).when('2026-11-04T09:10:00Z')}`, 'Can Aksoy: bekleniyor']);
    });

    it('gives the day of a vote that is not from today, as a closed request keeps its votes for days', async () => {
      await nameKinds();
      vi.setSystemTime(new Date('2026-11-07T09:00:00Z'));
      const voted: ApprovalView = {
        ...priceChange, eligibleApproverIds: ['a1'],
        votes: [{ approverId: 'a1', verdict: 'APPROVE', reason: null, decidedAt: '2026-11-04T09:10:00Z' }]
      };

      const el: HTMLElement = render({ approval: voted, users, admin: true }).nativeElement;

      expect(text(el.querySelector('.votes li')).replace(/\s+/g, ' ')).toMatch(/^Elif Demir: onayladı \d{1,2} \S+ \d{2}:\d{2}$/);
    });

    it('makes the title the heading of the card on a desk and of the screen on a phone', async () => {
      await nameKinds();
      const headingOf = (inputs: Record<string, unknown>) => {
        const heading = render(inputs).nativeElement.querySelector('g-request-facts h2');
        expect(heading).not.toBeNull();
        return heading as HTMLElement;
      };

      const desk = headingOf({ approval: priceChange, users });
      expect(desk.getAttribute('aria-level')).toBe('2');
      expect(desk.getAttribute('role')).toBeNull();

      const phone = headingOf({ approval: priceChange, users, phone: true });
      expect(phone.getAttribute('aria-level')).toBe('1');
      expect(phone.getAttribute('role')).toBe('heading');
    });

    it('puts the leaf, the requester and the dock with the decision in that order on a phone', async () => {
      await nameKinds();
      const fixture = render({ approval: priceChange, users, phone: true });

      const el: HTMLElement = fixture.nativeElement;
      const leaf = el.querySelector('.leaf')!, card = el.querySelector('g-person-card')!, dock = el.querySelector('.dock')!;
      expect(leaf.querySelector('g-request-facts')).not.toBeNull();
      expect(follows(leaf, card)).toBe(true);
      expect(leaf.contains(card)).toBe(false);
      expect(follows(card, dock)).toBe(true);
      expect(dock.querySelector('g-countdown')).not.toBeNull();
      expect(text(dock.querySelector('.dock-stat b'))).toBe('1 / 2 onay, 0 ret');
      expect(dock.querySelector('g-decision-panel')).not.toBeNull();
      expect(card.querySelector('button')).toBeNull();
      expect(el.querySelector('g-counterfoil-strip')).toBeNull();
      expect(el.querySelector('g-signals')).toBeNull();
      expect(el.textContent).not.toContain('Yükleniyor');
    });
  });

  describe('an order', () => {
    it('keeps its title and amount, its counterfoil strip and its signals, and no card for other kinds', () => {
      const fixture = render({ approval: orderRequest, order: order('o1', 'ASELS', 284600), context, users });

      const el: HTMLElement = fixture.nativeElement;
      expect(text(el.querySelector('.l-title'))).toContain('ASELS alış');
      expect(el.querySelector('g-amount-block')).not.toBeNull();
      expect(el.querySelector('g-counterfoil-strip')).not.toBeNull();
      expect(el.querySelector('g-signals')).not.toBeNull();
      expect(el.querySelector('g-request-facts')).toBeNull();
      expect(pairs(el.querySelector('.leaf dl.facts') ?? undefined).map(([label]) => label))
        .toEqual(['Talep sahibi', 'Gönderim', 'Onay kuralı', 'Son tarih', 'Doğrulama']);
      expect(el.querySelector('g-person-card button')).not.toBeNull();
    });

    it('names the code on its Doğrulama row when the request asks for one, and says Gerekmez when it does not', () => {
      const row = (otpRequired: boolean) => {
        const fixture = render({ approval: { ...orderRequest, otpRequired }, order: order('o1', 'ASELS', 284600), context, users });
        const el: HTMLElement = fixture.nativeElement;
        expect(el.textContent).not.toContain('planlandı');
        return pairs(el.querySelector('.leaf dl.facts') ?? undefined).filter(([label]) => label === 'Doğrulama');
      };

      expect(row(true)).toEqual([['Doğrulama', 'Doğrulama kodu']]);
      expect(row(false)).toEqual([['Doğrulama', 'Gerekmez']]);
    });

    it('keeps the heading of its requester in sight, as the label of the stub', () => {
      const fixture = render({ approval: orderRequest, order: order('o1', 'ASELS', 284600), context, users });

      const stub = fixture.nativeElement.querySelector('.kocan');
      const heading = stub.querySelector('h2');
      expect(text(heading)).toBe('Talep sahibi');
      expect(heading.classList.contains('sr-only')).toBe(false);
      expect(stub.getAttribute('aria-labelledby')).toBe(heading.id);
    });

    it('renders when its order could not be loaded, and opens the requester profile without error', () => {
      const fixture = render({ approval: orderRequest, order: null, context, users });

      const el: HTMLElement = fixture.nativeElement;
      expect(el.querySelector('g-counterfoil-strip')).not.toBeNull();
      (el.querySelector('g-person-card button') as HTMLButtonElement).click();

      expect(() => fixture.detectChanges()).not.toThrow();
      const profile = el.querySelector('g-person-profile');
      expect(profile).not.toBeNull();
      expect(text(profile)).toContain('GARAN Al');
    });
  });

  describe('a request whose approvals needed were reduced, or that has no eligible approver', () => {
    const reduced = { eligibleApprovers: 3, requiredApprovals: 2, quorumReduced: true };
    const noApprover = { eligibleApprovers: 0, requiredApprovals: 2, adminOnly: true, eligibleApproverIds: [], votes: [] };
    /** The value of the fact labelled {@code label}, with its spaces made single. */
    const valueOf = (el: HTMLElement, label: string) => {
      const dt = Array.from(el.querySelectorAll('dt')).find(d => text(d) === label);
      return dt?.nextElementSibling as HTMLElement | undefined;
    };
    const spoken = (el: Element | undefined) => text(el).replace(/\s+/g, ' ');

    it('marks the approval rule of a request that is not an order beside its count, and only when they were reduced', async () => {
      await nameKinds();
      const el: HTMLElement = render({ approval: { ...priceChange, ...reduced }, users }).nativeElement;

      const rule = valueOf(el, 'Onay kuralı');
      expect(spoken(rule)).toBe('2 / 3 yetkili onaycı Onay sayısı düşürüldü');
      expect(text(rule?.querySelector('.g-flag'))).toBe('Onay sayısı düşürüldü');
      expect(el.querySelectorAll('.g-flag')).toHaveLength(1);

      const plain: HTMLElement = render({ approval: priceChange, users }).nativeElement;
      expect(spoken(valueOf(plain, 'Onay kuralı'))).toBe('2 / 2 yetkili onaycı');
      expect(plain.querySelector('.g-flag')).toBeNull();
      expect(plain.textContent).not.toContain('düşürüldü');
    });

    it('marks the approval rule of an order the same way', () => {
      const el: HTMLElement = render({ approval: { ...orderRequest, ...reduced }, order: order('o1', 'ASELS', 284600), context, users }).nativeElement;

      expect(spoken(valueOf(el, 'Onay kuralı'))).toBe('2 / 3 yetkili onaycı Onay sayısı düşürüldü');
      expect(el.querySelectorAll('.g-flag')).toHaveLength(1);

      const plain: HTMLElement = render({ approval: orderRequest, order: order('o1', 'ASELS', 284600), context, users }).nativeElement;
      expect(plain.querySelector('.g-flag')).toBeNull();
    });

    it('keeps the mark on a phone and on the admin\'s leaf, and says it in English', async () => {
      await nameKinds();
      TestBed.inject(I18n).setLang('en');

      const phone: HTMLElement = render({ approval: { ...priceChange, ...reduced }, users, phone: true }).nativeElement;
      expect(spoken(valueOf(phone, 'Approval rule'))).toBe('2 of 3 eligible approvers Approvals needed reduced');

      const admin: HTMLElement = render({ approval: { ...priceChange, ...reduced, eligibleApproverIds: ['a1', 'a2', 'u9'] }, users, admin: true }).nativeElement;
      expect(spoken(valueOf(admin, 'Approval rule'))).toBe('2 of 3 eligible approvers Approvals needed reduced');
      expect(admin.querySelectorAll('.g-flag')).toHaveLength(1);
    });

    it('marks the approval rule of an order on a phone, and only when they were reduced', () => {
      const reducedOrder = render({ approval: { ...orderRequest, ...reduced }, order: order('o1', 'ASELS', 284600), context, users, phone: true }).nativeElement as HTMLElement;

      expect(spoken(valueOf(reducedOrder, 'Onay kuralı'))).toBe('2 / 3 yetkili onaycı Onay sayısı düşürüldü');
      expect(reducedOrder.querySelectorAll('.g-flag')).toHaveLength(1);

      const plain = render({ approval: orderRequest, order: order('o1', 'ASELS', 284600), context, users, phone: true }).nativeElement as HTMLElement;
      expect(plain.querySelector('.g-flag')).toBeNull();
    });

    it('shows an admin that a request has no eligible approver, as the value of its label, in place of the list of them', async () => {
      await nameKinds();
      const el: HTMLElement = render({ approval: { ...priceChange, ...noApprover }, users, admin: true }).nativeElement;

      const eligible = valueOf(el, 'Yetkili onaycılar');
      // the label says what is missing, so the value does not say it again
      expect(spoken(eligible)).toBe('Yok');
      expect(text(eligible?.querySelector('.g-flag'))).toBe('Yok');
      expect(eligible?.querySelector('.votes')).toBeNull();
      expect(el.querySelectorAll('.g-flag')).toHaveLength(1);
      // the rule keeps its count, and is not marked as reduced
      expect(spoken(valueOf(el, 'Onay kuralı'))).toBe('2 / 0 yetkili onaycı');

      TestBed.inject(I18n).setLang('en');
      const english: HTMLElement = render({ approval: { ...priceChange, ...noApprover }, users, admin: true }).nativeElement;
      expect(text(valueOf(english, 'Eligible approvers')?.querySelector('.g-flag'))).toBe('None');
    });

    it('shows the mark of no eligible approver to an admin alone, and only for such a request', async () => {
      await nameKinds();
      const approver: HTMLElement = render({ approval: { ...priceChange, ...noApprover }, users }).nativeElement;
      expect(approver.querySelector('.g-flag')).toBeNull();
      expect(approver.textContent).not.toMatch(/\bYok\b|yetkili onaycı yok/i);

      const listed: HTMLElement = render({ approval: { ...priceChange, eligibleApproverIds: ['a1', 'a2'], votes: [] }, users, admin: true }).nativeElement;
      expect(listed.querySelector('.g-flag')).toBeNull();
      expect(listed.querySelectorAll('.votes li')).toHaveLength(2);
    });
  });
});
