import { DestroyRef, Directive, ElementRef, InjectionToken, computed, inject, input, signal } from '@angular/core';

/**
 * How long after it appears the button that finishes a question does not answer a click: a double click on the button
 * that asked is no answer to the question. A screen's spec that is not about this sets it to 0.
 */
export const JUST_ASKED_MS = new InjectionToken<number>('JUST_ASKED_MS', { providedIn: 'root', factory: () => 400 });

/**
 * For the button that finishes what an ask-once button asked, which appears where the asking button was: a click within
 * {@link JUST_ASKED_MS} of its appearing is the second half of a double click on the one that asked, and does nothing.
 * Its listener is on the capture phase, so that it runs before the one the page bound to the click, and stops it. The
 * time is {@code Date.now()}, which a spec controls with fake timers.
 */
@Directive({ selector: '[gJustAsked]', host: { '[attr.data-ready]': 'answers()' } })
export class JustAsked {
  /** Whether the guard is on; the button of a question that waits for a typed code is guarded by that, and turns it off. */
  readonly gJustAsked = input<boolean | ''>('');
  private readonly delay = inject(JUST_ASKED_MS);
  /** Whether the guard time has passed. */
  private readonly ready = signal(false);
  /**
   * Whether the button answers, which a test or a tool waits for (data-ready): at once when the guard is off, and
   * otherwise once the guard time has passed.
   */
  protected readonly answers = computed(() => this.gJustAsked() === false || this.ready());
  private readonly appeared = Date.now();

  constructor() {
    const button = inject<ElementRef<HTMLElement>>(ElementRef).nativeElement;
    const guard = (event: Event) => this.guard(event);
    button.addEventListener('click', guard, true);
    const timer = setTimeout(() => this.ready.set(true), this.delay);
    inject(DestroyRef).onDestroy(() => {
      clearTimeout(timer);
      button.removeEventListener('click', guard, true);
    });
  }

  private guard(event: Event): void {
    if (this.gJustAsked() === false || Date.now() - this.appeared >= this.delay) return;
    event.stopImmediatePropagation();
    event.preventDefault();
  }
}
