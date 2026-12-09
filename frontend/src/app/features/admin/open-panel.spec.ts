import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { OpenPanel } from './open-panel';
import { RowActions } from './row-actions';

type Panel = { kind: 'add' } | { kind: 'edit'; id: string } | { kind: 'handover'; id: string };

/** A screen with what a panel gives the cursor back to, as a page has it: its buttons and the panel box, found by `data-focus`. */
@Component({
  template: `
    <button data-focus="add">Ekle</button>
    <button data-focus="edit-1">Düzenle</button>
    <button data-focus="password-1">Şifreyi sıfırla</button>
    <div data-focus="panel" tabindex="-1">Panel</div>`
})
class Screen {
  readonly busy = signal(false);
  readonly rows = new RowActions<'close'>({ busy: this.busy, failure: 'users.actionFailed', toggle: ['close'] });
  readonly panel = new OpenPanel<Panel>({ busy: this.busy, rows: this.rows });
}

/** The panel that an admin screen opens in place, one at a time; the pages' specs say that each page works with it. */
describe('OpenPanel', () => {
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

  it('has nothing open to begin with', () => {
    const { screen } = render();

    expect(screen.panel.current()).toBeNull();
    expect(screen.panel.open()).toEqual([]);
  });

  describe('showing a panel', () => {
    it('opens it, as a list of one, so that a panel for another row is a new one', () => {
      const { screen } = render();

      screen.panel.show({ kind: 'edit', id: '1' }, 'edit-1');

      expect(screen.panel.open()).toEqual([{ kind: 'edit', id: '1' }]);
      screen.panel.show({ kind: 'add' }, 'add');
      expect(screen.panel.open()).toEqual([{ kind: 'add' }]);
    });

    it('takes the question that was open, and the message of the last action, back', () => {
      const { screen } = render();
      screen.rows.ask('1', 'close');
      screen.rows.problem.set({ name: 'Portal', text: 'users.actionFailed' });

      screen.panel.show({ kind: 'add' }, 'add');

      expect(screen.rows.confirming()).toBeNull();
      expect(screen.rows.problem()).toBeNull();
    });

    it('is refused while something is being changed, and takes nothing back', () => {
      const { screen } = render();
      screen.rows.ask('1', 'close');
      screen.busy.set(true);

      screen.panel.show({ kind: 'add' }, 'add');

      expect(screen.panel.current()).toBeNull();
      expect(screen.rows.confirming()).not.toBeNull();
    });
  });

  describe('closing it', () => {
    it('gives the cursor back to what opened it, and takes the question that was open back', () => {
      const { fixture, screen } = render();
      screen.panel.show({ kind: 'edit', id: '1' }, 'edit-1');
      screen.rows.ask('1', 'close');

      screen.panel.close();
      fixture.detectChanges();

      expect(screen.panel.current()).toBeNull();
      expect(screen.rows.confirming()).toBeNull();
      expect(document.activeElement).toBe(button('edit-1'));
    });

    it('does nothing where nothing is open: the cursor stays and the question stays', () => {
      const { fixture, screen } = render();
      button('add').focus();
      screen.rows.ask('1', 'close');

      screen.panel.close();
      fixture.detectChanges();

      expect(screen.rows.confirming()).not.toBeNull();
      expect(document.activeElement).not.toBe(button('edit-1'));
    });
  });

  describe('handing something over', () => {
    it('replaces the panel with it, takes the cursor to the panel where it is read, and takes the question back', () => {
      const { fixture, screen } = render();
      screen.panel.show({ kind: 'add' }, 'add');
      screen.rows.ask('1', 'close');

      screen.panel.handOver({ kind: 'handover', id: '1' });
      fixture.detectChanges();

      expect(screen.panel.open()).toEqual([{ kind: 'handover', id: '1' }]);
      expect(screen.rows.confirming()).toBeNull();
      expect(document.activeElement).toBe(button('panel'));
    });

    it('gives the cursor back, when it is closed, to what opened the panel before it', () => {
      const { fixture, screen } = render();
      screen.panel.show({ kind: 'add' }, 'add');
      screen.panel.handOver({ kind: 'handover', id: '1' });

      screen.panel.close();
      fixture.detectChanges();

      expect(document.activeElement).toBe(button('add'));
    });

    it('gives it back to the button that the hand-over names, as a reset of a password names its own', () => {
      const { fixture, screen } = render();

      screen.panel.handOver({ kind: 'handover', id: '1' }, 'password-1');
      screen.panel.close();
      fixture.detectChanges();

      expect(document.activeElement).toBe(button('password-1'));
    });

    it('is not held back while something is being changed: its answer comes when it comes', () => {
      const { screen } = render();
      screen.busy.set(true);

      screen.panel.handOver({ kind: 'handover', id: '1' });

      expect(screen.panel.open()).toEqual([{ kind: 'handover', id: '1' }]);
    });
  });
});
