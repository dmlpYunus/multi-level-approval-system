import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { providePrimeNG } from 'primeng/config';
import { Subject } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { MyRequest } from '../../api/models';
import { I18n } from '../../core/i18n/i18n.service';
import { Live, LiveMessage } from '../../core/live.service';
import { MyRequestsPage } from './my-requests.page';

/** What the demo's price-change system calls its type. */
const TYPES = [{ type: 'price-change', nameTr: 'Fiyat değişikliği', nameEn: 'Price change', system: 'Online mağaza' }];

const waiting: MyRequest = {
  requestId: 'r1', type: 'price-change', title: 'Kulaklık indirimi %20',
  status: 'PENDING_APPROVAL', submittedAt: '2026-11-04T10:56:00Z', decideBy: '2026-11-04T11:11:00Z'
};
const approved: MyRequest = {
  requestId: 'r1', type: 'price-change', title: 'Kulaklık indirimi %20',
  status: 'APPROVED', submittedAt: '2026-11-04T10:56:00Z'
};
const withdrawn: MyRequest = {
  requestId: 'r2', type: 'price-change', title: 'Kulaklık indirimi %25',
  status: 'CANCELLED', submittedAt: '2026-11-03T14:20:00Z'
};
/** A type no system sends is named by its code. */
const claim: MyRequest = {
  requestId: 'r3', type: 'expense-claim', title: 'Taksi fişi', status: 'APPROVED', submittedAt: '2026-11-03T09:00:00Z'
};

const DAY = new Date('2026-11-04T09:00:00Z');

/** The day the fixtures' results are due, so their times read as today's; real timers run as they do. */
function dayClock(): void {
  vi.useFakeTimers({ toFake: ['Date'], shouldAdvanceTime: true });
  vi.setSystemTime(DAY);
}

/**
 * A clock that only the test moves, Date and timers alike: the store's debounce compares the clock with its own
 * target, so a wait is passed by advancing it, and not by a real timer that a loaded run can be late for.
 */
function ownClock(): void {
  vi.useFakeTimers({ toFake: ['Date', 'setTimeout', 'clearTimeout', 'setInterval', 'clearInterval'], now: DAY });
}

