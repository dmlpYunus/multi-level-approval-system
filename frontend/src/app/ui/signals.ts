import { ChangeDetectionStrategy, Component, inject, input } from '@angular/core';

import { ContextSignal } from '../api/models';
import { I18n } from '../core/i18n/i18n.service';

/** Words for a signal code from the backend; the backend sends numbers, never prose. */
export function signalText(i18n: I18n, signal: ContextSignal): string {
  const v = signal.values as Record<string, number | string | null>;
  const money = (x: unknown) => i18n.money(Number(x));
  switch (signal.code) {
    case 'RATIO_HIGH': return i18n.t('signal.RATIO_HIGH', { ratio: i18n.number(Number(v['ratio']), 1), average: money(v['average']) });
    case 'RATIO_USUAL': return i18n.t('signal.RATIO_USUAL', { ratio: i18n.number(Number(v['ratio']), 1) });
    case 'FIRST_ON_SYMBOL_SIDE': return i18n.t('signal.FIRST_ON_SYMBOL_SIDE', { symbol: String(v['symbol']), side: i18n.t(v['side'] === 'BUY' ? 'sideNoun.BUY' : 'sideNoun.SELL') });
    case 'ABOVE_LARGEST': return i18n.t('signal.ABOVE_LARGEST', { largest: money(v['largest']) });
    case 'SPLIT_SUSPECT': return v['levelOfTotal'] == null
      ? i18n.t('signal.SPLIT_SUSPECT', { count: Number(v['count']), total: money(v['total']) })
      : i18n.t('signal.SPLIT_LEVEL', { count: Number(v['count']), total: money(v['total']), level: Number(v['levelOfTotal']) });
  }
}

/** The risk signals next to a request: warnings tinted amber, the usual case green. */
@Component({
  selector: 'g-signals',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <ul class="hints" [class.compact]="compact()" [attr.aria-label]="i18n.t('signals.label')">
      @for (s of signals(); track s.code) {
        <li class="hint" [class]="'hint ' + s.tone"><i class="pi" [class]="s.tone === 'warn' ? 'pi-exclamation-triangle' : 'pi-check'" aria-hidden="true"></i><span>{{ text(s) }}</span></li>
      } @empty {
        <li class="hint none"><span>{{ i18n.t('signal.noHistory') }}</span></li>
      }
    </ul>`,
  styles: `
    .hints { list-style: none; margin: 0; padding: 0; display: grid; gap: 6px; }
    .hints.compact { display: flex; flex-wrap: wrap; }
    .hint { display: flex; align-items: center; gap: 10px; padding: 8px 12px; border-radius: 4px; font-size: 14px; font-weight: 500; line-height: 1.35; }
    .compact .hint { padding: 6px 10px; font-size: 13px; }
    .hint.warn { background: var(--g-warn-tint); }
    .hint.warn .pi { color: var(--g-warn); }
    .hint.warn:first-child { font-weight: 700; }
    .hint.ok { background: var(--g-ok-tint); }
    .hint.ok .pi { color: var(--g-ok); }
    .hint.none { background: var(--g-paper); color: var(--g-muted); }
  `
})
export class Signals {
  protected readonly i18n = inject(I18n);
  readonly signals = input.required<ContextSignal[]>();
  readonly compact = input(false);
  protected text(signal: ContextSignal): string {
    return signalText(this.i18n, signal);
  }
}
