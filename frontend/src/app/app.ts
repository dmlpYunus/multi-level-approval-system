import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { RouterOutlet } from '@angular/router';

import { I18n } from './core/i18n/i18n.service';

@Component({
  selector: 'g-root',
  imports: [RouterOutlet],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: '<router-outlet />'
})
export class App {
  constructor() {
    const i18n = inject(I18n);
    document.documentElement.lang = i18n.lang();
  }
}
