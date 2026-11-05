import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { providePrimeNG } from 'primeng/config';
import qrcode from 'qrcode-generator';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { LoginResponse, SetupStep, UserProfile } from '../../api/models';
import { routes } from '../../app.routes';
import { AppConfig } from '../../core/app-config';
import { Auth } from '../../core/auth/auth.service';
import { authInterceptor } from '../../core/auth/auth.interceptor';
import { alerts, answer, buttonIn, buttonsIn, click, el, field, labelsIn, messagesIn, onBackend, show, text, type } from '../../ui/page.testing';
import { CodeStep } from './code-step';
import { PasswordStep } from './password-step';
import { SetupPage } from './setup.page';

const PASSWORD = '/api/auth/password';
const CODE_SETUP = '/api/auth/code/setup';
const CODE_CONFIRM = '/api/auth/code/confirm';
const CONFIG = '/api/config';
const DEMO_CODE = '/api/auth/code/demo';
const FORBIDDEN = { status: 403, statusText: 'Forbidden' };
const CONFLICT = { status: 409, statusText: 'Conflict' };
const TOO_MANY = { status: 429, statusText: 'Too Many Requests' };
const BAD_REQUEST = { status: 400, statusText: 'Bad Request' };
const UNAUTHORIZED = { status: 401, statusText: 'Unauthorized' };
const FAILED = { status: 500, statusText: 'Internal Server Error' };

/** What the server gives for a phone's setup: 32 letters of Base32, in groups of four, and the same secret as a link. */
const KEY = 'KRSX G5CT MVRX EZLU KN2X AZLS O5QX GZLM';
const URI = 'otpauth://totp/Multi-Level%20Approval%20System:ayse.sahin?secret=KRSXG5CTMVRXEZLUKN2XAZLSO5QXGZLM&issuer=Multi-Level%20Approval%20System&algorithm=SHA1&digits=6&period=30';
const OTHER_KEY = 'GEZD GNBV GY3T QOJQ GEZD GNBV GY3T QOJQ';
const OTHER_URI = 'otpauth://totp/Multi-Level%20Approval%20System:burak?secret=GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ&issuer=Multi-Level%20Approval%20System&algorithm=SHA1&digits=6&period=30';

const ayse: UserProfile = { id: 'u-ayse', username: 'ayse.sahin', displayName: 'Ayşe Şahin', role: 'APPROVER', approvalLevel: 3 };
const deniz: UserProfile = { id: 'u-deniz', username: 'deniz', displayName: 'Deniz Yılmaz', role: 'TRADER', approvalLevel: null };

/** What a step of the first login answers: the token to go on with, and the step that is next, if any. */
const answerOf = (user: UserProfile, fields: Partial<LoginResponse> = {}): LoginResponse => ({
  accessToken: 'next-token', tokenType: 'Bearer', expiresAt: '2026-11-06T10:00:00Z', user, ...fields
});

/** The one-time password the admin handed over, and the password the person chooses. */
const ONE_TIME = 'k7mq-2xte-p9rw';
const CHOSEN = 'Yeni şifrem 2026';

