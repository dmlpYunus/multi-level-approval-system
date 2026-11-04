import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { providePrimeNG } from 'primeng/config';
import { Subject } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { MyRequest } from '../../api/models';
import { I18n } from '../../core/i18n/i18n.service';
import { Live, LiveMessage } from '../../core/live.service';
import { MyRequestsPage } from './my-requests.page';

const waiting: MyRequest = {
  requestId: 'r1', type: 'price-change', kind: 'Fiyat değişikliği', title: 'Kulaklık indirimi %20',
  status: 'PENDING_APPROVAL', submittedAt: '2026-11-04T10:56:00Z', decideBy: '2026-11-04T11:11:00Z'
};
const approved: MyRequest = {
  requestId: 'r1', type: 'price-change', kind: 'Fiyat değişikliği', title: 'Kulaklık indirimi %20',
  status: 'APPROVED', submittedAt: '2026-11-04T10:56:00Z'
};
const withdrawn: MyRequest = {
  requestId: 'r2', type: 'price-change', kind: 'Fiyat değişikliği', title: 'Kulaklık indirimi %25',
  status: 'CANCELLED', submittedAt: '2026-11-03T14:20:00Z'
};
/** A type no system sends has no kind. */
const claim: MyRequest = {
  requestId: 'r3', type: 'expense-claim', title: 'Taksi fişi', status: 'APPROVED', submittedAt: '2026-11-03T09:00:00Z'
};

describe('MyRequestsPage', () => {
  let backend: HttpTestingController;
  let live: Subject<LiveMessage>;

  beforeEach(() => {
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
  });

  async function render(requests: MyRequest[] = [waiting, withdrawn]) {
    const fixture = TestBed.createComponent(MyRequestsPage);
    fixture.detectChanges();
    backend.expectOne('/api/my-requests').flush(requests);
    await fixture.whenStable();
    fixture.detectChanges();
    return fixture;
  }

  /** The cells of each row of the panel under {@code heading}. */
  function rows(fixture: { nativeElement: HTMLElement }, heading: string): string[][] {
    const panel = Array.from(fixture.nativeElement.querySelectorAll('section'))
      .find(section => section.querySelector('h2')?.textContent === heading);
    if (!panel) throw new Error(`No panel is headed "${heading}"`);
    return Array.from(panel.querySelectorAll('tbody tr'))
      .map(row => Array.from(row.querySelectorAll('td')).map(cell => cell.textContent?.trim() ?? ''));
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

    backend.expectOne('/api/my-requests').flush([]);
    await fixture.whenStable();
    fixture.detectChanges();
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

    live.next({ kind: 'order', orderId: 'o1' });
    live.next({ kind: 'request', requestId: 'r1', change: 'DECIDED' });
    await new Promise(resolve => setTimeout(resolve, 200));
    backend.expectNone('/api/my-requests');

    live.next({ kind: 'mine' });
    await new Promise(resolve => setTimeout(resolve, 200));
    backend.expectOne('/api/my-requests').flush([approved]);
    await fixture.whenStable();
    fixture.detectChanges();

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
    backend.expectOne('/api/my-requests').flush([waiting]);
    await fixture.whenStable();
    fixture.detectChanges();

    expect(text(fixture)).not.toContain('Bilgiler alınamadı.');
    expect(rows(fixture, 'Onay aşamasındaki talepler')).toHaveLength(1);
  });
});
