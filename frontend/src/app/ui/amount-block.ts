import { ChangeDetectionStrategy, Component, inject, input } from '@angular/core';

import { I18n } from '../core/i18n/i18n.service';

/** The amount, large, with the amount in words underneath as on a cheque. */
@Component({
  selector: 'g-amount-block',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `<div class="amt" [class]="size()">{{ i18n.money(amount()) }}</div><p class="words">{{ i18n.words(amount()) }}</p>`,
  styles: `
    :host { display: grid; gap: 4px; }
    .amt { font-size: 30px; font-weight: 700; letter-spacing: -0.015em; line-height: 1.1; }
    .amt.md { font-size: 26px; }
    .amt.sm { font-size: 22px; }
    .words { font-family: var(--g-words); font-style: italic; font-size: 16px; line-height: 1.4; padding-bottom: 8px; border-bottom: 1px solid var(--g-rule); }
  `
})
export class AmountBlock {
  protected readonly i18n = inject(I18n);
  readonly amount = input.required<number>();
  readonly size = input<'lg' | 'md' | 'sm'>('lg');
}
