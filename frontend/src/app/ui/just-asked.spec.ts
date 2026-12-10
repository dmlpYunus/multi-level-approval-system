import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { afterEach, describe, expect, it, vi } from 'vitest';

import { JustAsked } from './just-asked';

@Component({
  imports: [JustAsked],
  template: `
    <button id="guarded" gJustAsked (click)="guarded.update(n => n + 1)">Tamamla</button>
    <button id="unguarded" [gJustAsked]="false" (click)="unguarded.update(n => n + 1)">Tamamla</button>`
})
class Screen {
  readonly guarded = signal(0);
  readonly unguarded = signal(0);
}

/** The button that finishes a question does not answer the second click of a double click on the one that asked. */
describe('JustAsked', () => {
  afterEach(() => {
    vi.useRealTimers();
    TestBed.resetTestingModule();
  });

  const render = () => {
    vi.useFakeTimers({ toFake: ['Date'] });
    const fixture = TestBed.createComponent(Screen);
    fixture.detectChanges();
    return { screen: fixture.componentInstance, button: (id: string) => fixture.nativeElement.querySelector(`#${id}`) as HTMLButtonElement };
  };

  it('does nothing for a click within 400 ms of the button appearing', () => {
    const { screen, button } = render();

    vi.advanceTimersByTime(399);
    button('guarded').click();

    expect(screen.guarded()).toBe(0);
  });

  it('answers a click from 400 ms on', () => {
    const { screen, button } = render();

    vi.advanceTimersByTime(400);
    button('guarded').click();

    expect(screen.guarded()).toBe(1);
  });

  it('is not in the way when it is turned off', () => {
    const { screen, button } = render();

    button('unguarded').click();

    expect(screen.unguarded()).toBe(1);
  });

  it('says the button answers (data-ready) at once when it is turned off, and from 400 ms on when it is on', async () => {
    const fixture = TestBed.createComponent(Screen);
    fixture.detectChanges();
    const ready = (id: string) => (fixture.nativeElement.querySelector(`#${id}`) as HTMLButtonElement).getAttribute('data-ready');

    expect(ready('unguarded')).toBe('true');
    expect(ready('guarded')).toBe('false');

    await new Promise(resolve => setTimeout(resolve, 450));
    fixture.detectChanges();
    expect(ready('guarded')).toBe('true');
  });
});
