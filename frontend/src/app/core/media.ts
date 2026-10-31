import { DestroyRef, Signal, inject, signal } from '@angular/core';

/** Whether a media query matches, as a signal. Call in an injection context. */
export function media(query: string): Signal<boolean> {
  // environments without matchMedia (jsdom in unit tests) get the desktop layout
  if (typeof window.matchMedia !== 'function') return signal(false).asReadonly();
  const list = window.matchMedia(query);
  const matches = signal(list.matches);
  const listener = (e: MediaQueryListEvent) => matches.set(e.matches);
  list.addEventListener('change', listener);
  inject(DestroyRef).onDestroy(() => list.removeEventListener('change', listener));
  return matches.asReadonly();
}
