import { ChangeDetectionStrategy, Component, inject, input } from '@angular/core';

import { I18n } from '../core/i18n/i18n.service';

/** TR / EN, as two pressed-state buttons. {@code tone} picks the cover bar or the paper ground. */
@Component({
  selector: 'g-lang-switch',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <div class="lang" [class.on-paper]="tone() === 'paper'" role="group" [attr.aria-label]="i18n.t('shell.lang')">
      <button type="button" [attr.aria-pressed]="i18n.lang() === 'tr'" (click)="i18n.setLang('tr')" lang="tr">TR</button>
      <button type="button" [attr.aria-pressed]="i18n.lang() === 'en'" (click)="i18n.setLang('en')" lang="en">EN</button>
    </div>`,
  styles: `
    .lang { display: flex; border: 1px solid var(--g-cover-line); border-radius: 6px; overflow: hidden; }
    .lang button { background: none; border: 0; color: var(--g-cover-mute); padding: 3px 9px; font-size: 12px; font-weight: 600; cursor: pointer; }
    .lang button:hover { background: var(--g-cover-hover); }
    .lang button[aria-pressed="true"] { background: var(--g-white); color: var(--g-cover); }
    .lang button:focus-visible { outline: 2px solid var(--g-white); outline-offset: -3px; }
    .lang button[aria-pressed="true"]:focus-visible { outline-color: var(--g-cover); }
    @media (max-width: 720px) { .lang button { padding: 6px 12px; } }
    .lang.on-paper { border-color: var(--g-field); }
    .lang.on-paper button { color: var(--g-muted); }
    .lang.on-paper button:hover { background: var(--g-paper); }
    .lang.on-paper button[aria-pressed="true"] { background: var(--g-cover); color: var(--g-white); }
    .lang.on-paper button:focus-visible { outline-color: var(--g-acc); }
  `
})
export class LangSwitch {
  protected readonly i18n = inject(I18n);
  readonly tone = input<'cover' | 'paper'>('cover');
}
