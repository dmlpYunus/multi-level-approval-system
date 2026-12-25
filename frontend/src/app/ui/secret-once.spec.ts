import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { I18n } from '../core/i18n/i18n.service';
import { SecretOnce } from './secret-once';

const KEY = 'mlas_7Hk2VnQx9TzLp4RwB1cEa8YdUo3JfGm6SiXe0NtAqPw';
const SECRET = 'whsec_Zk3mV8qT1xRwN5pLc7YbHd2JfUe4SaGo9iXt6AuQnBE=';

/** What an owner does with it: gives a label and a value, changes the value when it has another to show, and takes it away. */
@Component({ imports: [SecretOnce], template: `@if (shown()) { <g-secret-once [label]="label()" [value]="value()" /> }` })
class Owner {
  readonly label = signal('Sistem anahtarı');
  readonly value = signal(KEY);
  readonly shown = signal(true);
}

/** An owner with two of them, as the panel of a connected system has. */
@Component({
  imports: [SecretOnce],
  template: `<g-secret-once label="Sistem anahtarı" [value]="key" /><g-secret-once label="Webhook imza sırrı" [value]="secret" />`
})
class Pair {
  readonly key = KEY;
  readonly secret = SECRET;
}

describe('SecretOnce', () => {
  beforeEach(() => {
    localStorage.setItem('mlas.lang', 'tr');
    TestBed.configureTestingModule({});
  });

  afterEach(() => {
    TestBed.resetTestingModule();
    delete (navigator as { clipboard?: unknown }).clipboard;
    window.getSelection()?.removeAllRanges();
    document.body.style.removeProperty('font-family');
  });

  const settle = () => new Promise(resolve => setTimeout(resolve));
  const text = (node: Element | null | undefined) => node?.textContent?.replace(/\s+/g, ' ').trim() ?? '';

  /** The clipboard of a browser that gives one; {@code writeText} is what a copy calls. */
  function withClipboard(writeText: (value: string) => Promise<void> = vi.fn().mockResolvedValue(undefined)) {
    Object.defineProperty(navigator, 'clipboard', { configurable: true, value: { writeText } });
    return writeText;
  }

  function render(): ComponentFixture<Owner> {
    const fixture = TestBed.createComponent(Owner);
    fixture.detectChanges();
    return fixture;
  }

  const el = (fixture: ComponentFixture<unknown>) => fixture.nativeElement as HTMLElement;
  const buttons = (scope: Element) => Array.from(scope.querySelectorAll('button')).map(button => text(button));
  const value = (scope: Element) => scope.querySelector('.value') as HTMLElement;
  /** What is read out when something is announced politely. */
  const announced = (scope: Element) => text(scope.querySelector('.sr-only[aria-live="polite"]'));

  /** What the Tab key goes through, in order: the elements that take the focus, each by its role and its name. */
  const tabStops = (scope: Element) => Array.from(scope.querySelectorAll<HTMLElement>('[tabindex], button, input, select, textarea, a[href]'))
    .filter(node => node.tabIndex >= 0 && !(node as HTMLButtonElement).disabled)
    .map(node => `${node.getAttribute('role') ?? node.tagName.toLowerCase()}: ${node.getAttribute('aria-label') ?? text(node)}`);

  async function copy(fixture: ComponentFixture<unknown>, index = 0): Promise<void> {
    (el(fixture).querySelectorAll('button')[index] as HTMLButtonElement).click();
    await settle();
    fixture.detectChanges();
  }

  describe('what it shows', () => {
    it('is the label and the value, as one labelled pair', () => {
      withClipboard();
      const fixture = render();

      expect(text(el(fixture).querySelector('.secret'))).toContain(`Sistem anahtarı: ${KEY}`);
      expect(text(value(el(fixture)))).toBe(KEY);
    });

    it('shows the value as text in the face of the page, to be selected and copied, and never as code or in a box that can be typed in', () => {
      withClipboard();
      const fixture = render();

      expect(el(fixture).querySelector('code, pre, input, textarea')).toBeNull();
      expect(value(el(fixture)).tagName).toBe('SPAN');
      // a program that translates the page does not touch a value that is copied letter for letter
      expect(value(el(fixture)).getAttribute('translate')).toBe('no');
    });

    it('lets one click or tap select all of the value, and sets it in no face of its own, so that it is the page\'s and no monospace stack', () => {
      withClipboard();
      // the face the app's stylesheet gives the page; a page with none would show the browser's own default
      document.body.style.fontFamily = '"Libre Franklin", system-ui, sans-serif';
      const fixture = render();

      const style = getComputedStyle(value(el(fixture)));

      expect(style.userSelect).toBe('all');
      expect(style.fontFamily).toBe(getComputedStyle(document.body).fontFamily);
      expect(style.fontFamily).not.toMatch(/mono|courier|consolas|menlo/i);
    });

    it('sets its figures to line up itself, and does not wait for the page to hand that down', () => {
      withClipboard();
      const fixture = render();

      expect(getComputedStyle(value(el(fixture))).fontVariantNumeric).toBe('tabular-nums');
    });

    it('follows the label and the value its owner gives', () => {
      withClipboard();
      const fixture = render();

      fixture.componentInstance.label.set('Tek seferlik şifre');
      fixture.componentInstance.value.set('k7mq-2xte-p9rw-hn4c');
      fixture.detectChanges();

      expect(text(el(fixture).querySelector('.secret'))).toContain('Tek seferlik şifre: k7mq-2xte-p9rw-hn4c');
      expect(el(fixture).textContent).not.toContain(KEY);
    });

    it('is in the language of the interface', () => {
      localStorage.setItem('mlas.lang', 'en');
      withClipboard();
      const fixture = TestBed.createComponent(Owner);
      fixture.componentInstance.label.set('System key');
      fixture.detectChanges();

      expect(text(el(fixture).querySelector('.secret'))).toContain(`System key: ${KEY}`);
      expect(buttons(el(fixture))).toEqual(['Copy System key']);
    });
  });

  /** R35: where there is no Kopyala, the value is the one way to the key for a person on the keyboard. */
  describe('the value, for a person on the keyboard', () => {
    it('is a stop of the Tab key, named by its label, before the Kopyala that follows it', () => {
      withClipboard();
      const fixture = render();

      expect(tabStops(el(fixture))).toEqual(['textbox: Sistem anahtarı', 'button: Kopyala Sistem anahtarı']);
    });

    it('is a stop of the Tab key where there is no Kopyala, and then the only one', () => {
      const fixture = render();

      expect(buttons(el(fixture))).toEqual([]);
      expect(tabStops(el(fixture))).toEqual(['textbox: Sistem anahtarı']);
    });

    it('is no stop out of order: it takes its place in the page and never goes before it with a positive tab index', () => {
      withClipboard();
      const fixture = TestBed.createComponent(Pair);
      fixture.detectChanges();

      expect(tabStops(el(fixture))).toEqual([
        'textbox: Sistem anahtarı', 'button: Kopyala Sistem anahtarı', 'textbox: Webhook imza sırrı', 'button: Kopyala Webhook imza sırrı'
      ]);
      for (const node of Array.from(el(fixture).querySelectorAll<HTMLElement>('[tabindex]'))) expect(node.tabIndex, text(node)).toBe(0);
    });

    it('is read out as a read-only text box, which says what it is and that it cannot be typed in', () => {
      withClipboard();
      const fixture = render();

      const box = value(el(fixture));

      expect(box.getAttribute('role')).toBe('textbox');
      expect(box.getAttribute('aria-label')).toBe('Sistem anahtarı');
      expect(box.getAttribute('aria-readonly')).toBe('true');
      expect(box.hasAttribute('contenteditable')).toBe(false);
    });

    it('keeps its name in step with the label its owner gives', () => {
      withClipboard();
      const fixture = render();

      fixture.componentInstance.label.set('Tek seferlik şifre');
      fixture.detectChanges();

      expect(value(el(fixture)).getAttribute('aria-label')).toBe('Tek seferlik şifre');
    });

    it('has all of its text selected when it takes the focus, so that Ctrl or Cmd and C copy it', () => {
      withClipboard();
      const fixture = render();
      expect(window.getSelection()?.toString()).toBe('');

      value(el(fixture)).focus();

      expect(document.activeElement).toBe(value(el(fixture)));
      expect(window.getSelection()?.toString()).toBe(KEY);
    });

    it('has all of its text selected when it takes the focus where there is no Kopyala', () => {
      const fixture = render();

      value(el(fixture)).focus();

      expect(window.getSelection()?.toString()).toBe(KEY);
    });

    it('selects the value of the one that takes the focus, and only that one', () => {
      withClipboard();
      const fixture = TestBed.createComponent(Pair);
      fixture.detectChanges();
      const [first, second] = Array.from(el(fixture).querySelectorAll<HTMLElement>('.value'));

      second.focus();
      expect(window.getSelection()?.toString()).toBe(SECRET);

      first.focus();
      expect(window.getSelection()?.toString()).toBe(KEY);
    });

    it('selects the value it has now, after its owner has given it another', () => {
      withClipboard();
      const fixture = render();
      fixture.componentInstance.value.set(SECRET);
      fixture.detectChanges();

      value(el(fixture)).focus();

      expect(window.getSelection()?.toString()).toBe(SECRET);
    });
  });

  describe('copying', () => {
    it('has a Kopyala that names what it copies, as the value of one of several would need', () => {
      withClipboard();
      const fixture = TestBed.createComponent(Pair);
      fixture.detectChanges();

      expect(buttons(el(fixture))).toEqual(['Kopyala Sistem anahtarı', 'Kopyala Webhook imza sırrı']);
    });

    it('puts the value on the clipboard, once, and the button then says Kopyalandı', async () => {
      const writeText = withClipboard();
      const fixture = render();

      await copy(fixture);

      expect(writeText).toHaveBeenCalledExactlyOnceWith(KEY);
      expect(buttons(el(fixture))).toEqual(['Kopyalandı Sistem anahtarı']);
    });

    it('announces Kopyalandı politely, and not before', async () => {
      withClipboard();
      const fixture = render();
      expect(announced(el(fixture))).toBe('');

      await copy(fixture);

      expect(announced(el(fixture))).toBe('Kopyalandı');
    });

    it('copies the value of the one that is pressed, and marks no other as copied', async () => {
      const writeText = withClipboard();
      const fixture = TestBed.createComponent(Pair);
      fixture.detectChanges();

      await copy(fixture, 1);

      expect(writeText).toHaveBeenCalledExactlyOnceWith(SECRET);
      expect(buttons(el(fixture))).toEqual(['Kopyala Sistem anahtarı', 'Kopyalandı Webhook imza sırrı']);
      const [first, second] = Array.from(el(fixture).querySelectorAll('g-secret-once'));
      expect(announced(first)).toBe('');
      expect(announced(second)).toBe('Kopyalandı');
    });

    it('is not copied yet when its owner gives it another value', async () => {
      withClipboard();
      const fixture = render();
      await copy(fixture);
      expect(buttons(el(fixture))).toEqual(['Kopyalandı Sistem anahtarı']);

      fixture.componentInstance.value.set(SECRET);
      fixture.detectChanges();

      expect(buttons(el(fixture))).toEqual(['Kopyala Sistem anahtarı']);
      expect(announced(el(fixture))).toBe('');
    });

    it('copies the value it shows now, after its owner has changed it', async () => {
      const writeText = withClipboard();
      const fixture = render();
      fixture.componentInstance.value.set(SECRET);
      fixture.detectChanges();

      await copy(fixture);

      expect(writeText).toHaveBeenCalledExactlyOnceWith(SECRET);
    });
  });

  describe('where the browser will not copy', () => {
    it('has no Kopyala and says nothing where there is no clipboard at all, an address that is not secure', () => {
      const fixture = render();

      expect(buttons(el(fixture))).toEqual([]);
      expect(el(fixture).querySelector('[aria-live]')).toBeNull();
      // the value is there to be selected by hand
      expect(text(value(el(fixture)))).toBe(KEY);
    });

    it('has no Kopyala where the clipboard cannot write', () => {
      Object.defineProperty(navigator, 'clipboard', { configurable: true, value: { readText: () => Promise.resolve('') } });
      const fixture = render();

      expect(buttons(el(fixture))).toEqual([]);
    });

    it('selects the value, to be copied by hand, when the copy is refused', async () => {
      withClipboard(vi.fn().mockRejectedValue(new Error('denied')));
      const fixture = render();
      expect(window.getSelection()?.toString()).toBe('');

      await copy(fixture);

      expect(window.getSelection()?.toString()).toBe(KEY);
      // it does not say it was copied: it was not
      expect(buttons(el(fixture))).toEqual(['Kopyala Sistem anahtarı']);
      expect(announced(el(fixture))).toBe('');
    });

    it('selects the value of the one that was pressed, and only that one', async () => {
      withClipboard(vi.fn().mockRejectedValue(new Error('denied')));
      const fixture = TestBed.createComponent(Pair);
      fixture.detectChanges();

      await copy(fixture, 1);

      expect(window.getSelection()?.toString()).toBe(SECRET);
    });

    it('selects it as well when the clipboard fails at once, and not later', async () => {
      withClipboard(() => {
        throw new Error('not allowed here');
      });
      const fixture = render();

      await copy(fixture);

      expect(window.getSelection()?.toString()).toBe(KEY);
      expect(buttons(el(fixture))).toEqual(['Kopyala Sistem anahtarı']);
    });

    it('can be pressed again, and then copies', async () => {
      const writeText = vi.fn().mockRejectedValueOnce(new Error('denied')).mockResolvedValue(undefined);
      withClipboard(writeText);
      const fixture = render();
      await copy(fixture);

      await copy(fixture);

      expect(writeText).toHaveBeenCalledTimes(2);
      expect(buttons(el(fixture))).toEqual(['Kopyalandı Sistem anahtarı']);
    });
  });

  it('keeps nothing of the value once its owner takes it away, in the page or in the browser', async () => {
    withClipboard();
    const fixture = render();
    await copy(fixture);
    expect(el(fixture).innerHTML).toContain(KEY);

    fixture.componentInstance.shown.set(false);
    fixture.detectChanges();

    expect(el(fixture).innerHTML).not.toContain(KEY);
    expect(JSON.stringify({ ...localStorage })).not.toContain(KEY);
    expect(JSON.stringify({ ...sessionStorage })).not.toContain(KEY);
  });

  it('speaks the language the interface is switched to', async () => {
    withClipboard();
    const fixture = TestBed.createComponent(Owner);
    fixture.componentInstance.label.set('System key');
    fixture.detectChanges();
    TestBed.inject(I18n).setLang('en');
    fixture.detectChanges();
    await copy(fixture);

    expect(buttons(el(fixture))).toEqual(['Copied System key']);
    expect(announced(el(fixture))).toBe('Copied');
  });
});
