import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { DemoCode } from '../../core/demo-code';
import { RowActions } from './row-actions';

type Action = 'close' | 'renew';

/** A screen with the buttons that the rows' actions look for by their `data-focus`, as a page has them. */
@Component({
  template: `
    <button data-focus="toggle-1">Kapat</button>
    <button data-focus="renew-1">Anahtarı yenile</button>
    <button data-focus="finish-renew-1">Yenilemeyi tamamla</button>
    <button data-focus="finish-close-1">Kapatmayı tamamla</button>
    <button data-focus="close-1">Kapat</button>
    <input id="row-admin-code" />`
})
class Screen {
  readonly busy = signal(false);
  /** Kapat and Yeniden aç are one place on a row, as on both pages; a new key asks for the admin's code, as on the page of the systems. */
  readonly rows = new RowActions<Action>({ busy: this.busy, failure: 'users.actionFailed', toggle: ['close'], codes: ['renew'] });
  /** A screen whose rows have no such pair, and no action that asks for a code. */
  readonly plain = new RowActions<Action>({ busy: this.busy, failure: 'users.actionFailed' });
  /** A screen whose other action is the pair. */
  readonly other = new RowActions<Action>({ busy: this.busy, failure: 'users.actionFailed', toggle: ['renew'] });
  /** A screen where both actions are one place on a row, as Kapat and the Yeniden aç that asks first are on the page of the users. */
  readonly both = new RowActions<Action>({ busy: this.busy, failure: 'users.actionFailed', toggle: ['close', 'renew'] });
}

