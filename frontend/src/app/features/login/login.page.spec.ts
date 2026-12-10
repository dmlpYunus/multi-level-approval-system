import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { providePrimeNG } from 'primeng/config';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { DemoPerson, LoginResponse } from '../../api/models';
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

  /** The page, as the router opens it: {@code next} is the page the person was sent from, in the address (an array when the address repeats it). */
  function render(next?: unknown, reason?: string): ComponentFixture<LoginPage> {
    const fixture = TestBed.createComponent(LoginPage);
    if (next !== undefined) fixture.componentRef.setInput('next', next);
    if (reason !== undefined) fixture.componentRef.setInput('reason', reason);
    fixture.detectChanges();
    return fixture;
  }

  const PEOPLE: DemoPerson[] = [
    { username: 'trader', displayName: 'Deniz Yılmaz', role: 'TRADER', level: null },
    { username: 'requester', displayName: 'Ayşe Şahin', role: 'REQUESTER', level: null },
    { username: 'approver5', displayName: 'Elif Demir', role: 'APPROVER', level: 5 },
    { username: 'approver4', displayName: 'Mert Kaya', role: 'APPROVER', level: 4 },
    { username: 'admin', displayName: 'Umut Aydın', role: 'ADMIN', level: null }
  ];

  /** The server lists the demo people; a null answer is a server that cannot. */
  function listPeople(people: DemoPerson[] | null = PEOPLE): void {
    const request = backend.expectOne('/api/demo/users');
    if (people === null) request.flush(null, { status: 500, statusText: 'Internal Server Error' });
    else request.flush(people);
  }

  /** The page with the demo data, its people listed. */
  async function renderWithPeople(next?: unknown): Promise<ComponentFixture<LoginPage>> {
    const fixture = render(next);
    listPeople();
    await fixture.whenStable();
    fixture.detectChanges();
    return fixture;
  }

  /** The names the rows show: the comma that each is read with is not seen. */
  const names = (fixture: ComponentFixture<LoginPage>) =>
    Array.from(el(fixture).querySelectorAll('.urow b')).map(b => {
      const seen = b.cloneNode(true) as Element;
      seen.querySelector('.comma')?.remove();
      return seen.textContent;
    });

  const el = (fixture: ComponentFixture<LoginPage>) => fixture.nativeElement as HTMLElement;

  /**
   * What a screen reader reads of {@code element}, as Chrome names it: its text, without what is hidden from it, and with
   * a space around each part that is not inline. `.sr-only` text is one of those: it is positioned, so a block.
   */
  function spoken(element: Element): string {
    const read = (node: Node): string => {
      if (!(node instanceof Element)) return node.nodeType === Node.TEXT_NODE ? node.textContent! : '';
      if (node.getAttribute('aria-hidden') === 'true') return '';
      const text = Array.from(node.childNodes).map(read).join('');
      return getComputedStyle(node).display === 'inline' && !node.classList.contains('sr-only') ? text : ` ${text} `;
    };
    return read(element).replace(/\s+/g, ' ').trim();
  }

  function type(fixture: ComponentFixture<LoginPage>, name: string, typed: string): void {
    const box = el(fixture).querySelector(`input[name="${name}"]`) as HTMLInputElement;
    box.value = typed;
    box.dispatchEvent(new Event('input'));
    fixture.detectChanges();
  }

  /** Logs in as the first of the demo people, the server answers {@code response}; says where the page goes next. */
  async function whereToAfter(response: LoginResponse, next?: unknown): Promise<string> {
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
    const fixture = await renderWithPeople(next);

    el(fixture).querySelector<HTMLButtonElement>('button.urow')!.click();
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

  describe('a link that was followed while logged out', () => {
    it('goes on to the page it was sent from, and the role guard decides from there', async () => {
      expect(await whereToAfter(answer({ user: { id: 'a1', username: 'approver5', displayName: 'Elif Demir', role: 'APPROVER', approvalLevel: 5 } }), '/approvals/3f2a?from=mail'))
        .toBe('/approvals/3f2a?from=mail');
    });

    it.each(['//evil.example', 'https://evil.example', 'evil', '/\\evil.example', '', '/login', '/login?reason=expired', '/login/'])(
      'ignores a next that leaves the app or leads back here: %j', async next => {
        expect(await whereToAfter(answer(), next)).toBe('/orders');
      });

    it.each([[['/approvals/a', '/approvals/b']], [[]], [['//evil.example']]])(
      'takes a next that is not a string, as when the address repeats it, for none: %j', async next => {
        expect(await whereToAfter(answer(), next)).toBe('/orders');
      });

    it('does not read a login that worked as failed when the address repeats the next', async () => {
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
      const fixture = await renderWithPeople(['/approvals/a', '/approvals/b']);

      el(fixture).querySelector<HTMLButtonElement>('button.urow')!.click();
      backend.expectOne('/api/auth/login').flush(answer());
      await vi.waitFor(() => expect(navigate).toHaveBeenCalledWith('/orders'));
      backend.expectOne('/api/config').flush({ demo: true });
      fixture.detectChanges();

      expect(el(fixture).querySelector('[role="alert"]')).toBeNull();
      expect(el(fixture).textContent).not.toContain('Kullanıcı adı ya da şifre hatalı.');
    });

    it('takes the setup first, and drops the next', async () => {
      expect(await whereToAfter(answer({ setup: 'PASSWORD' }), '/approvals/3f2a')).toBe('/setup');
    });
  });

  describe('without the demo data', () => {
    it('shows only the heading and the form: no tabs, no people, no demo password, in either language', async () => {
      await configure(false);
      const fixture = render();
      backend.expectNone('/api/demo/users');

      expect(el(fixture).querySelector('[role="tablist"]')).toBeNull();
      expect(el(fixture).querySelector('.urow')).toBeNull();
      expect(el(fixture).textContent).not.toContain('Demo şifresi');
      expect(el(fixture).textContent).not.toContain('Demo kullanıcıyla giriş');
      expect(el(fixture).querySelector('form')).not.toBeNull();
      expect(el(fixture).querySelector('h1')!.textContent).toContain('Giriş');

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

    it('says what is missing when the form is sent with empty fields, and sends nothing', async () => {
      await configure(false);
      const fixture = render();
      await fixture.whenStable();
      expect(el(fixture).textContent).not.toContain('girin');

      el(fixture).querySelector<HTMLButtonElement>('button[type="submit"]')!.click();
      fixture.detectChanges();

      expect(el(fixture).textContent).toContain('Kullanıcı adınızı girin.');
      expect(el(fixture).textContent).toContain('Şifrenizi girin.');
      expect(el(fixture).querySelector('input[name="username"]')!.getAttribute('aria-invalid')).toBe('true');
      backend.expectNone('/api/auth/login');

      type(fixture, 'username', 'ada.admin');
      fixture.detectChanges();
      expect(el(fixture).textContent).not.toContain('Kullanıcı adınızı girin.');
      expect(el(fixture).textContent).toContain('Şifrenizi girin.');
    });

    it('keeps each message outside its label, so the name of a field is its label and the message is read once, and the button stays on the first row', async () => {
      await configure(false);
      const fixture = render();
      await fixture.whenStable();

      el(fixture).querySelector<HTMLButtonElement>('button[type="submit"]')!.click();
      fixture.detectChanges();

      for (const [name, message] of [['username', 'login-username-required'], ['password', 'login-password-required']]) {
        const input = el(fixture).querySelector(`input[name="${name}"]`)!;
        const small = el(fixture).querySelector(`#${message}`)!;
        expect(small.closest('label')).toBeNull();
        expect(input.closest('label')!.textContent!.trim()).not.toContain('girin');
        expect(input.getAttribute('aria-describedby')).toBe(message);
        expect(input.getAttribute('aria-invalid')).toBe('true');
      }
      const form = el(fixture).querySelector('form')!;
      expect(form.lastElementChild!.matches('button[type="submit"]')).toBe(true);
    });

    it('marks both fields as refused, by the message, until either is typed in again or the next login starts', async () => {
      await configure(false);
      const fixture = render();
      await fixture.whenStable();
      const fields = () => Array.from(el(fixture).querySelectorAll('input'));
      const refusal = async (status: number) => {
        el(fixture).querySelector<HTMLButtonElement>('button[type="submit"]')!.click();
        backend.expectOne('/api/auth/login').flush(null, { status, statusText: 'Error' });
        await fixture.whenStable();
        fixture.detectChanges();
      };
      const marked = () => fields().map(field => [field.getAttribute('aria-invalid'), field.getAttribute('aria-describedby')]);

      type(fixture, 'username', 'ada.admin');
      type(fixture, 'password', 'yanlis');
      expect(marked()).toEqual([[null, null], [null, null]]);
      await refusal(401);
      const message = el(fixture).querySelector('[role="alert"]')!;
      expect(marked()).toEqual([['true', message.id], ['true', message.id]]);
      expect(message.textContent!.trim()).toBe('Kullanıcı adı ya da şifre hatalı.');

      type(fixture, 'password', 'yanlis2');
      expect(marked()).toEqual([[null, null], [null, null]]);

      await refusal(401);
      expect(marked()).toEqual([['true', 'login-error'], ['true', 'login-error']]);
      // a login that could not be made says nothing of what was typed
      await refusal(500);
      expect(marked()).toEqual([[null, null], [null, null]]);
    });

    it('goes on to the page it was sent from after the form as well', async () => {
      await configure(false);
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
      const fixture = render('/admin/audit');
      await fixture.whenStable();

      type(fixture, 'username', 'ada.admin');
      type(fixture, 'password', 'Ada-admin-2026!');
      el(fixture).querySelector<HTMLButtonElement>('button[type="submit"]')!.click();
      backend.expectOne('/api/auth/login').flush(answer({ user: { id: 'a1', username: 'ada.admin', displayName: 'Ada Admin', role: 'ADMIN', approvalLevel: null } }));

      await vi.waitFor(() => expect(navigate).toHaveBeenCalledWith('/admin/audit'));
    });
  });

  describe('with the demo data, and when the server could not say how the installation runs', () => {
    it.each([['with the demo data', true], ['when the server could not say', null]] as const)('lists the users in one tab and the approvers and admins in the other %s', async (_, demo) => {
      await configure(demo);
      const fixture = await renderWithPeople();
      const tabs = Array.from(el(fixture).querySelectorAll<HTMLElement>('[role="tab"]'));

      expect(tabs.map(t => t.textContent!.trim())).toEqual(['Kullanıcı', 'Onaycı / yönetici']);
      expect(tabs[0].getAttribute('aria-selected')).toBe('true');
      expect(names(fixture)).toEqual(['Deniz Yılmaz', 'Ayşe Şahin']);
      expect(el(fixture).querySelector('[role="tabpanel"]')!.getAttribute('aria-labelledby')).toBe(tabs[0].id);

      tabs[1].click();
      fixture.detectChanges();
      expect(tabs[1].getAttribute('aria-selected')).toBe('true');
      expect(names(fixture)).toEqual(['Elif Demir', 'Mert Kaya', 'Umut Aydın']);
      // the row is named by what it shows, the initials aside, so its name holds its visible text
      expect(el(fixture).querySelector('.urow')!.hasAttribute('aria-label')).toBe(false);
      expect(spoken(el(fixture).querySelector('.urow')!)).toBe('Elif Demir, Onaycı, seviye 5');
      tabs[0].click();
      fixture.detectChanges();
      expect(spoken(el(fixture).querySelector('.urow')!)).toBe('Deniz Yılmaz, Yatırımcı');
      expect(el(fixture).textContent).toContain('Demo şifresi: demo');
      expect(el(fixture).querySelector('form')).not.toBeNull();
    });

    it('logs in with one click from a row, with the demo password', async () => {
      await configure(true);
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
      const fixture = await renderWithPeople();

      el(fixture).querySelectorAll<HTMLButtonElement>('button.urow')[1].click();
      const sent = backend.expectOne('/api/auth/login');
      expect(sent.request.body).toEqual({ username: 'requester', password: 'demo' });
      sent.flush(answer());
      await vi.waitFor(() => expect(navigate).toHaveBeenCalledWith('/orders'));
    });

    it('moves between the tabs with the arrow keys, Home and End', async () => {
      await configure(true);
      const fixture = await renderWithPeople();
      const tabs = Array.from(el(fixture).querySelectorAll<HTMLElement>('[role="tab"]'));
      const press = (key: string) => {
        const focused = el(fixture).querySelector<HTMLElement>('[role="tab"][tabindex="0"]')!;
        focused.dispatchEvent(new KeyboardEvent('keydown', { key, bubbles: true }));
        fixture.detectChanges();
      };

      expect(tabs.map(t => t.tabIndex)).toEqual([0, -1]);
      press('ArrowRight');
      expect(tabs[1].getAttribute('aria-selected')).toBe('true');
      expect(tabs.map(t => t.tabIndex)).toEqual([-1, 0]);
      expect(document.activeElement === tabs[1] || !document.body.contains(tabs[1])).toBe(true);
      press('ArrowRight');
      expect(tabs[0].getAttribute('aria-selected')).toBe('true');
      press('ArrowLeft');
      expect(tabs[1].getAttribute('aria-selected')).toBe('true');
      press('Home');
      expect(tabs[0].getAttribute('aria-selected')).toBe('true');
      press('End');
      expect(tabs[1].getAttribute('aria-selected')).toBe('true');
    });

    it('shows the tabs while the people are on their way', async () => {
      await configure(true);
      const fixture = render();

      expect(el(fixture).querySelectorAll('[role="tab"]')).toHaveLength(2);
      expect(el(fixture).querySelector('.ulist')!.classList).toContain('loading');
      listPeople();
    });

    it('marks the row being logged in, and keeps every row and the form waiting for it', async () => {
      await configure(true);
      vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
      const fixture = await renderWithPeople();
      const buttons = () => Array.from(el(fixture).querySelectorAll<HTMLButtonElement>('button.urow, button[type="submit"]'));

      el(fixture).querySelectorAll<HTMLButtonElement>('button.urow')[1].click();
      fixture.detectChanges();

      expect(buttons().map(b => b.disabled)).toEqual([true, true, true]);
      expect(buttons().map(b => b.getAttribute('aria-busy'))).toEqual(['false', 'true', 'false']);
      backend.expectOne('/api/auth/login').flush(answer());
      await vi.waitFor(() => {
        fixture.detectChanges();
        expect(buttons().map(b => b.disabled)).toEqual([false, false, false]);
      });
    });

    it('marks the form busy while its own login is on its way', async () => {
      await configure(true);
      vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
      const fixture = await renderWithPeople();

      type(fixture, 'username', 'approver5');
      type(fixture, 'password', 'demo');
      el(fixture).querySelector<HTMLButtonElement>('button[type="submit"]')!.click();
      fixture.detectChanges();

      expect(el(fixture).querySelector('button[type="submit"]')!.getAttribute('aria-busy')).toBe('true');
      expect(Array.from(el(fixture).querySelectorAll('button.urow')).map(b => b.getAttribute('aria-busy'))).toEqual(['false', 'false']);
      backend.expectOne('/api/auth/login').flush(answer());
      await fixture.whenStable();
    });

    it.each([
      ['refuses the username or password', 401, 'Kullanıcı adı ya da şifre hatalı.'],
      ['refuses a blank one', 400, 'Kullanıcı adı ya da şifre hatalı.'],
      ['fails', 500, 'Giriş yapılamadı.'],
      ['cannot be reached', 0, 'Giriş yapılamadı.']
    ] as const)('says what went wrong when the server %s', async (_, status, text) => {
      await configure(true);
      const fixture = await renderWithPeople();

      el(fixture).querySelector<HTMLButtonElement>('button.urow')!.click();
      const sent = backend.expectOne('/api/auth/login');
      if (status === 0) sent.error(new ProgressEvent('error'));
      else sent.flush(null, { status, statusText: 'Error' });
      await fixture.whenStable();
      fixture.detectChanges();

      expect(el(fixture).querySelector('[role="alert"]')!.textContent!.trim()).toBe(text);
      // the row sent none of what the form holds
      expect(Array.from(el(fixture).querySelectorAll('input[aria-invalid], input[aria-describedby]'))).toEqual([]);
    });

    it('says that a one-time password has expired, in both languages, when the server names that reason', async () => {
      await configure(false);
      const fixture = render();
      await fixture.whenStable();

      type(fixture, 'username', 'ada.admin');
      type(fixture, 'password', 'one-time');
      el(fixture).querySelector<HTMLButtonElement>('button[type="submit"]')!.click();
      backend.expectOne('/api/auth/login').flush({ reason: 'ONE_TIME_PASSWORD_EXPIRED' }, { status: 401, statusText: 'Unauthorized' });
      await fixture.whenStable();
      fixture.detectChanges();

      const alert = () => el(fixture).querySelector('[role="alert"]')!.textContent!.trim();
      expect(alert()).toBe('Tek kullanımlık şifrenizin süresi doldu. Yöneticinizden yeni bir şifre isteyin.');
      TestBed.inject(I18n).setLang('en');
      fixture.detectChanges();
      expect(alert()).toBe('Your one-time password has expired. Ask your admin for a new one.');
    });

    it.each([
      ['expired', 'Oturumunuz sona erdi. Yeniden giriş yapın.', 'Your session has ended. Log in again.'],
      ['oneTimePasswordExpired', 'Tek kullanımlık şifrenizin süresi doldu. Yöneticinizden yeni bir şifre isteyin.',
        'Your one-time password has expired. Ask your admin for a new one.']
    ])('says why the session ended (?reason=%s), in both languages', async (reason, turkish, english) => {
      await configure(false);
      const fixture = render(undefined, reason);
      await fixture.whenStable();
      fixture.detectChanges();

      const notice = () => el(fixture).querySelector('.g-notice')?.textContent?.trim();
      expect(notice()).toBe(turkish);
      TestBed.inject(I18n).setLang('en');
      fixture.detectChanges();
      expect(notice()).toBe(english);
    });

    it('shows the form alone when the server lists nobody', async () => {
      await configure(true);
      const fixture = render();
      listPeople([]);
      await fixture.whenStable();
      fixture.detectChanges();

      expect(el(fixture).querySelector('[role="tablist"]')).toBeNull();
      expect(el(fixture).querySelector('.ulist')).toBeNull();
      expect(el(fixture).textContent).not.toContain('Demo şifresi');
      expect(el(fixture).querySelector('form')).not.toBeNull();
    });

    it('shows the form alone when the people cannot be loaded', async () => {
      await configure(true);
      const fixture = render();
      listPeople(null);
      await fixture.whenStable();
      fixture.detectChanges();

      expect(el(fixture).querySelector('[role="tablist"]')).toBeNull();
      expect(el(fixture).querySelector('.urow')).toBeNull();
      expect(el(fixture).textContent).not.toContain('Demo şifresi');
      expect(el(fixture).querySelector('form')).not.toBeNull();
    });
  });
});
