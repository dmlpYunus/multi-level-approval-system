import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { providePrimeNG } from 'primeng/config';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { Live } from '../../core/live.service';
import { Subject } from 'rxjs';
import { DecidedPage } from './decided.page';
import { Body } from '../../ui/page.testing';

describe('DecidedPage', () => {
  let backend: HttpTestingController;

  beforeEach(() => {
    localStorage.setItem('mlas.lang', 'tr');
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting(), providePrimeNG({ theme: 'none' }),
        { provide: Live, useValue: { changes: new Subject().asObservable(), connected: signal(true) } }]
    });
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => TestBed.resetTestingModule());

  const settle = () => new Promise(resolve => setTimeout(resolve));

  /** Answers every load the page has asked for with {@code answer}. */
  async function render(answer: (url: string) => { body: Body; status?: number }) {
    const fixture = TestBed.createComponent(DecidedPage);
    fixture.detectChanges();
    await settle();
    for (const r of backend.match(() => true)) {
      const { body, status } = answer(r.request.url);
      r.flush(body, { status: status ?? 200, statusText: 'x' });
    }
    await settle();
    for (const r of backend.match(() => true)) r.flush([]);
    await settle();
    fixture.detectChanges();
    return fixture;
  }

  it('says nothing is decided only after a load that went through', async () => {
    const fixture = await render(() => ({ body: [] }));

    expect(fixture.nativeElement.querySelector('.g-error')).toBeNull();
    expect(fixture.nativeElement.querySelector('.empty')?.textContent).toContain('Henüz karar vermediniz.');
  });

  it('says nothing while loading', async () => {
    const fixture = TestBed.createComponent(DecidedPage);
    fixture.detectChanges();

    expect(fixture.nativeElement.querySelector('.empty')).toBeNull();
    expect(fixture.nativeElement.querySelector('.g-error')).toBeNull();
  });

  it('shows the banner with a retry, and not the empty sentence, after a failed load', async () => {
    const fixture = await render(() => ({ body: null, status: 500 }));

    expect(fixture.nativeElement.querySelector('.g-error')?.textContent).toContain('Bilgiler alınamadı.');
    expect(fixture.nativeElement.querySelector('.g-error button')?.textContent).toContain('Tekrar dene');
    expect(fixture.nativeElement.querySelector('.empty')).toBeNull();
  });

  it('loads once, with its final range of thirty days', async () => {
    const fixture = TestBed.createComponent(DecidedPage);
    fixture.detectChanges();
    await settle();

    expect(backend.match('/api/approvals/pending')).toHaveLength(1);
    const decided = backend.match(r => r.url === '/api/approvals/decided');
    expect(decided).toHaveLength(1);
    const since = new Date(decided[0].request.params.get('since') ?? '').getTime();
    expect(Date.now() - since).toBeGreaterThan(29 * 24 * 3600 * 1000);
  });
});
