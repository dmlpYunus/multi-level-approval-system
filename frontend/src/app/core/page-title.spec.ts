import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Route, Router, provideRouter } from '@angular/router';
import { describe, expect, it } from 'vitest';

import { routes } from '../app.routes';
import { I18n } from './i18n/i18n.service';
import { PageTitle } from './page-title';
import { TitleStrategy } from '@angular/router';

@Component({ template: '' })
class Stub {}

/** The real routes, with their guards and lazy components replaced by a stub, and the URL each one answers to. */
function stubbed(list: Route[], prefix = ''): { route: Route; url: string }[] {
  return list.flatMap(r => {
    if (r.redirectTo !== undefined || (!r.path && !r.matcher && !r.children)) return [];
    const url = r.matcher ? '/approvals' : `${prefix}/${r.path ?? ''}`.replace(/\/+/g, '/');
    if (r.children) return stubbed(r.children, r.path ? url : prefix);
    return [{ route: r, url }];
  });
}

describe('PageTitle', () => {
  const screens = stubbed(routes);

  it('covers login, setup and every screen of the shell', () => {
    expect(screens.map(s => s.url).sort()).toEqual([
      '/admin', '/admin/audit', '/admin/policies', '/admin/systems', '/admin/users', '/approvals', '/decisions',
      '/login', '/my-requests', '/orders', '/setup'
    ]);
    for (const { route, url } of screens) expect((route.data as { titleKey?: string })?.titleKey, url).toBeTruthy();
  });

  for (const lang of ['tr', 'en'] as const) {
    it(`names each screen "<Screen> · <app name>" in ${lang}, and follows a change of language`, async () => {
      TestBed.configureTestingModule({
        providers: [
          provideRouter(screens.map(({ route }) => ({
            path: route.path, matcher: route.matcher, data: route.data, component: Stub
          }))),
          { provide: TitleStrategy, useExisting: PageTitle }
        ]
      });
      const i18n = TestBed.inject(I18n);
      i18n.setLang(lang);
      const router = TestBed.inject(Router);
      const other = lang === 'tr' ? 'en' : 'tr';
      for (const { route, url } of screens) {
        await router.navigateByUrl(url);
        TestBed.tick();
        const key = (route.data as { titleKey: never }).titleKey;
        expect(document.title, url).toBe(`${i18n.t(key)} · ${i18n.t('app.name')}`);
        i18n.setLang(other);
        TestBed.tick();
        expect(document.title, `${url} after switching`).toBe(`${i18n.t(key)} · ${i18n.t('app.name')}`);
        i18n.setLang(lang);
        TestBed.tick();
      }
    });
  }

  it('titles the approvals route for a request id as well', async () => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter(screens.map(({ route }) => ({ path: route.path, matcher: route.matcher, data: route.data, component: Stub }))),
        { provide: TitleStrategy, useExisting: PageTitle }
      ]
    });
    const i18n = TestBed.inject(I18n);
    i18n.setLang('en');
    await TestBed.inject(Router).navigateByUrl('/approvals/abc');
    TestBed.tick();
    expect(document.title).toBe(`${i18n.t('nav.queue')} · ${i18n.t('app.name')}`);
  });
});
