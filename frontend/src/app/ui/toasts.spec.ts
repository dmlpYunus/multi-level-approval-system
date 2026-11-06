import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { I18n } from '../core/i18n/i18n.service';
import { buttonIn, buttonsIn, el, screen, text } from './page.testing';
import { ToastStack, Toasts } from './toasts';

describe('Toasts', () => {
  beforeEach(() => {
    localStorage.setItem('mlas.lang', 'tr');
    TestBed.configureTestingModule({ providers: [provideRouter([])] });
  });

  afterEach(() => {
    TestBed.resetTestingModule();
    vi.useRealTimers();
    vi.unstubAllGlobals();
  });

  function stack(): ComponentFixture<ToastStack> {
    const fixture = TestBed.createComponent(ToastStack);
    fixture.detectChanges();
    return fixture;
  }

  /** What each toast on screen says first. */
  const titles = (fixture: ComponentFixture<unknown>) =>
    Array.from(el(fixture).querySelectorAll('.toast')).map(toast => text(toast.querySelector('b')));

  it('stacks three and drops the oldest, the newest last', () => {
    const toasts = TestBed.inject(Toasts);
    const fixture = stack();

    ['Bir', 'İki', 'Üç'].forEach(title => toasts.show({ title }));
    fixture.detectChanges();
    expect(titles(fixture)).toEqual(['Bir', 'İki', 'Üç']);

    toasts.show({ title: 'Dört' });
    fixture.detectChanges();
    expect(titles(fixture)).toEqual(['İki', 'Üç', 'Dört']);
  });

  it('says a toast with its title in bold and its detail under it', () => {
    TestBed.inject(Toasts).show({ title: 'Yeni talep: Alış emri', detail: 'Son tarih 14:08' });
    const fixture = stack();

    const toast = el(fixture).querySelector('.toast')!;
    expect(text(toast.querySelector('b'))).toBe('Yeni talep: Alış emri');
    expect(text(toast.querySelector('.detail'))).toBe('Son tarih 14:08');
  });

  it('has no line for a detail that is not there', () => {
    TestBed.inject(Toasts).show({ title: 'Kopyalandı' });
    const fixture = stack();

    expect(el(fixture).querySelector('.toast .detail')).toBeNull();
  });

  describe('a toast that opens something', () => {
    it('navigates there and closes', () => {
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
      const toasts = TestBed.inject(Toasts);
      toasts.show({ title: 'Yeni talep: Alış emri', open: '/approvals/r1' });
      toasts.show({ title: 'Başka' });
      const fixture = stack();

      const toast = el(fixture).querySelector('.toast')!;
      buttonIn(toast, 'Aç')!.click();
      fixture.detectChanges();

      expect(navigate).toHaveBeenCalledWith('/approvals/r1');
      expect(titles(fixture)).toEqual(['Başka']);
    });

    it('has the button Aç, which a toast without a place to go to does not have', () => {
      const toasts = TestBed.inject(Toasts);
      toasts.show({ title: 'Açılır', open: '/admin' });
      toasts.show({ title: 'Açılmaz' });
      const fixture = stack();

      const [opens, plain] = Array.from(el(fixture).querySelectorAll('.toast'));
      expect(buttonsIn(opens)).toEqual(['Aç', 'Kapat']);
      expect(buttonsIn(plain)).toEqual(['Kapat']);
    });

    it('says what it opens to someone who hears the button alone', () => {
      TestBed.inject(Toasts).show({ title: 'Yeni talep: Alış emri', open: '/approvals/r1' });
      const fixture = stack();

      const toast = el(fixture).querySelector('.toast')!;
      const described = toast.querySelector('button')!.getAttribute('aria-describedby')!;
      expect(text(el(fixture).querySelector('#' + described))).toBe('Yeni talep: Alış emri');
    });
  });

  it('closes with its own button, labelled in the language of the screen', () => {
    const toasts = TestBed.inject(Toasts);
    toasts.show({ title: 'Bir' });
    toasts.show({ title: 'İki' });
    const fixture = stack();

    const close = el(fixture).querySelectorAll<HTMLButtonElement>('.toast')[0].querySelector<HTMLButtonElement>('button.close')!;
    expect(text(close)).toBe('Kapat');
    close.click();
    fixture.detectChanges();
    expect(titles(fixture)).toEqual(['İki']);

    TestBed.inject(I18n).setLang('en');
    fixture.detectChanges();
    expect(text(el(fixture).querySelector('button.close'))).toBe('Close');
  });

  it('closes each on its own, after 9 seconds for one that opens something and 4 for one that does not', () => {
    vi.useFakeTimers();
    const toasts = TestBed.inject(Toasts);
    const fixture = stack();
    toasts.show({ title: 'Açılır', open: '/admin' });
    toasts.show({ title: 'Açılmaz' });
    fixture.detectChanges();

    vi.advanceTimersByTime(3_999);
    fixture.detectChanges();
    expect(titles(fixture)).toEqual(['Açılır', 'Açılmaz']);

    vi.advanceTimersByTime(1);
    fixture.detectChanges();
    expect(titles(fixture)).toEqual(['Açılır']);

    vi.advanceTimersByTime(4_999);
    fixture.detectChanges();
    expect(titles(fixture)).toEqual(['Açılır']);

    vi.advanceTimersByTime(1);
    fixture.detectChanges();
    expect(titles(fixture)).toEqual([]);
  });

  it('gives each toast its own time, whatever came and went since', () => {
    vi.useFakeTimers();
    const toasts = TestBed.inject(Toasts);
    const fixture = stack();
    toasts.show({ title: 'Bir' });
    vi.advanceTimersByTime(3_000);
    ['İki', 'Üç', 'Dört'].forEach(title => toasts.show({ title }));
    fixture.detectChanges();
    expect(titles(fixture)).toEqual(['İki', 'Üç', 'Dört']);

    // the first, which was dropped, would have closed here; the others have three seconds to go
    vi.advanceTimersByTime(1_000);
    fixture.detectChanges();
    expect(titles(fixture)).toEqual(['İki', 'Üç', 'Dört']);

    vi.advanceTimersByTime(3_000);
    fixture.detectChanges();
    expect(titles(fixture)).toEqual([]);
  });

  describe('where it sits', () => {
    it('is at the bottom left on a desk, and at the top on a phone, under the bar, so that it never covers the decision dock', () => {
      const desk = screen(false);
      const fixture = stack();
      expect(el(fixture).classList).not.toContain('top');

      // the screen crosses 720 pixels
      desk.resize(true);
      fixture.detectChanges();
      expect(el(fixture).classList).toContain('top');
    });

    it('shows at the top below 720 pixels', () => {
      screen(true);
      const fixture = stack();

      expect(el(fixture).classList).toContain('top');
    });

    it('asks the screen about 720 pixels, as the pages do', () => {
      const asked: string[] = [];
      vi.stubGlobal('matchMedia', (query: string) => {
        asked.push(query);
        return { matches: false, media: query, addEventListener: () => undefined, removeEventListener: () => undefined };
      });

      stack();

      expect(asked).toEqual(['(max-width: 720px)']);
    });
  });

  it('speaks through a polite live region, which is there before the first toast', () => {
    const toasts = TestBed.inject(Toasts);
    const fixture = stack();

    const region = el(fixture).querySelector('[aria-live="polite"]')!;
    expect(region).not.toBeNull();
    expect(region.querySelectorAll('.toast')).toHaveLength(0);

    toasts.show({ title: 'Yeni talep: Alış emri' });
    fixture.detectChanges();
    expect(region.querySelectorAll('.toast')).toHaveLength(1);
    expect(text(region)).toContain('Yeni talep: Alış emri');
  });
});
