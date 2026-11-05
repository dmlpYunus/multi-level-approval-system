import { Component, ElementRef, output, signal, viewChild } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { MessageKey } from '../core/i18n/tr';
import { FormChecks } from './form-checks';

type Field = 'name' | 'code';

/** A form with two boxes that point at their messages, as the forms of the pages do. */
@Component({
  template: `
    <form #form>
      <input id="tf-name" [attr.aria-invalid]="checks.invalid('name')" [attr.aria-describedby]="checks.describedBy('name')" />
      <input id="tf-code" [attr.aria-invalid]="checks.invalid('code')" [attr.aria-describedby]="checks.describedBy('code')" />
    </form>`
})
class Host {
  private readonly form = viewChild<ElementRef<HTMLFormElement>>('form');
  readonly busy = signal(false);
  readonly errors = signal<Partial<Record<Field, MessageKey>>>({});
  readonly closed = output<void>();
  readonly checks = new FormChecks<Field>({ prefix: 'tf', errors: () => this.errors(), form: () => this.form()?.nativeElement, busy: this.busy, closed: this.closed });
}

/** The checks that the forms of the admin screens and of the first login share; the forms' specs say that each form works with them. */
describe('FormChecks', () => {
  beforeEach(() => localStorage.setItem('mlas.lang', 'tr'));
  afterEach(() => TestBed.resetTestingModule());

  const render = () => {
    const fixture = TestBed.createComponent(Host);
    fixture.detectChanges();
    return { fixture, host: fixture.componentInstance };
  };
  const box = (fixture: ComponentFixture<Host>, id: string) => fixture.nativeElement.querySelector('#' + id) as HTMLInputElement;
  const WRONG: Partial<Record<Field, MessageKey>> = { name: 'users.errName', code: 'systems.errCode' };

  describe('before the first try', () => {
    it('shows nothing, however much is wrong', () => {
      const { fixture, host } = render();

      host.errors.set(WRONG);
      fixture.detectChanges();

      expect(host.checks.shown()).toEqual({});
      expect(host.checks.invalid('name')).toBeNull();
      expect(host.checks.describedBy('name')).toBeNull();
      expect(box(fixture, 'tf-name').getAttribute('aria-invalid')).toBeNull();
    });
  });

  describe('beginning a save', () => {
    it('is refused while something is being changed, and is not a try', () => {
      const { host } = render();
      host.errors.set(WRONG);
      host.busy.set(true);

      expect(host.checks.begin()).toBe(false);

      expect(host.checks.attempted()).toBe(false);
      expect(host.checks.shown()).toEqual({});
    });

    it('is refused when something is wrong, which then shows, under its field, and the cursor goes to the first wrong one', () => {
      const { fixture, host } = render();
      host.errors.set(WRONG);

      expect(host.checks.begin()).toBe(false);
      fixture.detectChanges();

      expect(host.checks.shown()).toEqual(WRONG);
      expect(box(fixture, 'tf-name').getAttribute('aria-invalid')).toBe('true');
      expect(box(fixture, 'tf-code').getAttribute('aria-invalid')).toBe('true');
      expect(document.activeElement).toBe(box(fixture, 'tf-name'));
    });

    it('puts the cursor in the first field that is wrong, whichever it is', () => {
      const { fixture, host } = render();
      host.errors.set({ code: 'systems.errCode' });

      host.checks.begin();
      fixture.detectChanges();

      expect(document.activeElement).toBe(box(fixture, 'tf-code'));
    });

    it('goes on when nothing is wrong, and takes the failure of the last try away', () => {
      const { host } = render();
      host.checks.failure.set('users.saveFailed');

      expect(host.checks.begin()).toBe(true);

      expect(host.checks.failure()).toBeNull();
      expect(host.checks.attempted()).toBe(true);
    });

    it('takes what is wrong away as soon as it is right, and puts it back when it is wrong again', () => {
      const { fixture, host } = render();
      host.errors.set(WRONG);
      host.checks.begin();
      fixture.detectChanges();

      host.errors.set({ code: 'systems.errCode' });
      fixture.detectChanges();
      expect(box(fixture, 'tf-name').getAttribute('aria-invalid')).toBeNull();
      expect(box(fixture, 'tf-code').getAttribute('aria-invalid')).toBe('true');

      host.errors.set(WRONG);
      fixture.detectChanges();
      expect(box(fixture, 'tf-name').getAttribute('aria-invalid')).toBe('true');
    });
  });

  describe('pointing a box at its message', () => {
    it('gives the id of the message of a field that is wrong, from the prefix of the form', () => {
      const { fixture, host } = render();
      host.errors.set({ code: 'systems.errCode' });
      host.checks.begin();
      fixture.detectChanges();

      expect(host.checks.invalid('code')).toBe(true);
      expect(host.checks.describedBy('code')).toBe('tf-code-err');
      expect(box(fixture, 'tf-code').getAttribute('aria-describedby')).toBe('tf-code-err');
      expect(host.checks.invalid('name')).toBeNull();
      expect(host.checks.describedBy('name')).toBeNull();
    });
  });

  describe('a value that the server turned down', () => {
    it('is none to begin with, and is the one that the form puts there', () => {
      const { host } = render();
      expect(host.checks.taken()).toBeNull();

      host.checks.taken.set('credit-limit');

      expect(host.checks.taken()).toBe('credit-limit');
    });
  });

  describe('giving the form up', () => {
    it('tells its owner that it was given up', () => {
      const { host } = render();
      let closed = 0;
      host.closed.subscribe(() => closed++);

      host.checks.leave();

      expect(closed).toBe(1);
    });

    it('does not, while something is being changed: an answer that is on its way needs the form to be there', () => {
      const { host } = render();
      let closed = 0;
      host.closed.subscribe(() => closed++);
      host.busy.set(true);

      host.checks.leave();

      expect(closed).toBe(0);
    });

    it('has nothing to tell when the form is one that cannot be given up, such as a step that has to be taken', () => {
      const checks = TestBed.runInInjectionContext(() =>
        new FormChecks<Field>({ prefix: 'tf', errors: () => ({}), form: () => undefined, busy: signal(false) }));

      expect(() => checks.leave()).not.toThrow();
    });
  });
});
