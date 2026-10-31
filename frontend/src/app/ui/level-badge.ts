import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import { I18n } from '../core/i18n/i18n.service';
import { MessageKey } from '../core/i18n/tr';

/** "5 Kritik" in a table cell, or "Seviye 5 (Kritik)" as a tag. Staff only. */
@Component({
  selector: 'g-level-badge',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `@if (tag()) { <span class="tag">{{ full() }}</span> } @else { <span class="lv"><b>{{ level() }}</b>{{ name() }}</span> }`,
  styles: `
    .lv { display: inline-flex; align-items: center; gap: 6px; }
    .lv b { display: inline-grid; place-items: center; width: 20px; height: 20px; border: 1px solid var(--g-ink); border-radius: 4px; font-size: 12px; font-weight: 700; }
    .tag { border: 1px solid var(--g-ink); border-radius: 4px; padding: 1px 8px; font-weight: 600; font-size: 12.5px; white-space: nowrap; }
  `
})
export class LevelBadge {
  private readonly i18n = inject(I18n);
  readonly level = input.required<number>();
  readonly tag = input(false);
  protected readonly name = computed(() => this.i18n.t(`level.${this.level()}` as MessageKey));
  protected readonly full = computed(() => this.i18n.t('level.label', { level: this.level(), name: this.name() }));
}
