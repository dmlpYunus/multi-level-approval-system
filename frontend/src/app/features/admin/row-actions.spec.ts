import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { RowActions } from './row-actions';

type Action = 'close' | 'renew';

/** A screen with the buttons that the rows' actions look for by their `data-focus`, as a page has them. */
@Component({
  template: `
    <button data-focus="toggle-1">Kapat</button>
    <button data-focus="renew-1">Anahtarı yenile</button>
    <button data-focus="finish-renew-1">Yenilemeyi tamamla</button>
    <button data-focus="finish-close-1">Kapatmayı tamamla</button>
    <button data-focus="close-1">Kapat</button>`
})
class Screen {
  readonly busy = signal(false);
  /** Kapat and Yeniden aç are one place on a row, as on both pages. */
  readonly rows = new RowActions<Action>({ busy: this.busy, failure: 'users.actionFailed', toggle: 'close' });
  /** A screen whose rows have no such pair. */
  readonly plain = new RowActions<Action>({ busy: this.busy, failure: 'users.actionFailed' });
  /** A screen whose other action is the pair. */
  readonly other = new RowActions<Action>({ busy: this.busy, failure: 'users.actionFailed', toggle: 'renew' });
}

/** What the rows of an admin screen share; the pages' specs say that each page works with it. */
describe('RowActions', () => {
  beforeEach(() => localStorage.setItem('mlas.lang', 'tr'));
  afterEach(() => TestBed.resetTestingModule());

  const render = () => {
    const fixture = TestBed.createComponent(Screen);
    fixture.detectChanges();
    return { fixture, screen: fixture.componentInstance };
  };
  const button = (key: string) => document.querySelector(`[data-focus="${key}"]`) as HTMLElement;

  describe('the keys of the buttons', () => {
    it('gives the action that is named as the pair a key that Kapat and Yeniden aç share, and every other action a key of its own', () => {
      const { screen } = render();

      expect(screen.rows.buttonOf('close', '1')).toBe('toggle-1');
      expect(screen.rows.buttonOf('renew', '1')).toBe('renew-1');
    });

    it('gives each action a key of its own where no pair is named', () => {
      const { screen } = render();

      expect(screen.plain.buttonOf('close', '1')).toBe('close-1');
      expect(screen.plain.buttonOf('renew', '1')).toBe('renew-1');
    });

    it('takes whichever action is named as the pair, and not Kapat by its name', () => {
      const { screen } = render();

      expect(screen.other.buttonOf('renew', '1')).toBe('toggle-1');
      expect(screen.other.buttonOf('close', '1')).toBe('close-1');
    });

    it('keys the button that finishes an action by the action and the row', () => {
      const { screen } = render();

      expect(screen.rows.finishKey('renew', '1')).toBe('finish-renew-1');
    });
  });

  describe('the question', () => {
    it('is open for the one action of the one row that asked it, and for no other', () => {
      const { screen } = render();

      screen.rows.ask('1', 'renew');

      expect(screen.rows.isAsked('1', 'renew')).toBe(true);
      expect(screen.rows.isAsked('1', 'close')).toBe(false);
      expect(screen.rows.isAsked('2', 'renew')).toBe(false);
    });

    it('puts the cursor on the button that finishes it, once the screen has drawn it', () => {
      const { fixture, screen } = render();

      screen.rows.ask('1', 'renew');
      fixture.detectChanges();

      expect(document.activeElement).toBe(button('finish-renew-1'));
    });

    it('is not asked while something is being changed', () => {
      const { screen } = render();
      screen.busy.set(true);

      screen.rows.ask('1', 'renew');

      expect(screen.rows.confirming()).toBeNull();
    });

    it('gives way to the next one: one question is open at a time', () => {
      const { screen } = render();
      screen.rows.ask('1', 'renew');

      screen.rows.ask('1', 'close');

      expect(screen.rows.isAsked('1', 'renew')).toBe(false);
      expect(screen.rows.isAsked('1', 'close')).toBe(true);
    });

    it('is given up with back, which gives the cursor to the button that asked it, the shared key for the pair', () => {
      const { fixture, screen } = render();
      screen.rows.ask('1', 'close');
      fixture.detectChanges();

      screen.rows.back('1', 'close');
      fixture.detectChanges();

      expect(screen.rows.confirming()).toBeNull();
      expect(document.activeElement).toBe(button('toggle-1'));
    });

    it('goes when the screen goes on to something else, and the message of the last action stays with dropQuestion and goes with clear', async () => {
      const { screen } = render();
      screen.rows.ask('1', 'renew');
      await screen.rows.act('Portal', 'renew-1', () => Promise.reject(new Error('refused')));
      expect(screen.rows.problem()).not.toBeNull();
      screen.rows.ask('1', 'renew');

      screen.rows.dropQuestion();
      expect(screen.rows.confirming()).toBeNull();
      expect(screen.rows.problem()).not.toBeNull();

      screen.rows.ask('1', 'renew');
      screen.rows.clear();
      expect(screen.rows.confirming()).toBeNull();
      expect(screen.rows.problem()).toBeNull();
    });
  });

  describe('doing something to a row', () => {
    it('does it, takes the question that was open back, and gives the cursor back to the button of the row', async () => {
      const { fixture, screen } = render();
      screen.rows.ask('1', 'renew');
      let done = false;

      await screen.rows.act('Portal', 'renew-1', async () => { done = true; });
      fixture.detectChanges();

      expect(done).toBe(true);
      expect(screen.rows.confirming()).toBeNull();
      expect(screen.rows.problem()).toBeNull();
      expect(document.activeElement).toBe(button('renew-1'));
    });

    it('does nothing while something is being changed', async () => {
      const { screen } = render();
      screen.busy.set(true);
      let done = false;

      await screen.rows.act('Portal', 'renew-1', async () => { done = true; });

      expect(done).toBe(false);
    });

    it('says in the words of the screen what it was turned down for, with the name of the row, and gives the cursor back even where it should have gone elsewhere', async () => {
      const { fixture, screen } = render();

      await screen.rows.act('Portal', 'renew-1', () => Promise.reject(new Error('refused')), false);
      fixture.detectChanges();

      expect(screen.rows.problem()).toEqual({ name: 'Portal', text: 'users.actionFailed' });
      expect(document.activeElement).toBe(button('renew-1'));
    });

    it('leaves the cursor where the action took it, when the action took it and did not fail', async () => {
      const { fixture, screen } = render();
      button('finish-close-1').focus();

      await screen.rows.act('Portal', 'renew-1', async () => undefined, false);
      fixture.detectChanges();

      expect(document.activeElement).toBe(button('finish-close-1'));
    });

    it('takes the message of the one before away when the next one starts', async () => {
      const { screen } = render();
      await screen.rows.act('Portal', 'renew-1', () => Promise.reject(new Error('refused')));
      expect(screen.rows.problem()).not.toBeNull();

      await screen.rows.act('Portal', 'renew-1', async () => undefined);

      expect(screen.rows.problem()).toBeNull();
    });
  });
});