describe('SetupPage', () => {
  let backend: HttpTestingController;

  /** The app as a page load finds it: nothing but the session storage to go on. */
  function configure(): void {
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(withInterceptors([authInterceptor])), provideHttpClientTesting()]
    });
    backend = TestBed.inject(HttpTestingController);
  }

  beforeEach(() => {
    localStorage.setItem('mlas.lang', 'tr');
    sessionStorage.clear();
    // a browser that gives a clipboard, as every address that is secure does
    Object.defineProperty(navigator, 'clipboard', { configurable: true, value: { writeText: vi.fn().mockResolvedValue(undefined) } });
    configure();
  });

  afterEach(() => {
    try {
      backend.verify();
    } finally {
      // a test that left a call open fails once, and does not leave the module to fail the tests after it
      TestBed.resetTestingModule();
      vi.unstubAllGlobals();
      delete (navigator as { clipboard?: unknown }).clipboard;
      window.getSelection()?.removeAllRanges();
      sessionStorage.clear();
    }
  });

  const { call } = onBackend(() => backend);
  const auth = () => TestBed.inject(Auth);
  const home = () => vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);

  /** Signs in as {@code user}, who has {@code setup} to take, as the login leaves the session in the browser. */
  function signIn(user: UserProfile, setup: SetupStep, token = 'setup-token'): void {
    sessionStorage.setItem('mlas.token', JSON.stringify(token));
    sessionStorage.setItem('mlas.user', JSON.stringify(user));
    sessionStorage.setItem('mlas.setup', JSON.stringify(setup));
  }

  function render(): ComponentFixture<SetupPage> {
    const fixture = TestBed.createComponent(SetupPage);
    fixture.detectChanges();
    return fixture;
  }

  const submitOf = (fixture: ComponentFixture<unknown>) => el(fixture).querySelector('button[type="submit"]') as HTMLButtonElement;

  /** Types what a person types into the three boxes; the repeat is the new password again unless it is given. */
  function fillPassword(fixture: ComponentFixture<unknown>, current: string, next: string, repeat = next): void {
    type(fixture, 'pw-current', current);
    type(fixture, 'pw-new', next);
    type(fixture, 'pw-repeat', repeat);
  }

  /** Types the three boxes and presses the button. */
  function setPassword(fixture: ComponentFixture<unknown>, current: string, next: string, repeat = next): void {
    fillPassword(fixture, current, next, repeat);
    click(fixture, submitOf(fixture));
  }

  /** The password step of {@code user}, filled in right, and its answer. */
  async function takePasswordStep(fixture: ComponentFixture<unknown>, response: LoginResponse): Promise<void> {
    setPassword(fixture, ONE_TIME, CHOSEN);
    await answer(call('POST', PASSWORD), response);
    await show(fixture);
  }

  /** The phone step of an approver, with the key the server gave. */
  async function startCodeStep(user = ayse): Promise<ComponentFixture<SetupPage>> {
    signIn(user, 'CODE');
    const fixture = render();
    call('POST', CODE_SETUP).flush({ key: KEY, uri: URI });
    await show(fixture);
    return fixture;
  }

  /** Types the six digits of a code and presses the button; the server's answer is the test's to give. */
  function linkWith(fixture: ComponentFixture<unknown>, code: string): TestRequest {
    type(fixture, 'setup-code', code);
    click(fixture, submitOf(fixture));
    return call('POST', CODE_CONFIRM);
  }

  /** The server says how the installation runs, as it does when the app starts. */
  async function configureDemo(demo: boolean): Promise<void> {
    const loaded = TestBed.inject(AppConfig).load();
    backend.expectOne(CONFIG).flush({ demo });
    await loaded;
  }

  /** Everything the browser keeps beyond the page. */
  function stored(): string {
    const all: string[] = [];
    for (const storage of [sessionStorage, localStorage]) {
      for (let i = 0; i < storage.length; i++) all.push(`${storage.key(i)}=${storage.getItem(storage.key(i)!)}`);
    }
    return all.join('\n');
  }

  describe('the password step', () => {
    beforeEach(() => signIn(deniz, 'PASSWORD'));

    it('is the only step for someone whose first login starts with a password', () => {
      const fixture = render();

      expect(text(el(fixture).querySelector('h1'))).toBe('Şifrenizi belirleyin');
      expect(labelsIn(el(fixture))).toEqual(['Mevcut şifre', 'Yeni şifre', 'Yeni şifre (tekrar)']);
      expect(buttonsIn(el(fixture))).toEqual(['Şifreyi belirle']);
      expect(el(fixture).querySelector('svg, g-code-field')).toBeNull();
      backend.expectNone(CODE_SETUP);
    });

    it('speaks English when the interface does', () => {
      localStorage.setItem('mlas.lang', 'en');
      const fixture = render();

      expect(text(el(fixture).querySelector('h1'))).toBe('Choose your password');
      expect(labelsIn(el(fixture))).toEqual(['Current password', 'New password', 'New password (repeat)']);
      expect(buttonsIn(el(fixture))).toEqual(['Set password']);
    });

    it('masks the three boxes and tells a password manager which is which', () => {
      const fixture = render();

      const boxes = ['pw-current', 'pw-new', 'pw-repeat'].map(id => field(fixture, id));
      expect(boxes.map(box => box.type)).toEqual(['password', 'password', 'password']);
      expect(boxes.map(box => box.getAttribute('autocomplete'))).toEqual(['current-password', 'new-password', 'new-password']);
    });

    it('puts the cursor in the first box', async () => {
      const fixture = render();
      await show(fixture);

      expect(document.activeElement).toBe(field(fixture, 'pw-current'));
    });

    it('checks nothing until the first try, and then shows what is wrong under each box, pointed at, with the cursor in the first', () => {
      const fixture = render();
      fillPassword(fixture, '', 'kisa', 'baska');
      expect(messagesIn(el(fixture))).toEqual([]);

      click(fixture, submitOf(fixture));

      expect(messagesIn(el(fixture))).toEqual(['Mevcut şifrenizi girin.', 'Yeni şifre en az 10 karakter olmalı.', 'Şifreler aynı değil.']);
      expect(['pw-current', 'pw-new', 'pw-repeat'].map(id => field(fixture, id).getAttribute('aria-invalid'))).toEqual(['true', 'true', 'true']);
      expect(['pw-current', 'pw-new', 'pw-repeat'].map(id => field(fixture, id).getAttribute('aria-describedby')))
        .toEqual(['pw-current-err', 'pw-new-err', 'pw-repeat-err']);
      expect(document.activeElement).toBe(field(fixture, 'pw-current'));
      backend.expectNone(PASSWORD);
    });

    it('takes what is wrong away as soon as it is right', () => {
      const fixture = render();
      setPassword(fixture, ONE_TIME, 'kisa');
      expect(messagesIn(el(fixture))).toEqual(['Yeni şifre en az 10 karakter olmalı.']);

      type(fixture, 'pw-new', CHOSEN);

      expect(messagesIn(el(fixture))).toEqual(['Şifreler aynı değil.']);
      type(fixture, 'pw-repeat', CHOSEN);
      expect(messagesIn(el(fixture))).toEqual([]);
      expect(field(fixture, 'pw-new').getAttribute('aria-invalid')).toBeNull();
    });

    it('refuses a new password of 9 characters and sends nothing', () => {
      const fixture = render();

      setPassword(fixture, ONE_TIME, '123456789');

      expect(messagesIn(el(fixture))).toEqual(['Yeni şifre en az 10 karakter olmalı.']);
      expect(document.activeElement).toBe(field(fixture, 'pw-new'));
      backend.expectNone(PASSWORD);
    });

    it('refuses a repeat that is not the new password', () => {
      const fixture = render();

      setPassword(fixture, ONE_TIME, CHOSEN, `${CHOSEN}!`);

      expect(messagesIn(el(fixture))).toEqual(['Şifreler aynı değil.']);
      expect(field(fixture, 'pw-repeat').getAttribute('aria-invalid')).toBe('true');
      expect(document.activeElement).toBe(field(fixture, 'pw-repeat'));
      backend.expectNone(PASSWORD);
    });

    it('refuses a new password that is the current one, which the server would turn down', () => {
      const fixture = render();

      setPassword(fixture, 'bu-ayni-sifre-1', 'bu-ayni-sifre-1');

      expect(messagesIn(el(fixture))).toEqual(['Yeni şifre mevcut şifreden farklı olmalı.']);
      expect(document.activeElement).toBe(field(fixture, 'pw-new'));
      backend.expectNone(PASSWORD);
    });

    /** The server's `@NotBlank` is Java's `isBlank`: only white space as `Character.isWhitespace` knows it, which is not what JavaScript's `trim` takes off. */
    describe.each<[string, string, boolean]>([
      ['nothing', '', true],
      ['spaces', '   ', true],
      ['a tab and a line break', '\t\n', true],
      ['an ideographic space and an em space', '\u3000\u2003', true],
      ['a control that Java counts as white space', '\u001f', true],
      ['a no-break space, which is no white space to Java', '\u00a0', false],
      ['a figure space, which is none either', '\u2007', false],
      ['a letter between spaces', ' a ', false]
    ])('a current password of %s', (_, current, blank) => {
      it(blank ? 'is asked for again, and nothing is sent' : 'is sent', async () => {
        home();
        const fixture = render();

        setPassword(fixture, current, CHOSEN);

        if (blank) {
          expect(messagesIn(el(fixture))).toEqual(['Mevcut şifrenizi girin.']);
          expect(document.activeElement).toBe(field(fixture, 'pw-current'));
          backend.expectNone(PASSWORD);
        } else {
          expect(messagesIn(el(fixture))).toEqual([]);
          const request = call('POST', PASSWORD);
          expect(request.request.body.current).toBe(current);
          await answer(request, answerOf(deniz));
        }
      });
    });

    /**
     * The server counts a password as Java does: its length in the units of UTF-16 (at least 10), and the bytes of its UTF-8
     * (at most 72), where a letter such as ş takes two, a euro sign three, a character such as an emoji four, and half of a
     * pair that makes one (which nobody types) one.
     */
    describe.each<[string, string, boolean]>([
      ['9 characters', 'abcdefgh1', false],
      ['10 characters', 'abcdefgh12', true],
      ['10 units of UTF-16, as 5 emoji are', '😀'.repeat(5), true],
      ['72 letters of ASCII', 'a'.repeat(72), true],
      ['73 letters of ASCII', 'a'.repeat(73), false],
      ['36 Turkish letters, which are 72 bytes', 'ş'.repeat(36), true],
      ['37 Turkish letters, which are 74', 'ş'.repeat(37), false],
      ['24 euro signs, which are 72 bytes', '€'.repeat(24), true],
      ['25 euro signs, which are 75', '€'.repeat(25), false],
      ['18 emoji, which are 72 bytes', '😀'.repeat(18), true],
      ['19 emoji, which are 76', '😀'.repeat(19), false],
      ['71 letters and half of a pair, which Java counts as 72 bytes', `${'a'.repeat(71)}\ud800`, true],
      ['72 letters and half of a pair, which are 73', `${'a'.repeat(72)}\udc00`, false],
      ['a letter and a pair that is the wrong way round, one byte each', `${'a'.repeat(70)}\udc00\ud800`, true]
    ])('a new password of %s', (_, next, taken) => {
      it(taken ? 'is sent' : 'is turned back', async () => {
        home();
        const fixture = render();

        setPassword(fixture, ONE_TIME, next);

        if (taken) {
          expect(messagesIn(el(fixture))).toEqual([]);
          const request = call('POST', PASSWORD);
          expect(request.request.body.password).toBe(next);
          await answer(request, answerOf(deniz));
        } else {
          expect(messagesIn(el(fixture)).length).toBe(1);
          backend.expectNone(PASSWORD);
        }
      });
    });

    it('says why a password of too many bytes is turned back: they are not characters', () => {
      const fixture = render();

      setPassword(fixture, ONE_TIME, 'ş'.repeat(37));

      expect(messagesIn(el(fixture))).toEqual(['Yeni şifre en fazla 72 bayt olabilir (ç, ş gibi harfler 2 bayt sayılır).']);
    });

    it('sends the two passwords as they were typed, spaces and all', async () => {
      home();
      const fixture = render();

      setPassword(fixture, ' ilk şifre ', ' yeni şifre 2026 ');

      const request = call('POST', PASSWORD);
      expect(request.request.body).toEqual({ current: ' ilk şifre ', password: ' yeni şifre 2026 ' });
      await answer(request, answerOf(deniz));
    });

    it('takes the token of the answer at once: the one it was sent with ends with the change', async () => {
      signIn(ayse, 'PASSWORD', 'token-of-the-login');
      const fixture = render();

      setPassword(fixture, ONE_TIME, CHOSEN);
      const request = call('POST', PASSWORD);
      expect(request.request.headers.get('Authorization')).toBe('Bearer token-of-the-login');
      await answer(request, answerOf(ayse, { accessToken: 'token-of-the-phone-step', setup: 'CODE' }));

      expect(auth().token()).toBe('token-of-the-phone-step');
      expect(auth().setup()).toBe('CODE');
      expect(sessionStorage.getItem('mlas.token')).toBe('"token-of-the-phone-step"');
      expect(sessionStorage.getItem('mlas.setup')).toBe('"CODE"');
      await show(fixture);
      // the phone step asks as soon as it is there, and with the token that came, not the one that ended
      const key = call('POST', CODE_SETUP);
      expect(key.request.headers.get('Authorization')).toBe('Bearer token-of-the-phone-step');
      key.flush({ key: KEY, uri: URI });
    });

    it('goes on to the phone for an approver, and the password step is gone', async () => {
      signIn(ayse, 'PASSWORD');
      const fixture = render();

      await takePasswordStep(fixture, answerOf(ayse, { setup: 'CODE' }));

      expect(text(el(fixture).querySelector('h1'))).toBe('Telefonunuzu bağlayın');
      expect(el(fixture).querySelector('input[type="password"]')).toBeNull();
      call('POST', CODE_SETUP).flush({ key: KEY, uri: URI });
    });

    it('goes home for a trader, who has no phone to link, and asks for no key', async () => {
      const navigate = home();
      const fixture = render();

      await takePasswordStep(fixture, answerOf(deniz));

      expect(auth().setup()).toBeNull();
      await vi.waitFor(() => expect(navigate).toHaveBeenCalledWith('/orders'));
      expect(navigate).toHaveBeenCalledTimes(1);
      expect(el(fixture).querySelector('input')).toBeNull();
      backend.expectNone(CODE_SETUP);
    });

    it('says a wrong current password in the words of the app, under that box, with the cursor in it', async () => {
      const fixture = render();
      setPassword(fixture, 'yanlis-sifre-1', CHOSEN);

      await answer(call('POST', PASSWORD), { reason: 'WRONG_PASSWORD', detail: 'The current password is wrong.' }, FORBIDDEN);
      await show(fixture);

      expect(messagesIn(el(fixture))).toEqual(['Mevcut şifre hatalı.']);
      expect(alerts(el(fixture))).toEqual([]);
      expect(el(fixture).textContent).not.toContain('The current password');
      expect(field(fixture, 'pw-current').getAttribute('aria-invalid')).toBe('true');
      expect(document.activeElement).toBe(field(fixture, 'pw-current'));
      expect(auth().token()).toBe('setup-token');
      expect(auth().setup()).toBe('PASSWORD');
    });

    it('lets the person try again: the message goes with the password that was turned down, and the same one is not sent twice by mistake', async () => {
      const fixture = render();
      setPassword(fixture, 'yanlis-sifre-1', CHOSEN);
      await answer(call('POST', PASSWORD), { reason: 'WRONG_PASSWORD' }, FORBIDDEN);
      await show(fixture);

      // the same one again is wrong without asking
      click(fixture, submitOf(fixture));
      expect(messagesIn(el(fixture))).toEqual(['Mevcut şifre hatalı.']);
      backend.expectNone(PASSWORD);

      type(fixture, 'pw-current', ONE_TIME);
      expect(messagesIn(el(fixture))).toEqual([]);
      home();
      click(fixture, submitOf(fixture));
      const retry = call('POST', PASSWORD);
      expect(retry.request.body).toEqual({ current: ONE_TIME, password: CHOSEN });
      await answer(retry, answerOf(deniz));
    });

    it('tells a 400 in the general words of the app and never in the server\'s', async () => {
      const fixture = render();
      setPassword(fixture, ONE_TIME, CHOSEN);

      await answer(call('POST', PASSWORD), { detail: 'The new password must differ from the current one.' }, BAD_REQUEST);
      await show(fixture);

      expect(alerts(el(fixture))).toEqual(['Şifre belirlenemedi.']);
      expect(el(fixture).textContent).not.toContain('must differ');
    });

    it('tells the demo\'s refusal, and any other failure, in the words of the app', async () => {
      const fixture = render();
      setPassword(fixture, ONE_TIME, CHOSEN);
      await answer(call('POST', PASSWORD), { reason: 'DEMO_DATA', detail: 'Not available with the demo data.' }, CONFLICT);
      await show(fixture);
      expect(alerts(el(fixture))).toEqual(['Demo verisi açıkken bu işlem yapılamaz.']);

      click(fixture, submitOf(fixture));
      await answer(call('POST', PASSWORD), null, FAILED);
      await show(fixture);
      expect(alerts(el(fixture))).toEqual(['Şifre belirlenemedi.']);
    });

    it('sends one call at a time: a second press while the first is on its way does nothing', async () => {
      const fixture = render();
      fillPassword(fixture, ONE_TIME, CHOSEN);
      const button = submitOf(fixture);

      button.click();
      button.click();
      fixture.detectChanges();

      expect(button.disabled).toBe(true);
      expect(button.getAttribute('aria-busy')).toBe('true');
      home();
      await answer(call('POST', PASSWORD), answerOf(deniz));
    });

    it('leaves the words to the login page when the server says nobody can log in: the session ends', async () => {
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

    it('does not bring back a session that the person ended while the password was on its way', async () => {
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

  describe('the phone step', () => {
    it('asks for the key once, as it is entered, and says that it is loading until the key comes', async () => {
      signIn(ayse, 'CODE');
      const fixture = render();
      expect(text(el(fixture).querySelector('h1'))).toBe('Telefonunuzu bağlayın');
      expect(text(el(fixture))).toContain('Yükleniyor');
      expect(el(fixture).querySelector('svg, g-secret-once, g-code-field')).toBeNull();

      call('POST', CODE_SETUP).flush({ key: KEY, uri: URI });
      await show(fixture);
      fixture.detectChanges();
      await show(fixture);

      expect(text(el(fixture))).not.toContain('Yükleniyor');
      backend.expectNone(CODE_SETUP);
    });

    it('shows the key in groups of four, to be copied, with a name', async () => {
      const fixture = await startCodeStep();

      const key = el(fixture).querySelector('g-secret-once [role="textbox"]') as HTMLElement;
      expect(text(key)).toBe(KEY);
      expect(key.getAttribute('aria-label')).toBe('Kurulum anahtarı');
      expect(text(key)).toMatch(/^([A-Z2-7]{4} )+[A-Z2-7]{1,4}$/);
      const copy = buttonIn(el(fixture), 'Kopyala')!;
      expect(text(copy)).toBe('Kopyala Kurulum anahtarı');
      click(fixture, copy);
      await show(fixture);
      expect(navigator.clipboard.writeText).toHaveBeenCalledWith(KEY);
    });

    it('speaks English when the interface does', async () => {
      localStorage.setItem('mlas.lang', 'en');
      const fixture = await startCodeStep();

      expect(text(el(fixture).querySelector('h1'))).toBe('Link your phone');
      expect(el(fixture).querySelector('svg')?.getAttribute('aria-label')).toBe('QR code');
      expect(text(el(fixture).querySelector('a.open'))).toBe('Open in the app');
      expect(el(fixture).querySelector('g-secret-once [role="textbox"]')?.getAttribute('aria-label')).toBe('Setup key');
      expect(labelsIn(el(fixture))).toEqual(['One-time code']);
      expect(buttonsIn(el(fixture))).toContain('Link phone');
    });

    it('offers the link that a phone opens in its authenticator, for whoever sets up on the phone itself', async () => {
      const fixture = await startCodeStep();

      const link = el(fixture).querySelector('a.open') as HTMLAnchorElement;
      expect(text(link)).toBe('Uygulamada aç');
      expect(link.getAttribute('href')).toBe(URI);
    });

    describe('the QR code', () => {
      /** The modules a path draws, as `row,column`, once for each time it draws one: a run is `M x y h n v1 h-n z`, x across and y down. */
      function drawn(path: string): string[] {
        const cells: string[] = [];
        for (const [, x, y, run] of path.matchAll(/M(-?\d+)[ ,](-?\d+)h(\d+)/g)) {
          for (let i = 0; i < Number(run); i++) cells.push(`${y},${Number(x) + i}`);
        }
        return cells;
      }

      /** What the library makes of a text, at the level of error correction that the page uses. */
      function made(link: string): { size: number; dark: Set<string> } {
        const qr = qrcode(0, 'M');
        qr.addData(link);
        qr.make();
        const dark = new Set<string>();
        for (let row = 0; row < qr.getModuleCount(); row++) {
          for (let col = 0; col < qr.getModuleCount(); col++) if (qr.isDark(row, col)) dark.add(`${row},${col}`);
        }
        return { size: qr.getModuleCount(), dark };
      }

      const FINDER = ['1111111', '1000001', '1011101', '1011101', '1011101', '1000001', '1111111'];
      /** Whether the 7 by 7 square that every QR code has in three of its corners is at {@code row}, {@code col}. */
      const hasFinder = (dark: Set<string>, row: number, col: number) =>
        FINDER.every((line, r) => [...line].every((bit, c) => dark.has(`${row + r},${col + c}`) === (bit === '1')));

      const svgOf = (fixture: ComponentFixture<unknown>) => el(fixture).querySelector('svg') as SVGSVGElement;
      const pathOf = (fixture: ComponentFixture<unknown>) => svgOf(fixture).querySelector('path')!.getAttribute('d')!;

      it('is an image with a name, which is all of it that a reader of the screen needs', async () => {
        const fixture = await startCodeStep();

        const svg = svgOf(fixture);
        expect(svg.getAttribute('role')).toBe('img');
        expect(svg.getAttribute('aria-label')).toBe('QR kodu');
        expect(svg.querySelectorAll('path').length).toBe(1);
      });

      it('shows the modules that the library makes of the link, the rows down and the columns across, in a quiet zone of four', async () => {
        const fixture = await startCodeStep();

        const expected = made(URI);
        const side = expected.size + 8;
        expect(svgOf(fixture).getAttribute('viewBox')).toBe(`-4 -4 ${side} ${side}`);
        const cells = drawn(pathOf(fixture));
        expect(new Set(cells)).toEqual(expected.dark);
        // a module is drawn once: the path is a run for each stretch of them, and not a run for each of them
        expect(cells.length).toBe(expected.dark.size);
      });

      it('is a QR code: the square of three corners that scanners look for is there, and only there', async () => {
        const fixture = await startCodeStep();

        const { size } = made(URI);
        const dark = new Set(drawn(pathOf(fixture)));
        expect(hasFinder(dark, 0, 0)).toBe(true);
        expect(hasFinder(dark, 0, size - 7)).toBe(true);
        expect(hasFinder(dark, size - 7, 0)).toBe(true);
        expect(hasFinder(dark, size - 7, size - 7)).toBe(false);
      });

      it('is of the link the server gave, and of no other', async () => {
        const fixture = await startCodeStep();
        const first = pathOf(fixture);
        TestBed.resetTestingModule();
        sessionStorage.clear();
        configure();
        signIn(ayse, 'CODE');
        const other = render();
        call('POST', CODE_SETUP).flush({ key: OTHER_KEY, uri: OTHER_URI });
        await show(other);

        expect(pathOf(other)).not.toBe(first);
        expect(new Set(drawn(pathOf(other)))).toEqual(made(OTHER_URI).dark);
      });

      it('has a light ground of its own, so that the quiet zone is light whatever it sits on', async () => {
        const fixture = await startCodeStep();

        const ground = svgOf(fixture).querySelector('rect')!;
        const side = made(URI).size + 8;
        expect([ground.getAttribute('x'), ground.getAttribute('y'), ground.getAttribute('width'), ground.getAttribute('height')])
          .toEqual(['-4', '-4', String(side), String(side)]);
      });
    });

    it('has no demo code beside the box, and asks for none: where there is a setup there is no demo', async () => {
      signIn(ayse, 'CODE');
      await configureDemo(false);
      const fixture = await startCodeStep();

      expect(el(fixture).querySelector('g-code-field .demo')).toBeNull();
      expect(text(el(fixture))).not.toMatch(/Demo kodu|demo kodu/);
      backend.expectNone(DEMO_CODE);
    });

    it('takes a code as it is shown: digits, with spaces ignored, six of them', async () => {
      const fixture = await startCodeStep();
      const button = submitOf(fixture);
      expect(button.disabled).toBe(true);

      type(fixture, 'setup-code', '48291');
      expect(button.disabled).toBe(true);
      type(fixture, 'setup-code', '482 913');

      expect(field(fixture, 'setup-code').value).toBe('482913');
      expect(button.disabled).toBe(false);
      expect(text(button)).toBe('Telefonu bağla');
    });

    it('sends nothing for a code of fewer than six digits, however the form is submitted', async () => {
      const fixture = await startCodeStep();
      type(fixture, 'setup-code', '48291');

      (el(fixture).querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit', { cancelable: true }));
      fixture.detectChanges();

      backend.expectNone(CODE_CONFIRM);
    });

    it('sends the six digits, takes the token with the roles at once and goes home, leaving nothing of the key on the screen or in the browser', async () => {
      const navigate = home();
      const fixture = await startCodeStep();

      const request = linkWith(fixture, '482 913');
      expect(request.request.body).toEqual({ code: '482913' });
      expect(request.request.headers.get('Authorization')).toBe('Bearer setup-token');
      request.flush(answerOf(ayse, { accessToken: 'token-with-the-roles' }));
      await show(fixture);

      expect(auth().token()).toBe('token-with-the-roles');
      expect(auth().setup()).toBeNull();
      await vi.waitFor(() => expect(navigate).toHaveBeenCalledWith('/approvals'));
      expect(el(fixture).querySelector('svg, a, g-secret-once, input, form')).toBeNull();
      for (const secret of [KEY, KEY.replaceAll(' ', ''), URI, '482913', '482 913']) {
        expect(el(fixture).innerHTML).not.toContain(secret);
        expect(stored()).not.toContain(secret);
      }
    });

    it('says a refused code in the words of the app, empties the box and puts the cursor back in it', async () => {
      const fixture = await startCodeStep();

      await answer(linkWith(fixture, '111111'), { reason: 'CODE_REFUSED', detail: 'The one-time code was not accepted' }, FORBIDDEN);
      await show(fixture);

      expect(alerts(el(fixture))).toEqual(['Kod kabul edilmedi.']);
      expect(el(fixture).textContent).not.toContain('one-time code');
      expect(field(fixture, 'setup-code').value).toBe('');
      expect(field(fixture, 'setup-code').getAttribute('aria-invalid')).toBe('true');
      expect(field(fixture, 'setup-code').getAttribute('aria-describedby')).toBe('setup-code-error');
      expect(document.activeElement).toBe(field(fixture, 'setup-code'));
      expect(auth().token()).toBe('setup-token');
      expect(auth().setup()).toBe('CODE');
      // the key is the same, and so is the screen: the person types the next code
      expect(el(fixture).querySelector('g-secret-once [role="textbox"]')?.textContent?.trim()).toBe(KEY);
    });

    it('says a lock in the words of the app, and keeps what was typed', async () => {
      const fixture = await startCodeStep();

      await answer(linkWith(fixture, '482913'), { reason: 'CODE_LOCKED', detail: 'Too many wrong one-time codes in a row' }, TOO_MANY);
      await show(fixture);

      expect(alerts(el(fixture))).toEqual(['Çok sayıda hatalı kod girildi. 5 dakika sonra yeniden deneyin.']);
      expect(field(fixture, 'setup-code').value).toBe('482913');
      expect(document.activeElement).toBe(field(fixture, 'setup-code'));
      expect(el(fixture).textContent).not.toContain('Too many');
    });

    it('takes the next code after a refusal, and the first right one is the end', async () => {
      const navigate = home();
      const fixture = await startCodeStep();
      await answer(linkWith(fixture, '111111'), { reason: 'CODE_REFUSED' }, FORBIDDEN);
      await show(fixture);
      expect(alerts(el(fixture))).toEqual(['Kod kabul edilmedi.']);

      const second = linkWith(fixture, '222222');
      // while the next one is on its way the words about the last are gone, and so is the mark on the box
      expect(alerts(el(fixture))).toEqual([]);
      expect(field(fixture, 'setup-code').getAttribute('aria-invalid')).toBe('false');
      await answer(second, answerOf(ayse, { accessToken: 'token-with-the-roles' }));
      await show(fixture);

      expect(auth().token()).toBe('token-with-the-roles');
      await vi.waitFor(() => expect(navigate).toHaveBeenCalledWith('/approvals'));
    });

    it('tells any other failure of the confirmation in the general words, a refusal of the role in its own, and never in the server\'s', async () => {
      const fixture = await startCodeStep();
      await answer(linkWith(fixture, '482913'), null, FAILED);
      await show(fixture);
      expect(alerts(el(fixture))).toEqual(['Telefon bağlanamadı.']);

      const again = linkWith(fixture, '482913');
      // while the next try is on its way the words about the last are gone
      expect(alerts(el(fixture))).toEqual([]);
      await answer(again, { detail: 'A code is needed.' }, BAD_REQUEST);
      await show(fixture);
      expect(alerts(el(fixture))).toEqual(['Telefon bağlanamadı.']);

      await answer(linkWith(fixture, '482913'), { reason: 'CODE_NOT_FOR_ROLE', detail: 'Only approvers and admins link a phone.' }, CONFLICT);
      await show(fixture);
      expect(alerts(el(fixture))).toEqual(['Bu rolün bağlı telefonu yok.']);
      expect(el(fixture).textContent).not.toContain('approvers');
    });

    it('sends one call at a time: a second press while the first is on its way does nothing', async () => {
      home();
      const fixture = await startCodeStep();
      type(fixture, 'setup-code', '482913');
      const button = submitOf(fixture);

      button.click();
      button.click();
      fixture.detectChanges();

      expect(button.disabled).toBe(true);
      expect(button.getAttribute('aria-busy')).toBe('true');
      await answer(call('POST', CODE_CONFIRM), answerOf(ayse));
    });

    it('leaves the words to the login page when the server says nobody can log in: the session ends', async () => {
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
      const fixture = await startCodeStep();

      await answer(linkWith(fixture, '482913'), { reason: 'NO_ACCOUNT' }, UNAUTHORIZED);
      await show(fixture);

      expect(auth().token()).toBeNull();
      expect(navigate).toHaveBeenCalledWith(['/login'], { queryParams: { reason: 'expired' } });
      expect(alerts(el(fixture))).toEqual([]);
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

    it('puts the cursor on the step, where a person arriving hears what it is, and not in the box, which would hide the QR code behind a keyboard on a phone', async () => {
      const fixture = await startCodeStep();

      expect(document.activeElement).toBe(el(fixture).querySelector('h1'));
    });

    describe('when the key cannot be had', () => {
      it('says so, with a button to try again, and no QR code, key or box', async () => {
        signIn(ayse, 'CODE');
        const fixture = render();

        await answer(call('POST', CODE_SETUP), null, FAILED);
        await show(fixture);

        expect(alerts(el(fixture))).toEqual(['Kurulum anahtarı alınamadı. Tekrar dene']);
        expect(el(fixture).querySelector('svg, g-secret-once, g-code-field, form')).toBeNull();
      });

      it('asks again when the button is pressed, and then shows the key', async () => {
        signIn(ayse, 'CODE');
        const fixture = render();
        await answer(call('POST', CODE_SETUP), null, FAILED);
        await show(fixture);

        click(fixture, buttonIn(el(fixture), 'Tekrar dene'));
        // while the new call is on its way the old failure is gone, and so is the button: it cannot be pressed twice, for each press makes a new key
        expect(alerts(el(fixture))).toEqual([]);
        expect(buttonIn(el(fixture), 'Tekrar dene')).toBeUndefined();
        expect(text(el(fixture))).toContain('Yükleniyor');
        call('POST', CODE_SETUP).flush({ key: KEY, uri: URI });
        await show(fixture);

        expect(alerts(el(fixture))).toEqual([]);
        expect(text(el(fixture).querySelector('g-secret-once [role="textbox"]'))).toBe(KEY);
      });

      it('says that a phone is linked already, in the words of the app, for a person whose session is out of date', async () => {
        signIn(ayse, 'CODE');
        const fixture = render();

        await answer(call('POST', CODE_SETUP), { reason: 'CODE_LINKED', detail: 'A phone is linked already.' }, CONFLICT);
        await show(fixture);

        expect(alerts(el(fixture))[0]).toContain('Telefonunuz zaten bağlı. Yeniden giriş yapın.');
        expect(el(fixture).textContent).not.toContain('A phone is linked');
        expect(el(fixture).querySelector('svg, g-secret-once')).toBeNull();
      });

      it('says a setup that was started elsewhere in the words of the app', async () => {
        signIn(ayse, 'CODE');
        const fixture = render();

        await answer(call('POST', CODE_SETUP), { reason: 'CODE_SETUP_RACE' }, CONFLICT);
        await show(fixture);

        expect(alerts(el(fixture))[0]).toContain('Kurulum başka bir yerde başlatıldı.');
      });

      it('leaves the words to the login page when the server says nobody can log in: the session ends', async () => {
        const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
        signIn(ayse, 'CODE');
        const fixture = render();

        await answer(call('POST', CODE_SETUP), { reason: 'NO_ACCOUNT' }, UNAUTHORIZED);
        await show(fixture);

        expect(auth().token()).toBeNull();
        expect(navigate).toHaveBeenCalledWith(['/login'], { queryParams: { reason: 'expired' } });
        expect(alerts(el(fixture))).toEqual([]);
      });
    });
  });

  describe('a reload in the middle of the first login', () => {
    it('goes on with the step that is left, with nothing but the session to go on: the password step again, and a new key for the phone', async () => {
      signIn(ayse, 'PASSWORD');
      await takePasswordStep(render(), answerOf(ayse, { accessToken: 'token-of-the-phone-step', setup: 'CODE' }));
      call('POST', CODE_SETUP).flush({ key: KEY, uri: URI });

      TestBed.resetTestingModule();
      configure();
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
      configure();
      const reloaded = render();

      expect(text(el(reloaded).querySelector('h1'))).toBe('Şifrenizi belirleyin');
      expect(['pw-current', 'pw-new', 'pw-repeat'].map(id => field(reloaded, id).value)).toEqual(['', '', '']);
      expect(stored()).not.toContain(CHOSEN);
    });
  });

  /**
   * The page takes a step away as soon as the answer is taken. Each step also takes what it holds off its own screen, so that
   * nothing depends on the page for that: here the step is mounted alone, and stays when it has had its answer.
   */
  describe('a step that is not taken away when it is done', () => {
    it('has no password left in its boxes, and nothing to say of them, once the answer is taken', async () => {
      signIn(ayse, 'PASSWORD');
      const fixture = TestBed.createComponent(PasswordStep);
      fixture.detectChanges();
      setPassword(fixture, ONE_TIME, CHOSEN);

      await answer(call('POST', PASSWORD), answerOf(ayse, { setup: 'CODE' }));
      await show(fixture);

      expect(['pw-current', 'pw-new', 'pw-repeat'].map(id => field(fixture, id).value)).toEqual(['', '', '']);
      expect(messagesIn(el(fixture))).toEqual([]);
    });

    it('has no key, link, QR code or code on its screen once the phone is linked', async () => {
      signIn(ayse, 'CODE');
      const fixture = TestBed.createComponent(CodeStep);
      fixture.detectChanges();
      call('POST', CODE_SETUP).flush({ key: KEY, uri: URI });
      await show(fixture);

      await answer(linkWith(fixture, '482913'), answerOf(ayse));
      await show(fixture);

      expect(el(fixture).querySelector('svg, a, g-secret-once, g-code-field, input, form')).toBeNull();
      for (const secret of [KEY, KEY.replaceAll(' ', ''), URI, '482913']) expect(el(fixture).innerHTML).not.toContain(secret);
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
    });

    it('is where every other screen sends a person with a step to take', async () => {
      const harness = await open(deniz, 'PASSWORD', '/orders');

      expect(TestBed.inject(Router).url).toBe('/setup');
      expect(text(cover(harness).querySelector('main h1'))).toBe('Şifrenizi belirleyin');
    });

    it('is not for a visitor, who goes to the login page', async () => {
      await RouterTestingHarness.create('/setup');

      expect(TestBed.inject(Router).url).toBe('/login');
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
