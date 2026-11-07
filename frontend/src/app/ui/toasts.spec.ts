import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { Auth } from '../core/auth/auth.service';
import { I18n } from '../core/i18n/i18n.service';
import { buttonIn, buttonsIn, el, screen, settle, text } from './page.testing';
import { ToastStack, Toasts } from './toasts';

describe('Toasts', () => {
  const loggedIn = signal(true);
  let visibility: DocumentVisibilityState;
  let main: HTMLElement;

  beforeEach(() => {
    localStorage.setItem('mlas.lang', 'tr');
    loggedIn.set(true);
    visibility = 'visible';
    Object.defineProperty(document, 'visibilityState', { configurable: true, get: () => visibility });
    // the page's main, which the shell makes a target for focus
    main = document.createElement('main');
    main.tabIndex = -1;
    document.body.appendChild(main);
    TestBed.configureTestingModule({ providers: [provideRouter([]), { provide: Auth, useValue: { loggedIn } }] });
  });

  afterEach(() => {
    vi.restoreAllMocks();
    TestBed.resetTestingModule();
    main.remove();
    delete (document as { visibilityState?: unknown }).visibilityState;
    vi.useRealTimers();
    vi.unstubAllGlobals();
  });

  /**
   * What Chromium does and jsdom does not: taking out the node that has focus fires a bubbling focusout from it, at
   * once, while it is still there, and focus is on the body after. Anything that waits for the node to be gone to move
   * focus has lost it by then.
   */
  function chromiumFiresFocusoutOnRemoval(): void {
    const remove = Element.prototype.remove, removeChild = Node.prototype.removeChild;
    const fire = (node: Node) => {
      const active = document.activeElement;
      if (active && node.contains(active)) active.dispatchEvent(new FocusEvent('focusout', { bubbles: true, relatedTarget: null }));
    };
    vi.spyOn(Element.prototype, 'remove').mockImplementation(function (this: Element) { fire(this); remove.call(this); });
    vi.spyOn(Node.prototype, 'removeChild').mockImplementation(function (this: Node, child: Node) { fire(child); return removeChild.call(this, child); } as never);
  }

  /** The tab goes out of sight or comes back, as the browser tells it. */
  function see(state: DocumentVisibilityState): void {
    visibility = state;
    document.dispatchEvent(new Event('visibilitychange'));
  }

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
    it('is at the bottom left on a desk, and at the top on a phone or a tablet, under the bar, so that it never covers the decision buttons', () => {
      const desk = screen(false);
      const fixture = stack();
      expect(el(fixture).classList).not.toContain('top');

      // the screen crosses 1180 pixels, below which the request is one column and its decision buttons come last
      desk.resize(true);
      fixture.detectChanges();
      expect(el(fixture).classList).toContain('top');
    });

    it('shows at the top below 1180 pixels', () => {
      screen(true);
      const fixture = stack();

      expect(el(fixture).classList).toContain('top');
    });

    it('asks the screen about 1180 pixels, where the request page stacks into one column', () => {
      const asked: string[] = [];
      vi.stubGlobal('matchMedia', (query: string) => {
        asked.push(query);
        return { matches: false, media: query, addEventListener: () => undefined, removeEventListener: () => undefined };
      });

      stack();

      expect(asked).toEqual(['(max-width: 1180px)']);
    });
  });

  describe('while someone reads it', () => {
    /** The stack with a toast that has a button, which lasts 9 seconds, under fake timers. */
    function reading(): ComponentFixture<ToastStack> {
      vi.useFakeTimers();
      const fixture = stack();
      TestBed.inject(Toasts).show({ title: 'Açılır', open: '/admin' });
      fixture.detectChanges();
      return fixture;
    }

    const region = (fixture: ComponentFixture<unknown>) => el(fixture).querySelector('.toasts')!;

    it('stops counting while the pointer is over the toasts, and goes on from where it was when the pointer leaves', () => {
      const fixture = reading();
      vi.advanceTimersByTime(5_000);

      region(fixture).dispatchEvent(new Event('pointerenter'));
      vi.advanceTimersByTime(60_000);
      fixture.detectChanges();
      expect(titles(fixture)).toEqual(['Açılır']);

      region(fixture).dispatchEvent(new Event('pointerleave'));
      vi.advanceTimersByTime(3_999);
      fixture.detectChanges();
      expect(titles(fixture)).toEqual(['Açılır']);
      vi.advanceTimersByTime(1);
      fixture.detectChanges();
      expect(titles(fixture)).toEqual([]);
    });

    it('stops counting while focus is inside, also when it moves from one button of the toast to the other, and goes on when it leaves', () => {
      const fixture = reading();
      const [open, close] = Array.from(el(fixture).querySelectorAll<HTMLButtonElement>('.toast button'));
      vi.advanceTimersByTime(5_000);

      open.focus();
      vi.advanceTimersByTime(60_000);
      close.focus();
      vi.advanceTimersByTime(60_000);
      fixture.detectChanges();
      expect(titles(fixture)).toEqual(['Açılır']);

      close.blur();
      vi.advanceTimersByTime(3_999);
      fixture.detectChanges();
      expect(titles(fixture)).toEqual(['Açılır']);
      vi.advanceTimersByTime(1);
      fixture.detectChanges();
      expect(titles(fixture)).toEqual([]);
    });

    it('holds each toast to its own time left: two that were shown at different times go one after the other when released', () => {
      vi.useFakeTimers();
      const fixture = stack();
      const toasts = TestBed.inject(Toasts);
      toasts.show({ title: 'Bir' });
      vi.advanceTimersByTime(3_000);
      toasts.show({ title: 'İki' });
      fixture.detectChanges();

      region(fixture).dispatchEvent(new Event('pointerenter'));
      vi.advanceTimersByTime(60_000);
      region(fixture).dispatchEvent(new Event('pointerleave'));
      vi.advanceTimersByTime(1_000);
      fixture.detectChanges();
      expect(titles(fixture)).toEqual(['İki']);
      vi.advanceTimersByTime(3_000);
      fixture.detectChanges();
      expect(titles(fixture)).toEqual([]);
    });

    it('waits for the pointer to leave when a toast arrives while it is over the toasts', () => {
      const fixture = reading();
      region(fixture).dispatchEvent(new Event('pointerenter'));
      TestBed.inject(Toasts).show({ title: 'Açılmaz' });
      fixture.detectChanges();

      vi.advanceTimersByTime(60_000);
      fixture.detectChanges();
      expect(titles(fixture)).toEqual(['Açılır', 'Açılmaz']);

      region(fixture).dispatchEvent(new Event('pointerleave'));
      vi.advanceTimersByTime(4_000);
      fixture.detectChanges();
      expect(titles(fixture)).toEqual(['Açılır']);
    });

    it('does not count the time the tab is out of sight, and goes on when it is back', () => {
      const fixture = reading();
      vi.advanceTimersByTime(5_000);

      see('hidden');
      vi.advanceTimersByTime(60_000);
      fixture.detectChanges();
      expect(titles(fixture)).toEqual(['Açılır']);

      see('visible');
      vi.advanceTimersByTime(3_999);
      fixture.detectChanges();
      expect(titles(fixture)).toEqual(['Açılır']);
      vi.advanceTimersByTime(1);
      fixture.detectChanges();
      expect(titles(fixture)).toEqual([]);
    });

    it('starts counting a toast that arrived while the tab was out of sight only when it is back, so that it is there to be read', () => {
      vi.useFakeTimers();
      const fixture = stack();
      see('hidden');
      TestBed.inject(Toasts).show({ title: 'Açılmaz' });
      fixture.detectChanges();

      vi.advanceTimersByTime(60_000);
      fixture.detectChanges();
      expect(titles(fixture)).toEqual(['Açılmaz']);

      see('visible');
      vi.advanceTimersByTime(3_999);
      fixture.detectChanges();
      expect(titles(fixture)).toEqual(['Açılmaz']);
      vi.advanceTimersByTime(1);
      fixture.detectChanges();
      expect(titles(fixture)).toEqual([]);
    });
  });

  describe('where focus goes, in a browser that fires focusout when the node with focus is taken out (Chromium)', () => {
    beforeEach(() => chromiumFiresFocusoutOnRemoval());

    it('is simulated: the node that has focus tells of its removal with a bubbling focusout, while it is still there', () => {
      const box = document.createElement('div');
      const button = document.createElement('button');
      box.appendChild(button);
      document.body.appendChild(box);
      button.focus();
      const heard: boolean[] = [];
      box.addEventListener('focusout', () => heard.push(box.contains(button)));

      box.remove();

      expect(heard).toEqual([true]);
      expect(document.activeElement).toBe(document.body);
    });

    /** The stack, with a toast for each of {@code names}, each with the button Aç. */
    function opening(...names: string[]): ComponentFixture<ToastStack> {
      const fixture = stack();
      names.forEach(title => TestBed.inject(Toasts).show({ title, open: '/admin' }));
      fixture.detectChanges();
      return fixture;
    }

    const toastButtons = (fixture: ComponentFixture<unknown>, index: number) =>
      Array.from(el(fixture).querySelectorAll('.toast')[index].querySelectorAll<HTMLButtonElement>('button'));

    it('moves to the button of the next toast when a toast is closed with focus on it', () => {
      const fixture = opening('Bir', 'İki', 'Üç');
      const [, close] = toastButtons(fixture, 0);
      close.focus();

      close.click();
      fixture.detectChanges();

      expect(titles(fixture)).toEqual(['İki', 'Üç']);
      expect(document.activeElement).toBe(toastButtons(fixture, 0)[0]);
      expect(document.activeElement!.textContent).toContain('Aç');
    });

    it('moves to the page\'s main when the last toast is closed with focus on it', () => {
      const fixture = opening('Bir', 'İki');
      const [, close] = toastButtons(fixture, 1);
      close.focus();

      close.click();
      fixture.detectChanges();

      expect(titles(fixture)).toEqual(['Bir']);
      expect(document.activeElement).toBe(main);
    });

    it('goes to the main, and lets the others go on counting, when a toast is closed with the mouse: the pointer has left by then, and focus among the toasts would hold them still', () => {
      vi.useFakeTimers();
      const fixture = opening('Bir', 'İki', 'Üç');
      const [, close] = toastButtons(fixture, 0);
      close.focus();

      // a click of the mouse has a count of presses (detail), which one from the keyboard has not
      close.dispatchEvent(new MouseEvent('click', { bubbles: true, detail: 1 }));
      fixture.detectChanges();

      expect(titles(fixture)).toEqual(['İki', 'Üç']);
      expect(document.activeElement).toBe(main);
      vi.advanceTimersByTime(9_000);
      fixture.detectChanges();
      expect(titles(fixture)).toEqual([]);
    });

    it('leaves focus alone when a toast is closed while focus is elsewhere', () => {
      const fixture = opening('Bir', 'İki');
      const elsewhere = document.createElement('input');
      document.body.appendChild(elsewhere);
      elsewhere.focus();

      toastButtons(fixture, 0)[1].click();
      fixture.detectChanges();

      expect(document.activeElement).toBe(elsewhere);
      elsewhere.remove();
    });

    it('goes on counting once focus has left the toasts for the main', () => {
      vi.useFakeTimers();
      const fixture = opening('Bir', 'İki');
      const [, close] = toastButtons(fixture, 1);
      close.focus();
      close.click();
      fixture.detectChanges();

      vi.advanceTimersByTime(9_000);
      fixture.detectChanges();

      expect(titles(fixture)).toEqual([]);
    });

    it('moves to the next toast, and holds the others still, when focus is on a toast that a new one pushes out', () => {
      vi.useFakeTimers();
      const fixture = opening('Bir', 'İki', 'Üç');
      toastButtons(fixture, 0)[0].focus();

      TestBed.inject(Toasts).show({ title: 'Dört', open: '/admin' });
      fixture.detectChanges();

      expect(titles(fixture)).toEqual(['İki', 'Üç', 'Dört']);
      expect(document.activeElement).toBe(toastButtons(fixture, 0)[0]);
      vi.advanceTimersByTime(60_000);
      fixture.detectChanges();
      expect(titles(fixture)).toEqual(['İki', 'Üç', 'Dört']);
    });

    describe('after Aç', () => {
      it('is the main, before the navigation is done, and before the toast is gone: a navigation that has not finished cannot leave it on the toast', () => {
        vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockReturnValue(new Promise<boolean>(() => undefined));
        const fixture = opening('Bir', 'İki');
        const [open] = toastButtons(fixture, 0);
        open.focus();

        open.click();
        fixture.detectChanges();

        expect(titles(fixture)).toEqual(['İki']);
        expect(document.activeElement).toBe(main);
      });

      it('is left to the navigation, which, when it takes no focus, ends on the main and not on the toast that is gone', async () => {
        vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
        const fixture = opening('Bir', 'İki');
        const [open] = toastButtons(fixture, 0);
        open.focus();

        open.click();
        fixture.detectChanges();
        await settle();

        expect(titles(fixture)).toEqual(['İki']);
        expect(document.activeElement).toBe(main);
      });

      it('does not take focus from the page that the navigation put it on', async () => {
        const heading = document.createElement('h1');
        heading.tabIndex = -1;
        document.body.appendChild(heading);
        vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockImplementation(async () => { heading.focus(); return true; });
        const fixture = opening('Bir');
        const [open] = toastButtons(fixture, 0);
        open.focus();

        open.click();
        await settle();

        expect(document.activeElement).toBe(heading);
        heading.remove();
      });

      it('does not hand focus to the next toast, whose Aç would open another request', async () => {
        vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
        const fixture = opening('Bir', 'İki');
        toastButtons(fixture, 0)[0].focus();

        toastButtons(fixture, 0)[0].click();
        fixture.detectChanges();
        await settle();

        expect(el(fixture).contains(document.activeElement)).toBe(false);
      });
    });
  });

  describe('when the person is gone', () => {
    it('shows nothing while nobody is logged in, so that a request that was still loading when they left is not shown to the next', () => {
      const toasts = TestBed.inject(Toasts);
      const fixture = stack();
      loggedIn.set(false);

      // at once, before anything has had the chance to clear what was shown: the toast is never there
      toasts.show({ title: 'Yeni talep: Alış emri', detail: 'Son tarih 14:08', open: '/approvals/r1' });
      expect(toasts.list()).toEqual([]);
      fixture.detectChanges();
      expect(titles(fixture)).toEqual([]);

      loggedIn.set(true);
      TestBed.tick();
      fixture.detectChanges();
      expect(titles(fixture)).toEqual([]);
      toasts.show({ title: 'Kopyalandı' });
      fixture.detectChanges();
      expect(titles(fixture)).toEqual(['Kopyalandı']);
    });

    it('shows nothing of what they were shown to the next person: the toasts go with the logout', () => {
      vi.useFakeTimers();
      const toasts = TestBed.inject(Toasts);
      const fixture = stack();
      toasts.show({ title: 'Yeni talep: Alış emri', open: '/approvals/r1' });
      toasts.show({ title: 'Başka' });
      fixture.detectChanges();

      loggedIn.set(false);
      TestBed.tick();
      loggedIn.set(true);
      TestBed.tick();
      fixture.detectChanges();

      expect(titles(fixture)).toEqual([]);
      expect(toasts.list()).toEqual([]);
    });

    it('clears them on demand, with the focus and pointer that held them', () => {
      vi.useFakeTimers();
      const toasts = TestBed.inject(Toasts);
      const fixture = stack();
      toasts.show({ title: 'Bir', open: '/admin' });
      fixture.detectChanges();
      el(fixture).querySelector('.toasts')!.dispatchEvent(new Event('pointerenter'));

      toasts.clear();
      toasts.show({ title: 'İki' });
      fixture.detectChanges();

      expect(titles(fixture)).toEqual(['İki']);
      vi.advanceTimersByTime(4_000);
      fixture.detectChanges();
      expect(titles(fixture)).toEqual([]);
    });

    it('leaves no timer running when the app is torn down, as a spec ends', () => {
      vi.useFakeTimers();
      const toasts = TestBed.inject(Toasts);
      const close = vi.spyOn(toasts, 'close');
      toasts.show({ title: 'Bir', open: '/admin' });
      toasts.show({ title: 'İki' });

      TestBed.resetTestingModule();
      vi.advanceTimersByTime(60_000);

      expect(close).not.toHaveBeenCalled();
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