/** What the rows of an admin screen share; the pages' specs say that each page works with it. */
describe('RowActions', () => {
  beforeEach(() => {
    localStorage.setItem('mlas.lang', 'tr');
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
  });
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

    it('gives every action named as the pair the one key', () => {
      const { screen } = render();

      expect(screen.both.buttonOf('close', '1')).toBe('toggle-1');
      expect(screen.both.buttonOf('renew', '1')).toBe('toggle-1');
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

      screen.plain.ask('1', 'renew');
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

  describe('an action that asks for the admin\'s code', () => {
    const box = () => document.getElementById('row-admin-code') as HTMLInputElement;
    /** The server turns the code down, as it names it: 403, or 429 for code entry that is closed. */
    const turnedDown = (violation: string, status = 403) => () => Promise.reject(new HttpErrorResponse({ status, error: { violation } }));

    /** Asks the question of a new key, and types the code in it. */
    function askWithCode(screen: Screen, code = '482913'): void {
      screen.rows.ask('1', 'renew');
      screen.rows.code.value.set(code);
    }

    it('is the one named so, and no other', () => {
      const { screen } = render();

      expect(screen.rows.asksForCode('renew')).toBe(true);
      expect(screen.rows.asksForCode('close')).toBe(false);
      expect(screen.plain.asksForCode('renew')).toBe(false);
    });

    it('asks with an empty box, which gets the cursor, whatever the question before it left there', async () => {
      const { fixture, screen } = render();
      askWithCode(screen);
      await screen.rows.actWithCode('Portal', 'renew-1', turnedDown('CODE_LOCKED', 429));

      screen.rows.back('1', 'renew');
      screen.rows.ask('1', 'renew');
      fixture.detectChanges();

      expect(screen.rows.code.value()).toBe('');
      expect(screen.rows.code.problem()).toBeNull();
      expect(document.activeElement).toBe(box());
    });

    it('still gives the button that finishes the cursor where the action asks for no code', () => {
      const { fixture, screen } = render();

      screen.rows.ask('1', 'close');
      fixture.detectChanges();

      expect(document.activeElement).toBe(button('finish-close-1'));
    });

    it('is done with the code that was typed, takes the question back, and gives the cursor back to the button of the row', async () => {
      const { fixture, screen } = render();
      askWithCode(screen);
      let sent = '';

      await screen.rows.actWithCode('Portal', 'renew-1', async code => { sent = code; });
      fixture.detectChanges();

      expect(sent).toBe('482913');
      expect(screen.rows.confirming()).toBeNull();
      expect(screen.rows.problem()).toBeNull();
      expect(document.activeElement).toBe(button('renew-1'));
    });

    it('is not done while the code is not six digits, or while something is being changed', async () => {
      const { screen } = render();
      askWithCode(screen, '48291');
      let done = false;

      await screen.rows.actWithCode('Portal', 'renew-1', async () => { done = true; });
      screen.rows.code.value.set('482913');
      screen.busy.set(true);
      await screen.rows.actWithCode('Portal', 'renew-1', async () => { done = true; });

      expect(done).toBe(false);
      expect(screen.rows.isAsked('1', 'renew')).toBe(true);
    });

    it('keeps the question open while it is on its way', async () => {
      const { screen } = render();
      askWithCode(screen);
      let answer!: () => void;

      const acting = screen.rows.actWithCode('Portal', 'renew-1', () => new Promise<void>(resolve => (answer = resolve)));

      expect(screen.rows.isAsked('1', 'renew')).toBe(true);
      answer();
      await acting;
      expect(screen.rows.confirming()).toBeNull();
    });

    it.each([
      ['not accepted', 'CODE_REFUSED', 'refused'],
      ['used before', 'CODE_USED', 'used']
    ])('keeps the question open for the next code when the code was %s: why is told under the field, the box is empty and has the cursor', async (_, violation, problem) => {
      const { fixture, screen } = render();
      askWithCode(screen);

      await screen.rows.actWithCode('Portal', 'renew-1', turnedDown(violation));
      fixture.detectChanges();

      expect(screen.rows.isAsked('1', 'renew')).toBe(true);
      expect(screen.rows.code.problem()?.problem).toBe(problem);
      expect(screen.rows.code.value()).toBe('');
      expect(screen.rows.problem()).toBeNull();
      expect(document.activeElement).toBe(box());
    });

    it('keeps the code that was typed when code entry is closed for a while', async () => {
      const { screen } = render();
      askWithCode(screen);

      await screen.rows.actWithCode('Portal', 'renew-1', turnedDown('CODE_LOCKED', 429));

      expect(screen.rows.isAsked('1', 'renew')).toBe(true);
      expect(screen.rows.code.problem()?.problem).toBe('locked');
      expect(screen.rows.code.value()).toBe('482913');
    });

    it('takes the question back for any other failure, and says it as any action does, with the name of the row', async () => {
      const { fixture, screen } = render();
      askWithCode(screen);

      await screen.rows.actWithCode('Portal', 'renew-1', () => Promise.reject(new HttpErrorResponse({ status: 409, error: { reason: 'DEMO_DATA' } })));
      fixture.detectChanges();

      expect(screen.rows.confirming()).toBeNull();
      expect(screen.rows.code.problem()).toBeNull();
      expect(screen.rows.problem()).toEqual({ name: 'Portal', text: 'refusal.DEMO_DATA' });
      expect(document.activeElement).toBe(button('renew-1'));
    });

    it('takes what was said of the code away when the next try starts', async () => {
      const { screen } = render();
      askWithCode(screen);
      await screen.rows.actWithCode('Portal', 'renew-1', turnedDown('CODE_REFUSED'));
      expect(screen.rows.code.problem()?.problem).toBe('refused');

      screen.rows.code.value.set('135790');
      await screen.rows.actWithCode('Portal', 'renew-1', async () => undefined);

      expect(screen.rows.code.problem()).toBeNull();
    });

    it('asks the demo for its code again after a try that went through, so that no other field keeps showing the code that was used', async () => {
      const { screen } = render();
      const refresh = vi.spyOn(TestBed.inject(DemoCode), 'refresh');
      askWithCode(screen);

      await screen.rows.actWithCode('Portal', 'renew-1', async () => undefined);

      expect(refresh).toHaveBeenCalledTimes(1);
    });

    it('asks the demo for its code again after a try that failed, the next one if this one was used', async () => {
      const { screen } = render();
      const refresh = vi.spyOn(TestBed.inject(DemoCode), 'refresh');
      askWithCode(screen);

      await screen.rows.actWithCode('Portal', 'renew-1', turnedDown('CODE_USED'));

      expect(refresh).toHaveBeenCalledTimes(1);
    });
  });
});
