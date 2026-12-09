import { HttpTestingController, TestRequest } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture } from '@angular/core/testing';
import { Subject } from 'rxjs';
import { vi } from 'vitest';

import { LiveMessage } from '../core/live.service';
import { JUST_ASKED_MS } from './just-asked';

/** What a test answers a call with. */
export type Body = object | string | number | boolean | null;

/**
 * What the specs of the screens (the admin pages of users, of systems and of the level rules and the forms of each, and the
 * steps of the first login) do alike: read what a screen shows, press its buttons, type in its fields, choose and tick, and
 * answer what it asks of the server. A spec takes what it uses; what is its own (how it renders, what it fills in, which
 * list it loads again) stays in the spec.
 */

/** For a screen's spec that is not about the guard of the button that finishes a question: it answers at once. */
export const NO_GUARD = { provide: JUST_ASKED_MS, useFactory: () => guardDelay.ms };
/** What {@link NO_GUARD} gives: 0; a spec of the guard sets it to 400 before it renders, and puts it back. */
export const guardDelay = { ms: 0 };

export const settle = () => new Promise(resolve => setTimeout(resolve));

/** Lets the answers that were flushed reach the screen. */
export async function show(fixture: ComponentFixture<unknown>): Promise<void> {
  await settle();
  await fixture.whenStable();
  fixture.detectChanges();
}

export const el = (fixture: ComponentFixture<unknown>) => fixture.nativeElement as HTMLElement;

export const text = (node: Element | null | undefined) => node?.textContent?.replace(/\s+/g, ' ').trim() ?? '';

export const headers = (fixture: ComponentFixture<unknown>) => Array.from(el(fixture).querySelectorAll('thead th')).map(th => text(th));

export const cellsOf = (row: Element) => Array.from(row.querySelectorAll('td')).map(td => text(td));

export const rows = (fixture: ComponentFixture<unknown>) => Array.from(el(fixture).querySelectorAll('tbody tr')).map(cellsOf);

/** The row of a table whose first cell says {@code name}. */
export const rowOf = (fixture: ComponentFixture<unknown>, name: string) =>
  Array.from(el(fixture).querySelectorAll('tbody tr')).find(row => text(row.querySelector('td')) === name) as HTMLElement;

/** The buttons in {@code scope}, by their names. */
export const buttonsIn = (scope: Element) => Array.from(scope.querySelectorAll('button')).map(button => text(button));

export const buttonIn = (scope: Element | null | undefined, label: string) =>
  Array.from(scope?.querySelectorAll('button') ?? []).find(button => text(button).startsWith(label)) as HTMLButtonElement | undefined;

/** The facts of a list of labelled pairs: the label of each, and what it says. */
export const factsIn = (scope: Element | null) =>
  Object.fromEntries(Array.from(scope?.querySelectorAll('dt') ?? []).map(dt => [text(dt), text(dt.nextElementSibling)]));

export const panel = (fixture: ComponentFixture<unknown>) => el(fixture).querySelector('.panel') as HTMLElement | null;

export const field = (fixture: ComponentFixture<unknown>, id: string) => el(fixture).querySelector('#' + id) as HTMLInputElement & HTMLSelectElement;

export const labelsIn = (scope: Element | null) => Array.from(scope?.querySelectorAll('label') ?? []).map(label => text(label));

export const alerts = (scope: Element | null) => Array.from(scope?.querySelectorAll('[role="alert"]') ?? []).map(alert => text(alert));

export const messagesIn = (scope: Element | null) => Array.from(scope?.querySelectorAll('small.err') ?? []).map(small => text(small));

/** What the screen says to a reader of the screen, after an action. */
export const announced = (fixture: ComponentFixture<unknown>) => text(el(fixture).querySelector('.sr-only[aria-live="polite"]'));

export function click(fixture: ComponentFixture<unknown>, button: HTMLButtonElement | undefined): void {
  if (!button) throw new Error('No such button');
  button.click();
  fixture.detectChanges();
}

export function type(fixture: ComponentFixture<unknown>, id: string, typed: string): void {
  const box = field(fixture, id);
  box.value = typed;
  box.dispatchEvent(new Event('input'));
  fixture.detectChanges();
}

/** Chooses an option of a select, as a person does. */
export function pick(fixture: ComponentFixture<unknown>, id: string, value: string): void {
  const select = field(fixture, id);
  select.value = value;
  select.dispatchEvent(new Event('change'));
  fixture.detectChanges();
}

/** Ticks a checkbox or clears it, with a press as a person does. */
export function tick(fixture: ComponentFixture<unknown>, id: string, ticked: boolean): void {
  const box = field(fixture, id);
  if (box.checked !== ticked) box.click();
  fixture.detectChanges();
}

