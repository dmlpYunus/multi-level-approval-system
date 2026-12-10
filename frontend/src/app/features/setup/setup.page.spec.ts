import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { providePrimeNG } from 'primeng/config';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { SetupStep, UserProfile } from '../../api/models';
import { routes } from '../../app.routes';
import { authInterceptor } from '../../core/auth/auth.interceptor';
import { alerts, answer, buttonIn, click, el, field, messagesIn, show, text } from '../../ui/page.testing';
import { SetupPage } from './setup.page';
import { CHOSEN, CODE_SETUP, KEY, ONE_TIME, PASSWORD, UNAUTHORIZED, URI, OTHER_KEY, OTHER_URI, answerOf, auth, ayse, begin, configure, deniz, fillPassword, finish, home, onSetup, setPassword, signIn, stored } from './setup.testing';

/**
 * The page of the first login: which step it shows, the walk from one step to the next and then home, a session that ends
 * under a step (the interceptor on a 401, a person who leaves with Çıkış), and the cover and the route around it, with the live
 * stream, as the app puts them together. What each step does on its own is in the specs of the steps.
 */
describe('SetupPage', () => {
  let backend: HttpTestingController;

  beforeEach(() => {
    backend = begin();
  });

  afterEach(() => finish(backend));

  const { call, linkWith, takePasswordStep } = onSetup(() => backend);

  function render(): ComponentFixture<SetupPage> {
    const fixture = TestBed.createComponent(SetupPage);
    fixture.detectChanges();
    return fixture;
  }

  /** The phone step of an approver, with the key the server gave. */
  async function startCodeStep(): Promise<ComponentFixture<SetupPage>> {
    signIn(ayse, 'CODE');
    const fixture = render();
    call('POST', CODE_SETUP).flush({ key: KEY, uri: URI });
    await show(fixture);
    return fixture;
  }

  describe('which step it shows', () => {
    it('shows the password step, and nothing of the phone, to someone whose first login starts with a password', () => {
      signIn(deniz, 'PASSWORD');
      const fixture = render();

      expect(text(el(fixture).querySelector('h1'))).toBe('Şifrenizi belirleyin');
      expect(el(fixture).querySelector('svg, g-code-field')).toBeNull();
      backend.expectNone(CODE_SETUP);
    });

    it('shows the phone step, and asks for its key, to someone whose password is chosen', () => {
      signIn(ayse, 'CODE');
      const fixture = render();

      expect(text(el(fixture).querySelector('h1'))).toBe('Telefonunuzu bağlayın');
      expect(el(fixture).querySelector('input[type="password"]')).toBeNull();
      call('POST', CODE_SETUP).flush({ key: KEY, uri: URI });
    });
  });

  describe('the walk from one step to the next, and home', () => {
    it('goes on to the phone for an approver, and the password step is gone', async () => {
      signIn(ayse, 'PASSWORD');
      const fixture = render();

      await takePasswordStep(fixture, answerOf(ayse, { setup: 'CODE' }));

      expect(text(el(fixture).querySelector('h1'))).toBe('Telefonunuzu bağlayın');
      expect(el(fixture).querySelector('input[type="password"]')).toBeNull();
      call('POST', CODE_SETUP).flush({ key: KEY, uri: URI });
    });

    it('goes on with the token that came: the phone step asks for its key with it, and not with the one that ended', async () => {
      signIn(ayse, 'PASSWORD', 'token-of-the-login');
      const fixture = render();

      await takePasswordStep(fixture, answerOf(ayse, { accessToken: 'token-of-the-phone-step', setup: 'CODE' }));

      const key = call('POST', CODE_SETUP);
      expect(key.request.headers.get('Authorization')).toBe('Bearer token-of-the-phone-step');
      key.flush({ key: KEY, uri: URI });
    });

    it('goes home for a trader, who has no phone to link, and asks for no key', async () => {
      const navigate = home();
      signIn(deniz, 'PASSWORD');
      const fixture = render();

      await takePasswordStep(fixture, answerOf(deniz));

      expect(auth().setup()).toBeNull();
      await vi.waitFor(() => expect(navigate).toHaveBeenCalledWith('/orders'));
      expect(navigate).toHaveBeenCalledTimes(1);
      expect(el(fixture).querySelector('input')).toBeNull();
      backend.expectNone(CODE_SETUP);
    });

    it('goes home, to the page of the role, once the phone is linked', async () => {
      const navigate = home();
      const fixture = await startCodeStep();

      await answer(linkWith(fixture, '482913'), answerOf(ayse, { accessToken: 'token-with-the-roles' }));
      await show(fixture);

      await vi.waitFor(() => expect(navigate).toHaveBeenCalledWith('/approvals'));
      expect(navigate).toHaveBeenCalledTimes(1);
      expect(el(fixture).querySelector('svg, a, g-secret-once, input, form')).toBeNull();
    });

    it('keeps no password anywhere once it is done: not in the browser\'s storage, not on the screen', async () => {
      signIn(ayse, 'PASSWORD');
      const fixture = render();
      await takePasswordStep(fixture, answerOf(ayse, { setup: 'CODE' }));
      call('POST', CODE_SETUP).flush({ key: KEY, uri: URI });
      await show(fixture);

      for (const secret of [ONE_TIME, CHOSEN]) {
        expect(stored()).not.toContain(secret);
        expect(el(fixture).innerHTML).not.toContain(secret);
      }
      expect(el(fixture).querySelectorAll('input[type="password"]').length).toBe(0);
    });
  });

  describe('a reload in the middle of the first login', () => {
    it('goes on with the step that is left, with nothing but the session to go on: the password step again, and a new key for the phone', async () => {
      signIn(ayse, 'PASSWORD');
      await takePasswordStep(render(), answerOf(ayse, { accessToken: 'token-of-the-phone-step', setup: 'CODE' }));
      call('POST', CODE_SETUP).flush({ key: KEY, uri: URI });

      TestBed.resetTestingModule();
      backend = configure();
      const reloaded = render();

      expect(text(el(reloaded).querySelector('h1'))).toBe('Telefonunuzu bağlayın');
      const again = call('POST', CODE_SETUP);
      expect(again.request.headers.get('Authorization')).toBe('Bearer token-of-the-phone-step');
      again.flush({ key: OTHER_KEY, uri: OTHER_URI });
      await show(reloaded);
      expect(el(reloaded).querySelector('svg')).not.toBeNull();
    });

    it('is at the password step again when it came before the password was set, with empty boxes', () => {
      signIn(deniz, 'PASSWORD');
      const first = render();
      fillPassword(first, ONE_TIME, CHOSEN);

      TestBed.resetTestingModule();
      backend = configure();
      const reloaded = render();

      expect(text(el(reloaded).querySelector('h1'))).toBe('Şifrenizi belirleyin');
      expect(['pw-current', 'pw-new', 'pw-repeat'].map(id => field(reloaded, id).value)).toEqual(['', '', '']);
      expect(stored()).not.toContain(CHOSEN);
    });
  });

  describe('a session that ends under a step', () => {
    it('leaves the words to the login page when the password step is told that nobody can log in: the session ends', async () => {
      signIn(deniz, 'PASSWORD');
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
      const fixture = render();
      setPassword(fixture, ONE_TIME, CHOSEN);

      await answer(call('POST', PASSWORD), { reason: 'NO_ACCOUNT', detail: 'Nobody can log in as the person of this token.' }, UNAUTHORIZED);
      await show(fixture);

      expect(auth().token()).toBeNull();
      expect(navigate).toHaveBeenCalledWith(['/login'], { queryParams: { reason: 'expired' } });
      expect(alerts(el(fixture))).toEqual([]);
      expect(messagesIn(el(fixture))).toEqual([]);
    });

    it('sends the person to the login page with the reason when their one-time password expired before the password step', async () => {
      signIn(deniz, 'PASSWORD');
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
      const fixture = render();
      setPassword(fixture, ONE_TIME, CHOSEN);

      await answer(call('POST', PASSWORD), { reason: 'ONE_TIME_PASSWORD_EXPIRED', detail: 'The one-time password has expired.' }, UNAUTHORIZED);
      await show(fixture);

      expect(auth().token()).toBeNull();
      expect(navigate).toHaveBeenCalledWith(['/login'], { queryParams: { reason: 'oneTimePasswordExpired' } });
      expect(alerts(el(fixture))).toEqual([]);
    });

    it('leaves the words to the login page when the confirmation is told that nobody can log in: the session ends', async () => {
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
      const fixture = await startCodeStep();

      await answer(linkWith(fixture, '482913'), { reason: 'NO_ACCOUNT' }, UNAUTHORIZED);
      await show(fixture);

      expect(auth().token()).toBeNull();
      expect(navigate).toHaveBeenCalledWith(['/login'], { queryParams: { reason: 'expired' } });
      expect(alerts(el(fixture))).toEqual([]);
    });

    it('leaves the words to the login page when the key is asked for in a session that has ended: the session ends', async () => {
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
      signIn(ayse, 'CODE');
      const fixture = render();

      await answer(call('POST', CODE_SETUP), { reason: 'NO_ACCOUNT' }, UNAUTHORIZED);
      await show(fixture);

      expect(auth().token()).toBeNull();
      expect(navigate).toHaveBeenCalledWith(['/login'], { queryParams: { reason: 'expired' } });
      expect(alerts(el(fixture))).toEqual([]);
    });

    it('does not bring back a session that the person ended while the password was on its way', async () => {
      signIn(deniz, 'PASSWORD');
      vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
      const fixture = render();
      setPassword(fixture, ONE_TIME, CHOSEN);
      const request = call('POST', PASSWORD);

      // Çıkış, in the cover, is pressed before the answer comes
      auth().logout();
      await answer(request, answerOf(deniz, { accessToken: 'token-of-a-session-that-has-ended' }));
      await show(fixture);

      expect(auth().token()).toBeNull();
      expect(auth().user()).toBeNull();
      expect(stored()).not.toContain('token-of-a-session-that-has-ended');
    });

    it('does not bring back a session that the person ended while the code was on its way', async () => {
      vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
      const fixture = await startCodeStep();
      const request = linkWith(fixture, '482913');

      // Çıkış, in the cover, is pressed before the answer comes
      auth().logout();
      await answer(request, answerOf(ayse, { accessToken: 'token-of-a-session-that-has-ended' }));
      await show(fixture);

      expect(auth().token()).toBeNull();
      expect(auth().user()).toBeNull();
      expect(stored()).not.toContain('token-of-a-session-that-has-ended');
    });
  });

  describe('in the shell, as the app routes to it', () => {
    beforeEach(() => {
      TestBed.resetTestingModule();
      TestBed.configureTestingModule({
        providers: [provideRouter(routes), provideHttpClient(withInterceptors([authInterceptor])), provideHttpClientTesting(),
          providePrimeNG({ theme: 'none' })]
      });
      backend = TestBed.inject(HttpTestingController);
    });

    /** The app at /setup, as a person with a step to take finds it. */
    async function open(user: UserProfile, setup: SetupStep, url = '/setup'): Promise<RouterTestingHarness> {
      signIn(user, setup);
      const harness = await RouterTestingHarness.create(url);
      harness.detectChanges();
      return harness;
    }

    const cover = (harness: RouterTestingHarness) => harness.fixture.nativeElement as HTMLElement;

    it('is in the cover of every other screen, with the name of the person, their role, the language and the way out, and no navigation', async () => {
      const harness = await open(ayse, 'PASSWORD');

      expect(TestBed.inject(Router).url).toBe('/setup');
      expect(cover(harness).querySelector('header.bar')).not.toBeNull();
      expect(cover(harness).querySelector('nav')).toBeNull();
      expect(text(cover(harness).querySelector('.who'))).toBe('Ayşe Şahin, Onaycı, seviye 3');
      expect(cover(harness).querySelector('g-lang-switch')).not.toBeNull();
      expect(buttonIn(cover(harness), 'Çıkış')).toBeDefined();
      expect(text(cover(harness).querySelector('main h1'))).toBe('Şifrenizi belirleyin');
    });

    it('lets the person leave from each step, and the session is gone', async () => {
      const harness = await open(ayse, 'CODE');
      call('POST', CODE_SETUP).flush({ key: KEY, uri: URI });
      await show(harness.fixture);
      expect(buttonIn(cover(harness), 'Çıkış')).toBeDefined();

      click(harness.fixture, buttonIn(cover(harness), 'Çıkış'));
      await harness.fixture.whenStable();

      expect(auth().token()).toBeNull();
      expect(auth().setup()).toBeNull();
      expect(TestBed.inject(Router).url).toBe('/login');
      // the login page asks for the demo people, which this test does not look at
      backend.match('/api/demo/users').forEach(request => request.flush([]));
    });

    it('is where every other screen sends a person with a step to take', async () => {
      const harness = await open(deniz, 'PASSWORD', '/orders');

      expect(TestBed.inject(Router).url).toBe('/setup');
      expect(text(cover(harness).querySelector('main h1'))).toBe('Şifrenizi belirleyin');
    });

    it('is not for a visitor, who goes to the login page', async () => {
      await RouterTestingHarness.create('/setup');

      expect(TestBed.inject(Router).url).toBe('/login');
      backend.match('/api/demo/users').forEach(request => request.flush([]));
    });

    it('opens no live stream while a step is left, and opens one with the token of the roles once the phone is linked', async () => {
      // a connection that stays open and says nothing, as the stream does between its messages
      const connect = vi.fn(() => new Promise<Response>(() => undefined));
      vi.stubGlobal('fetch', connect);
      const harness = await open(ayse, 'PASSWORD');
      const router = TestBed.inject(Router);
      const navigate = vi.spyOn(router, 'navigateByUrl').mockResolvedValue(true);

      setPassword(harness.fixture, ONE_TIME, CHOSEN);
      await answer(call('POST', PASSWORD), answerOf(ayse, { accessToken: 'token-of-the-phone-step', setup: 'CODE' }));
      await show(harness.fixture);
      call('POST', CODE_SETUP).flush({ key: KEY, uri: URI });
      await show(harness.fixture);
      expect(connect).not.toHaveBeenCalled();

      await answer(linkWith(harness.fixture, '482913'), answerOf(ayse, { accessToken: 'token-with-the-roles' }));
      await show(harness.fixture);

      await vi.waitFor(() => expect(connect).toHaveBeenCalledTimes(1), { timeout: 3_000 });
      expect(connect).toHaveBeenCalledWith('/api/live', expect.objectContaining({
        headers: expect.objectContaining({ Authorization: 'Bearer token-with-the-roles' })
      }));
      await vi.waitFor(() => expect(navigate).toHaveBeenCalledWith('/approvals'));
    });
  });
});
