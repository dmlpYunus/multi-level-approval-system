import { Injectable, effect, inject, signal } from '@angular/core';
import { ActivatedRouteSnapshot, RouterStateSnapshot, TitleStrategy } from '@angular/router';
import { Title } from '@angular/platform-browser';

import { I18n } from './i18n/i18n.service';
import { MessageKey } from './i18n/tr';

/** The route data a screen names itself with: an i18n key. */
export interface TitleData { titleKey?: MessageKey }

/**
 * The document title of every screen, "Screen · App name", in the language of the interface: it moves with the route
 * and with a change of language, so a tab, a history entry and a screen reader's page announcement name the screen.
 */
@Injectable({ providedIn: 'root' })
export class PageTitle extends TitleStrategy {
  private readonly i18n = inject(I18n);
  private readonly title = inject(Title);
  private readonly key = signal<MessageKey | null>(null);

  constructor() {
    super();
    effect(() => {
      const key = this.key();
      const app = this.i18n.t('app.name');
      this.title.setTitle(key ? `${this.i18n.t(key)} · ${app}` : app);
    });
  }

  override updateTitle(snapshot: RouterStateSnapshot): void {
    let route: ActivatedRouteSnapshot | null = snapshot.root;
    let key: MessageKey | null = null;
    while (route) {
      key = (route.data as TitleData).titleKey ?? key;
      route = route.firstChild;
    }
    this.key.set(key);
  }
}