export const submit = (fixture: ComponentFixture<unknown>) => panel(fixture)!.querySelector('button[type="submit"]') as HTMLButtonElement;

/** Answers a call, and lets what follows from it happen. */
export async function answer(request: TestRequest, body: Body, status?: { status: number; statusText: string }): Promise<void> {
  request.flush(body, status);
  await settle();
}

/** The server cannot be reached: the connection fails (status 0), with no answer to read, and what follows from it happens. */
export async function unreachable(request: TestRequest): Promise<void> {
  request.error(new ProgressEvent('error'));
  await settle();
}

/**
 * Presses what an admin presses for an action that asks first, types the admin's code where the question asks for one
 * ({@code code}), and then presses the button that finishes it. The row is looked up again for each press: the screen
 * draws it anew.
 */
export function askAndFinish(fixture: ComponentFixture<unknown>, scope: () => Element | undefined, action: string, finishing: string, code?: string): void {
  click(fixture, buttonIn(scope(), action));
  if (code !== undefined) type(fixture, ROW_CODE, code);
  click(fixture, buttonIn(scope(), finishing));
}

/** The id of the box of the admin's code in the question of a row. */
export const ROW_CODE = 'row-admin-code';

/** The buttons on the screen that finish what a question asked, by name. */
export const finishers = (fixture: ComponentFixture<unknown>, word: string) => buttonsIn(el(fixture)).filter(name => name.includes(word));

/**
 * The answer {@code window.matchMedia} gives: a phone's screen or a desk's. {@code resize} is the screen crossing the
 * breakpoint.
 */
export function screen(phone: boolean) {
  let changed: (event: MediaQueryListEvent) => void = () => undefined;
  vi.stubGlobal('matchMedia', (query: string) => ({
    matches: phone, media: query,
    addEventListener: (_: string, listener: (event: MediaQueryListEvent) => void) => { changed = listener; },
    removeEventListener: () => undefined
  }));
  return { resize: (matches: boolean) => changed({ matches } as MediaQueryListEvent) };
}

/**
 * jsdom has a {@code <dialog>} but none of what makes it a dialog: {@code showModal} and {@code close}. This gives it
 * those, as far as a screen needs: the dialog is open or not, focus goes to its first control when it opens, as a
 * browser does it, and closing it says {@code close}. Focus is not given back to where it was, though a browser does
 * that: a screen whose focus came back only through the browser would lose it in the browsers that do not (Safari does
 * not focus a button that was pressed), so a spec asks the screen to give it back itself. What a browser really does is
 * checked in one.
 */
export function stubDialog(): void {
  HTMLDialogElement.prototype.showModal = function (this: HTMLDialogElement) {
    if (this.open) throw new DOMException('The dialog is open already', 'InvalidStateError');
    this.setAttribute('open', '');
    this.querySelector<HTMLElement>('button, a[href], input, select, textarea, [tabindex]')?.focus();
  };
  HTMLDialogElement.prototype.close = function (this: HTMLDialogElement) {
    if (!this.open) return;
    this.removeAttribute('open');
    this.dispatchEvent(new Event('close'));
  };
}

/** Escape, as a browser takes it for a modal dialog: the dialog is asked to cancel, and closes unless it says no. */
export function pressEscape(): void {
  const dialog = document.querySelector<HTMLDialogElement>('dialog[open]');
  if (dialog && dialog.dispatchEvent(new Event('cancel', { cancelable: true }))) dialog.close();
}

/**
 * The helpers that need the testing backend, for a spec to make once it has one: {@code backend} is looked up when a helper
 * is used, as the spec makes the backend before each test.
 */
export function onBackend(backend: () => HttpTestingController) {
  /** The one call to {@code url} by {@code method} that the screen has made. */
  const call = (method: string, url: string): TestRequest => backend().expectOne(r => r.method === method && r.url === url);

  /** The list a screen loads again after a change, which the server answers with {@code body}. */
  async function reload(fixture: ComponentFixture<unknown>, url: string, body: Body): Promise<void> {
    await settle();
    call('GET', url).flush(body);
    await show(fixture);
  }

  return { call, reload };
}

/**
 * A live stream a test speaks for: {@code send} says what the server's stream says, and what listens loads again once
 * the wait for a burst of messages is over ({@link quiet}). Provide it as {@code Live}: {@code { provide: Live, useValue: live }}.
 */
export function liveStub() {
  const messages = new Subject<LiveMessage>();
  return { changes: messages.asObservable(), connected: signal(true), send: (message: LiveMessage) => messages.next(message) };
}

/** Waits out the pause before a screen loads again on a live message. */
export const quiet = () => new Promise(resolve => setTimeout(resolve, 200));