describe('MyRequestsPage', () => {
  let backend: HttpTestingController;
  let live: Subject<LiveMessage>;

  beforeEach(() => {
    dayClock();
    localStorage.setItem('mlas.lang', 'tr');
    live = new Subject<LiveMessage>();
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(), providePrimeNG({ theme: 'none' }),
        { provide: Live, useValue: { changes: live.asObservable(), connected: signal(true) } }]
    });
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    backend.verify();
    TestBed.resetTestingModule();
    vi.unstubAllGlobals();
    vi.useRealTimers();
  });

  /** Answers the list of requests, and the names of their types that the page then asks for. */
  async function answer(fixture: { whenStable(): Promise<unknown>; detectChanges(): void }, requests: MyRequest[]): Promise<void> {
    backend.expectOne('/api/my-requests').flush(requests);
    await fixture.whenStable();
    for (const asked of backend.match('/api/request-types')) asked.flush(TYPES);
    await fixture.whenStable();
    await new Promise(resolve => setTimeout(resolve));
    fixture.detectChanges();
  }

  async function render(requests: MyRequest[] = [waiting, withdrawn]) {
    const fixture = TestBed.createComponent(MyRequestsPage);
    fixture.detectChanges();
    await answer(fixture, requests);
    return fixture;
  }

  /** The panel under {@code heading}. */
  function panelOf(fixture: { nativeElement: HTMLElement }, heading: string): HTMLElement {
    const panel = Array.from(fixture.nativeElement.querySelectorAll('section'))
      .find(section => section.querySelector('h2')?.textContent === heading);
    if (!panel) throw new Error(`No panel is headed "${heading}"`);
    return panel;
  }

  /** The cells of each row of the table in the panel under {@code heading}. */
  function rows(fixture: { nativeElement: HTMLElement }, heading: string): string[][] {
    return Array.from(panelOf(fixture, heading).querySelectorAll('tbody tr'))
      .map(row => Array.from(row.querySelectorAll('td')).map(cell => cell.textContent?.trim() ?? ''));
  }

  /** The parts of each item of the list in the panel under {@code heading}, which is how a phone shows it. */
  function items(fixture: { nativeElement: HTMLElement }, heading: string): string[][] {
    return Array.from(panelOf(fixture, heading).querySelectorAll('ul.rows > li'))
      .map(item => Array.from(item.children).map(part => part.textContent?.trim() ?? ''));
  }

  /**
   * The answer {@code window.matchMedia} gives: a phone's screen or a desk's. jsdom has no such function, and a page
   * that finds none takes the screen for a desk's. {@code resize} is the screen crossing the breakpoint.
   */
  function screen(phone: boolean) {
    const asked: string[] = [];
    let changed: (event: MediaQueryListEvent) => void = () => undefined;
    vi.stubGlobal('matchMedia', (query: string) => {
      asked.push(query);
      return {
        matches: phone, media: query,
        addEventListener: (_: string, listener: (event: MediaQueryListEvent) => void) => { changed = listener; },
        removeEventListener: () => undefined
      };
    });
    return { asked, resize: (matches: boolean) => changed({ matches } as MediaQueryListEvent) };
  }

  const text = (fixture: { nativeElement: HTMLElement }) => fixture.nativeElement.textContent ?? '';

  it('shows a request awaiting approval by its title, kind and status, with the time of its result', async () => {
    const fixture = await render();
    const time = TestBed.inject(I18n).time('2026-11-04T11:11:00Z');

    expect(fixture.nativeElement.querySelector('h1').textContent).toBe('Taleplerim');
    expect(time).toMatch(/^\d{2}:\d{2}$/);
    expect(rows(fixture, 'Onay aşamasındaki talepler'))
      .toEqual([['Kulaklık indirimi %20', 'Fiyat değişikliği', 'Onay aşamasında', time]]);
  });

  it('lists a settled request under the history, with its status and the day it was sent', async () => {
    const fixture = await render();
    const day = TestBed.inject(I18n).day('2026-11-03T14:20:00Z');

    expect(text(fixture)).toContain('Son 10 talep');
    expect(rows(fixture, 'Talep geçmişi'))
      .toEqual([['Kulaklık indirimi %25', 'Fiyat değişikliği', 'İptal edildi', day]]);
  });

  it('names a type in the language of the screen, from the request types, and renames it when the language changes', async () => {
    const fixture = await render();
    const i18n = TestBed.inject(I18n);

    expect(rows(fixture, 'Onay aşamasındaki talepler')[0][1]).toBe('Fiyat değişikliği');

    i18n.setLang('en');
    fixture.detectChanges();
    expect(rows(fixture, 'Requests awaiting approval')[0][1]).toBe('Price change');
    backend.expectNone('/api/request-types');
  });

  it('shows the name of a type from the first render, never the code', async () => {
    const fixture = TestBed.createComponent(MyRequestsPage);
    fixture.detectChanges();
    backend.expectOne('/api/my-requests').flush([waiting]);
    await fixture.whenStable();
    const seen: string[] = [];
    for (const asked of backend.match('/api/request-types')) {
      // the rows are not shown before the names are known
      fixture.detectChanges();
      seen.push(text(fixture));
      asked.flush(TYPES);
    }
    await fixture.whenStable();
    await new Promise(resolve => setTimeout(resolve));
    fixture.detectChanges();

    expect(seen).not.toHaveLength(0);
    expect(seen.every(shown => !shown.includes('price-change'))).toBe(true);
    expect(rows(fixture, 'Onay aşamasındaki talepler')[0][1]).toBe('Fiyat değişikliği');
  });

  it('names a request by its type when no system sends that type', async () => {
    const fixture = await render([claim]);

    expect(rows(fixture, 'Talep geçmişi')[0].slice(0, 3)).toEqual(['Taksi fişi', 'expense-claim', 'Onaylandı']);
  });

  it('shows no level and no approval counts, and has no buttons', async () => {
    const fixture = await render();

    expect(fixture.nativeElement.querySelector('g-level-badge')).toBeNull();
    expect(text(fixture)).not.toMatch(/\d+ \/ \d+/);
    expect(text(fixture)).not.toMatch(/Seviye|onay,|ret\b|Gerekçe|onaycı/i);
    expect(fixture.nativeElement.querySelector('button')).toBeNull();
  });

  it('marks no request as reduced or as one that has no eligible approver, on a desk or a phone, whatever the answer carries', async () => {
    // the requester's list never carries the two flags; were it to, they would still show nowhere
    const flagged = [waiting, approved].map(r => ({ ...r, quorumReduced: true, adminOnly: true }) as MyRequest);
    for (const phone of [false, true]) {
      screen(phone);
      const fixture = await render(flagged);

      expect(fixture.nativeElement.querySelector('.g-flag')).toBeNull();
      expect(text(fixture)).not.toMatch(/düşürüldü|yetkili onaycı yok|yönetici/i);
      fixture.destroy();
    }
  });

  it('says nothing has settled when every request still awaits approval', async () => {
    const fixture = await render([waiting]);

    expect(text(fixture)).toContain('Sonuçlanan talebiniz yok.');
    expect(text(fixture)).not.toContain('Onay aşamasında talebiniz yok.');
  });

  it('says nothing awaits approval when every request has settled', async () => {
    const fixture = await render([withdrawn, claim]);

    expect(text(fixture)).toContain('Onay aşamasında talebiniz yok.');
    expect(text(fixture)).not.toContain('Sonuçlanan talebiniz yok.');
  });

  it('says neither before the requests have loaded', async () => {
    const fixture = TestBed.createComponent(MyRequestsPage);
    fixture.detectChanges();

    expect(text(fixture)).not.toContain('talebiniz yok.');
    expect(text(fixture)).not.toContain('Sonuçlanan');

    await answer(fixture, []);
    expect(text(fixture)).toContain('Onay aşamasında talebiniz yok.');
    expect(text(fixture)).toContain('Sonuçlanan talebiniz yok.');
  });

  it('speaks English when the interface does', async () => {
    localStorage.setItem('mlas.lang', 'en');
    const fixture = await render([]);

    expect(fixture.nativeElement.querySelector('h1').textContent).toBe('My requests');
    expect(Array.from(fixture.nativeElement.querySelectorAll('h2')).map(h => (h as HTMLElement).textContent))
      .toEqual(['Requests awaiting approval', 'Request history']);
    expect(text(fixture)).toContain('Last 10 requests');
    expect(text(fixture)).toContain('You have no requests awaiting approval.');
    expect(text(fixture)).toContain('None of your requests has been settled.');
  });

  it('reloads the requests when one of them opens or closes, and only then', async () => {
    const fixture = await render([waiting]);
    ownClock();

    live.next({ kind: 'order', orderId: 'o1' });
    live.next({ kind: 'request', requestId: 'r1', change: 'DECIDED' });
    await vi.advanceTimersByTimeAsync(200);
    backend.expectNone('/api/my-requests');

    live.next({ kind: 'mine' });
    await vi.advanceTimersByTimeAsync(200);
    dayClock();
    await answer(fixture, [approved]);

    expect(rows(fixture, 'Onay aşamasındaki talepler')).toEqual([]);
    expect(rows(fixture, 'Talep geçmişi').map(row => row.slice(0, 3)))
      .toEqual([['Kulaklık indirimi %20', 'Fiyat değişikliği', 'Onaylandı']]);
  });

  it('says when the requests cannot be loaded, not that there are none, and loads them again on request', async () => {
    const fixture = TestBed.createComponent(MyRequestsPage);
    fixture.detectChanges();
    backend.expectOne('/api/my-requests').flush(null, { status: 500, statusText: 'Internal Server Error' });
    await fixture.whenStable();
    fixture.detectChanges();

    expect(text(fixture)).toContain('Bilgiler alınamadı.');
    expect(text(fixture)).not.toContain('talebiniz yok.');
    expect(text(fixture)).not.toContain('Sonuçlanan');
    (fixture.nativeElement.querySelector('button') as HTMLButtonElement).click();
    await answer(fixture, [waiting]);

    expect(text(fixture)).not.toContain('Bilgiler alınamadı.');
    expect(rows(fixture, 'Onay aşamasındaki talepler')).toHaveLength(1);
  });

  describe('on a phone', () => {
    it('lists the requests with the same facts, and no table', async () => {
      const display = screen(true);
      const fixture = await render([waiting, withdrawn, claim]);
      const i18n = TestBed.inject(I18n);

      // the trader's screens change layout at the same width
      expect(display.asked).toEqual(['(max-width: 720px)']);
      expect(fixture.nativeElement.querySelector('table')).toBeNull();
      expect(items(fixture, 'Onay aşamasındaki talepler')).toEqual([
        ['Kulaklık indirimi %20', 'Onay aşamasında', 'Fiyat değişikliği', `Tahmini sonuç ${i18n.time('2026-11-04T11:11:00Z')}`]
      ]);
      expect(items(fixture, 'Talep geçmişi')).toEqual([
        ['Kulaklık indirimi %25', 'İptal edildi', 'Fiyat değişikliği', i18n.day('2026-11-03T14:20:00Z')],
        ['Taksi fişi', 'Onaylandı', 'expense-claim', i18n.day('2026-11-03T09:00:00Z')]
      ]);
    });

    it('names no estimate for a request that has no time', async () => {
      screen(true);
      const fixture = await render([{ ...waiting, decideBy: undefined }]);

      expect(items(fixture, 'Onay aşamasındaki talepler'))
        .toEqual([['Kulaklık indirimi %20', 'Onay aşamasında', 'Fiyat değişikliği']]);
    });

    it('shows no level, no approval counts and no buttons', async () => {
      screen(true);
      const fixture = await render();

      expect(fixture.nativeElement.querySelector('g-level-badge')).toBeNull();
      expect(text(fixture)).not.toMatch(/\d+ \/ \d+/);
      expect(text(fixture)).not.toMatch(/Seviye|onay,|ret\b|Gerekçe|onaycı/i);
      expect(fixture.nativeElement.querySelector('button')).toBeNull();
    });

    it('says what is missing as a desk does', async () => {
      screen(true);
      const fixture = await render([]);

      expect(fixture.nativeElement.querySelector('ul.rows')).toBeNull();
      expect(text(fixture)).toContain('Onay aşamasında talebiniz yok.');
      expect(text(fixture)).toContain('Sonuçlanan talebiniz yok.');
    });

    it('follows the screen between a phone and a desk', async () => {
      const display = screen(false);
      const fixture = await render();
      expect(fixture.nativeElement.querySelector('ul.rows')).toBeNull();
      expect(fixture.nativeElement.querySelectorAll('table')).toHaveLength(2);

      display.resize(true);
      fixture.detectChanges();
      expect(fixture.nativeElement.querySelector('table')).toBeNull();
      expect(fixture.nativeElement.querySelectorAll('ul.rows')).toHaveLength(2);

      display.resize(false);
      fixture.detectChanges();
      expect(fixture.nativeElement.querySelector('ul.rows')).toBeNull();
      expect(fixture.nativeElement.querySelectorAll('table')).toHaveLength(2);
    });
  });

  it('shows the name of a type as an admin has just changed it, with no reload', async () => {
    const fixture = await render([waiting]);
    expect(fixture.nativeElement.textContent).toContain('Fiyat değişikliği');
    ownClock();

    live.next({ kind: 'types' });
    await vi.advanceTimersByTimeAsync(200);
    dayClock();
    backend.expectOne('/api/request-types').flush([{ ...TYPES[0], nameTr: 'Fiyat güncellemesi' }]);
    await fixture.whenStable();
    fixture.detectChanges();

    expect(fixture.nativeElement.textContent).toContain('Fiyat güncellemesi');
    expect(fixture.nativeElement.textContent).not.toContain('Fiyat değişikliği');
  });
});
