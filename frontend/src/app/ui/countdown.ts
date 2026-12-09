import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import { Clock } from '../core/clock.service';
import { I18n } from '../core/i18n/i18n.service';

export const URGENT_SECONDS = 120;

export function mmss(seconds: number): string {
  const s = Math.max(0, seconds);
  return `${String(Math.floor(s / 60)).padStart(2, '0')}:${String(s % 60).padStart(2, '0')}`;
}

/** An hour or more as hours and minutes ("20 h 05 min"), under an hour as minutes and seconds ("06:12"). */
export function remaining(i18n: I18n, seconds: number): string {
  const s = Math.max(0, seconds);
  if (s < 3600) return mmss(s);
  return i18n.t('common.hoursMinutes', { hours: Math.floor(s / 3600), minutes: String(Math.floor((s % 3600) / 60)).padStart(2, '0') });
}

/** Time left until a deadline, live; red under two minutes. */
@Component({
  selector: 'g-countdown',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `<span class="cd" [class.urgent]="urgent()"><i class="pi pi-clock" aria-hidden="true"></i><span class="sr-only">{{ i18n.t('common.timeLeft') }} </span><span class="t">{{ text() }}</span>@if (suffix()) { <small>{{ i18n.t('common.left') }}</small> }</span>`,
  styles: `
    .cd { display: inline-flex; align-items: center; gap: 6px; font-weight: 600; white-space: nowrap; }
    .cd .pi { font-size: .95em; }
    .cd small { color: var(--g-muted); font-weight: 400; font-size: 12.5px; }
    .cd .t { font-variant-numeric: tabular-nums; }
    .urgent { color: var(--g-no); font-weight: 700; }
  `
})
export class Countdown {
  protected readonly i18n = inject(I18n);
  private readonly clock = inject(Clock);
  readonly deadline = input.required<string>();
  readonly suffix = input(false);
  readonly seconds = computed(() => this.clock.secondsUntil(this.deadline()));
  protected readonly urgent = computed(() => this.seconds() < URGENT_SECONDS);
  protected readonly text = computed(() => remaining(this.i18n, this.seconds()));
}
