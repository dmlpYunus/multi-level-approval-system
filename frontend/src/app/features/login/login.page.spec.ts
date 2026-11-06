import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { providePrimeNG } from 'primeng/config';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { LoginResponse } from '../../api/models';
import { AppConfig } from '../../core/app-config';
import { I18n } from '../../core/i18n/i18n.service';
import { LoginPage } from './login.page';

/** What the server answers the trader of the demo, with {@code fields} of its own. */
function answer(fields: Partial<LoginResponse> = {}): LoginResponse {
  return {
    accessToken: 't0ken', tokenType: 'Bearer', expiresAt: '2026-11-05T10:00:00Z',
    user: { id: 't1', username: 'trader', displayName: 'Deniz Yılmaz', role: 'TRADER', approvalLevel: null }, ...fields
  };
}

describe('LoginPage', () => {
  let backend: HttpTestingController;

  beforeEach(() => {
    localStorage.setItem('mlas.lang', 'tr');
    sessionStorage.clear();
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting(), providePrimeNG({ theme: 'none' })]
    });
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    backend.verify();
    TestBed.resetTestingModule();
    sessionStorage.clear();
  });

  /** The server says how the installation runs, as it does when the app starts; null is a server that cannot say. */
  async function configure(demo: boolean | null): Promise<void> {
    const loaded = TestBed.inject(AppConfig).load();
    const request = backend.expectOne('/api/config');
    if (demo === null) request.flush(null, { status: 500, statusText: 'Internal Server Error' });
    else request.flush({ demo });
    await loaded;
  }

  function render(): ComponentFixture<LoginPage> {
    const fixture = TestBed.createComponent(LoginPage);
    fixture.detectChanges();
    return fixture;
  }

  const el = (fixture: ComponentFixture<LoginPage>) => fixture.nativeElement as HTMLElement;

  function type(fixture: ComponentFixture<LoginPage>, name: string, typed: string): void {
    const box = el(fixture).querySelector(`input[name="${name}"]`) as HTMLInputElement;
    box.value = typed;
    box.dispatchEvent(new Event('input'));
    fixture.detectChanges();
  }

  /** Logs in as the first of the demo people, the server answers {@code response}; says where the page goes next. */
  async function whereToAfter(response: LoginResponse): Promise<string> {
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
    const fixture = render();

    el(fixture).querySelector<HTMLButtonElement>('button.demo')!.click();
    backend.expectOne('/api/auth/login').flush(response);

    await vi.waitFor(() => expect(navigate).toHaveBeenCalledTimes(1));
    // nothing has told the app how the installation runs, so a login asks
    backend.expectOne('/api/config').flush({ demo: true });
    return navigate.mock.calls[0][0] as string;
  }

  it('goes to the page of the role', async () => {
    expect(await whereToAfter(answer())).toBe('/orders');
  });

  it('goes to the setup while a step of the first login is left, whatever the role', async () => {
    expect(await whereToAfter(answer({ setup: 'PASSWORD' }))).toBe('/setup');
  });

  describe('without the demo data', () => {
    it('shows only the form: no demo people to log in as, and no demo password, in either language', async () => {
      await configure(false);
      const fixture = render();

      expect(el(fixture).querySelector('button.demo')).toBeNull();
      expect(el(fixture).textContent).not.toContain('Demo şifresi');
      expect(el(fixture).textContent).not.toContain('Demo kullanıcıyla giriş');
      expect(el(fixture).querySelectorAll('.cols > section')).toHaveLength(1);
      expect(el(fixture).querySelector('.cols')!.classList).toContain('single');
      expect(el(fixture).querySelector('form')).not.toBeNull();

      TestBed.inject(I18n).setLang('en');
      fixture.detectChanges();
      expect(el(fixture).textContent).not.toContain('Demo password');
      expect(el(fixture).textContent).not.toContain('demo user');
    });

    it('logs in with the form, and goes to the page of the role', async () => {
      await configure(false);
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
      const fixture = render();
      // the fields of the form take what is typed a moment after they are drawn
      await fixture.whenStable();

      type(fixture, 'username', ' ada.admin ');
      type(fixture, 'password', 'Ada-admin-2026!');
      el(fixture).querySelector<HTMLButtonElement>('button[type="submit"]')!.click();

      const sent = backend.expectOne('/api/auth/login');
      expect(sent.request.body).toEqual({ username: 'ada.admin', password: 'Ada-admin-2026!' });
      sent.flush(answer({ user: { id: 'a1', username: 'ada.admin', displayName: 'Ada Admin', role: 'ADMIN', approvalLevel: null } }));
      await vi.waitFor(() => expect(navigate).toHaveBeenCalledWith('/admin'));
      // the app knows how the installation runs, so the login does not ask again
      backend.expectNone('/api/config');
    });
  });

  describe('with the demo data, and when the server could not say how the installation runs', () => {
    it.each([['with the demo data', true], ['when the server could not say', null]] as const)('shows the demo people beside the form %s', async (_, demo) => {
      await configure(demo);
      const fixture = render();

      expect(el(fixture).querySelectorAll('button.demo')).toHaveLength(4);
      expect(el(fixture).textContent).toContain('Demo kullanıcıyla giriş');
      expect(el(fixture).textContent).toContain('Demo şifresi: demo');
      expect(el(fixture).querySelectorAll('.cols > section')).toHaveLength(2);
      expect(el(fixture).querySelector('.cols')!.classList).not.toContain('single');
      expect(el(fixture).querySelector('form')).not.toBeNull();
    });
  });
});
