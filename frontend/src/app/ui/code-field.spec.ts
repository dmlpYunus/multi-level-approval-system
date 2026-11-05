import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component, signal, viewChild } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { AppConfig } from '../core/app-config';
import { I18n } from '../core/i18n/i18n.service';
import { CodeField } from './code-field';

const CONFIG = '/api/config';
const DEMO_CODE = '/api/auth/code/demo';
const endsIn = (seconds: number) => new Date(Date.now() + seconds * 1000).toISOString();

/** The field as its owners use it: an id, the code in a signal of theirs, and the error text they show, if any. */
@Component({
  imports: [CodeField],
  template: `<g-code-field [id]="'code'" [(value)]="code" [invalid]="invalid()" [errorId]="'code-error'" />`
})
class Owner {
  readonly code = signal('');
  readonly invalid = signal(false);
  readonly field = viewChild.required(CodeField);
}

/** An owner that gives the id as plain text. */
@Component({ imports: [CodeField], template: `<g-code-field id="plain" [(value)]="code" />` })
class PlainOwner {
  readonly code = signal('');
}

describe('CodeField', () => {
  let backend: HttpTestingController;

  beforeEach(() => {
    localStorage.setItem('mlas.lang', 'tr');
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    TestBed.resetTestingModule();
    vi.useRealTimers();
  });

  /** The server says how the installation runs, as it does when the app starts. */
  async function configure(demo: boolean): Promise<void> {
    const loaded = TestBed.inject(AppConfig).load();
    backend.expectOne(CONFIG).flush({ demo });
    await loaded;
  }

  function render(): ComponentFixture<Owner> {
    const fixture = TestBed.createComponent(Owner);
    fixture.detectChanges();
    return fixture;
  }

  const input = (fixture: ComponentFixture<unknown>) => fixture.nativeElement.querySelector('input') as HTMLInputElement;
  const hint = (fixture: ComponentFixture<unknown>) => fixture.nativeElement.querySelector('.demo') as HTMLElement | null;
  const text = (el: Element | null) => el?.textContent?.replace(/\s+/g, ' ').trim();

  /** Types, or pastes, what the box then holds. */
  function enter(fixture: ComponentFixture<unknown>, typed: string): HTMLInputElement {
    const box = input(fixture);
    box.value = typed;
    box.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    return box;
  }

  describe('the box', () => {
    it('is labelled, and asks for the digits of a one-time code', () => {
      const fixture = render();

      const label = fixture.nativeElement.querySelector('label') as HTMLLabelElement;
      expect(text(label)).toBe('Doğrulama kodu');
      expect(label.getAttribute('for')).toBe('code');
      const box = input(fixture);
      expect(box.id).toBe('code');
      expect(box.type).toBe('text');
      expect(box.getAttribute('inputmode')).toBe('numeric');
      expect(box.getAttribute('autocomplete')).toBe('one-time-code');
      expect(box.getAttribute('aria-required')).toBe('true');
    });

    it('says the same in English', () => {
      TestBed.inject(I18n).setLang('en');
      const fixture = render();

      expect(text(fixture.nativeElement.querySelector('label'))).toBe('One-time code');
    });

    it('keeps the id for the box and none for itself, whichever way its owner gives it', () => {
      const fixture = TestBed.createComponent(PlainOwner);
      fixture.detectChanges();

      expect(fixture.nativeElement.querySelector('g-code-field').hasAttribute('id')).toBe(false);
      expect(input(fixture).id).toBe('plain');
      expect(fixture.nativeElement.querySelector('label').getAttribute('for')).toBe('plain');
    });

    it('can be focused by its owner', () => {
      const fixture = render();

      fixture.componentInstance.field().focus();

      expect(document.activeElement).toBe(input(fixture));
    });
  });

  describe('what is typed', () => {
    it('gives its owner the digits, and nothing else', () => {
      const fixture = render();

      const box = enter(fixture, '48a2 9-1x3');

      expect(fixture.componentInstance.code()).toBe('482913');
      expect(box.value).toBe('482913');
    });

    it('turns a pasted code in groups, as the demo and a phone show it, into six digits', () => {
      const fixture = render();

      const box = enter(fixture, '482 913');

      expect(fixture.componentInstance.code()).toBe('482913');
      expect(box.value).toBe('482913');
    });

    it('takes six digits at the most', () => {
      const fixture = render();

      const box = enter(fixture, '48291357');

      expect(fixture.componentInstance.code()).toBe('482913');
      expect(box.value).toBe('482913');
    });

    it('keeps the zeros a code starts with', () => {
      const fixture = render();

      enter(fixture, '007391');

      expect(fixture.componentInstance.code()).toBe('007391');
    });

    it('takes back a character that leaves the code as it was, so the box never holds more than the code', () => {
      const fixture = render();
      enter(fixture, '482913');

      const box = enter(fixture, '482913x');

      expect(fixture.componentInstance.code()).toBe('482913');
      expect(box.value).toBe('482913');
    });

    it('empties the box when its owner empties the code', () => {
      const fixture = render();
      const box = enter(fixture, '482913');

      fixture.componentInstance.code.set('');
      fixture.detectChanges();

      expect(box.value).toBe('');
    });

    it('shows a code its owner already has', () => {
      const fixture = TestBed.createComponent(Owner);
      fixture.componentInstance.code.set('135790');
      fixture.detectChanges();

      expect(input(fixture).value).toBe('135790');
    });
  });

  describe('when its owner says it is not valid', () => {
    it('is not marked, and points at no error, until then', () => {
      const fixture = render();

      expect(input(fixture).getAttribute('aria-invalid')).toBe('false');
      expect(input(fixture).hasAttribute('aria-describedby')).toBe(false);
    });

    it('is marked, and points at the error its owner shows', () => {
      const fixture = render();

      fixture.componentInstance.invalid.set(true);
      fixture.detectChanges();

      expect(input(fixture).getAttribute('aria-invalid')).toBe('true');
      expect(input(fixture).getAttribute('aria-describedby')).toBe('code-error');
    });
  });

  describe('the demo code', () => {
    it('is not shown, nor asked for, when the server says it is not the demo', async () => {
      await configure(false);
      const fixture = render();

      expect(hint(fixture)).toBeNull();
      expect(fixture.nativeElement.textContent).not.toContain('Demo kodu');
      backend.expectNone(DEMO_CODE);
    });

    it('is not shown, nor asked for, while the server has not said', () => {
      const fixture = render();

      expect(hint(fixture)).toBeNull();
      backend.expectNone(DEMO_CODE);
    });

    it('is shown beside the box, in two groups of three, and the box points at it', async () => {
      await configure(true);
      const fixture = render();

      backend.expectOne(DEMO_CODE).flush({ code: '482913', validUntil: endsIn(23) });
      fixture.detectChanges();

      expect(text(hint(fixture))).toBe('Demo kodu: 482 913');
      expect(hint(fixture)!.id).toBe('code-demo');
      expect(hint(fixture)!.parentElement).toBe(input(fixture).parentElement);
      expect(input(fixture).getAttribute('aria-describedby')).toBe('code-demo');
    });

    it('is not announced each time it changes', async () => {
      await configure(true);
      const fixture = render();

      backend.expectOne(DEMO_CODE).flush({ code: '482913', validUntil: endsIn(23) });
      fixture.detectChanges();

      expect(hint(fixture)!.getAttribute('aria-live')).toBe('off');
    });

    it('is shown in English', async () => {
      await configure(true);
      TestBed.inject(I18n).setLang('en');
      const fixture = render();

      backend.expectOne(DEMO_CODE).flush({ code: '482913', validUntil: endsIn(23) });
      fixture.detectChanges();

      expect(text(hint(fixture))).toBe('Demo code: 482 913');
    });

    it('is pointed at before the error, when there is one', async () => {
      await configure(true);
      const fixture = render();
      backend.expectOne(DEMO_CODE).flush({ code: '482913', validUntil: endsIn(23) });

      fixture.componentInstance.invalid.set(true);
      fixture.detectChanges();

      expect(input(fixture).getAttribute('aria-describedby')).toBe('code-demo code-error');
    });

    it('says the next one will come, while the server has none to give until the step turns', async () => {
      await configure(true);
      const fixture = render();

      backend.expectOne(DEMO_CODE).flush({ code: null, validUntil: endsIn(12) });
      fixture.detectChanges();

      expect(text(hint(fixture))).toBe('Sıradaki demo kodu birkaç saniye içinde görünecek.');
      expect(input(fixture).getAttribute('aria-describedby')).toBe('code-demo');
    });

    it('says the same in English while it waits', async () => {
      await configure(true);
      TestBed.inject(I18n).setLang('en');
      const fixture = render();

      backend.expectOne(DEMO_CODE).flush({ code: null, validUntil: endsIn(12) });
      fixture.detectChanges();

      expect(text(hint(fixture))).toBe('The next demo code appears in a few seconds.');
    });

    it('says nothing where the server has no code for the person', async () => {
      await configure(true);
      const fixture = render();

      backend.expectOne(DEMO_CODE).flush(null, { status: 404, statusText: 'Not Found' });
      fixture.detectChanges();

      expect(hint(fixture)).toBeNull();
      expect(input(fixture).hasAttribute('aria-describedby')).toBe(false);
    });

    it('says nothing where the server cannot be asked', async () => {
      await configure(true);
      const fixture = render();

      backend.expectOne(DEMO_CODE).flush(null, { status: 500, statusText: 'Internal Server Error' });
      fixture.detectChanges();

      expect(hint(fixture)).toBeNull();
    });

    it('is kept current while the field is on screen, and no longer asked for once it leaves', async () => {
      vi.useFakeTimers();
      await configure(true);
      const fixture = render();
      backend.expectOne(DEMO_CODE).flush({ code: '482913', validUntil: endsIn(23) });

      await vi.advanceTimersByTimeAsync(23_000);
      backend.expectOne(DEMO_CODE).flush({ code: '135790', validUntil: endsIn(30) });
      fixture.detectChanges();
      expect(text(hint(fixture))).toBe('Demo kodu: 135 790');

      fixture.destroy();
      await vi.advanceTimersByTimeAsync(120_000);
      backend.expectNone(DEMO_CODE);
    });

    it('drops the question that is not answered yet when the field leaves', async () => {
      await configure(true);
      const fixture = render();
      const asked = backend.expectOne(DEMO_CODE);

      fixture.destroy();

      expect(asked.cancelled).toBe(true);
    });

    it('is asked for once the server has said it is the demo, if the field was on screen before', async () => {
      const fixture = render();
      backend.expectNone(DEMO_CODE);

      await configure(true);
      fixture.detectChanges();

      backend.expectOne(DEMO_CODE).flush({ code: '482913', validUntil: endsIn(23) });
      fixture.detectChanges();
      expect(text(hint(fixture))).toBe('Demo kodu: 482 913');
    });

    it('is asked for once for fields that are on screen together', async () => {
      await configure(true);
      const first = render();
      const second = render();

      backend.expectOne(DEMO_CODE).flush({ code: '482913', validUntil: endsIn(23) });
      first.detectChanges();
      second.detectChanges();

      expect(text(hint(first))).toBe('Demo kodu: 482 913');
      expect(text(hint(second))).toBe('Demo kodu: 482 913');
    });
  });
});
