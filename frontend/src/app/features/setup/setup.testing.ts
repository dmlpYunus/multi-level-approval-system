import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { vi } from 'vitest';

import { LoginResponse, SetupStep, UserProfile } from '../../api/models';
import { authInterceptor } from '../../core/auth/auth.interceptor';
import { Auth } from '../../core/auth/auth.service';
import { answer, click, el, onBackend, show, type } from '../../ui/page.testing';

/**
 * What the specs of the first login (the page, and each of its two steps) do alike: the calls and the answers of the server,
 * a person who is signed in with a step left to take, the app as a page load finds it, what the browser keeps, and the boxes
 * of both steps. A spec takes what it uses; what is its own (what it renders, what it checks of it) stays in the spec.
 */

export const PASSWORD = '/api/auth/password';
export const CODE_SETUP = '/api/auth/code/setup';
export const CODE_CONFIRM = '/api/auth/code/confirm';
export const CONFIG = '/api/config';
export const DEMO_CODE = '/api/auth/code/demo';
export const FORBIDDEN = { status: 403, statusText: 'Forbidden' };
export const CONFLICT = { status: 409, statusText: 'Conflict' };
export const TOO_MANY = { status: 429, statusText: 'Too Many Requests' };
export const BAD_REQUEST = { status: 400, statusText: 'Bad Request' };
export const UNAUTHORIZED = { status: 401, statusText: 'Unauthorized' };
export const FAILED = { status: 500, statusText: 'Internal Server Error' };

/** What the server gives for a phone's setup: 32 letters of Base32, in groups of four, and the same secret as a link. */
export const KEY = 'KRSX G5CT MVRX EZLU KN2X AZLS O5QX GZLM';
export const URI = 'otpauth://totp/Multi-Level%20Approval%20System:ayse.sahin?secret=KRSXG5CTMVRXEZLUKN2XAZLSO5QXGZLM&issuer=Multi-Level%20Approval%20System&algorithm=SHA1&digits=6&period=30';
export const OTHER_KEY = 'GEZD GNBV GY3T QOJQ GEZD GNBV GY3T QOJQ';
export const OTHER_URI = 'otpauth://totp/Multi-Level%20Approval%20System:burak?secret=GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ&issuer=Multi-Level%20Approval%20System&algorithm=SHA1&digits=6&period=30';

export const ayse: UserProfile = { id: 'u-ayse', username: 'ayse.sahin', displayName: 'Ayşe Şahin', role: 'APPROVER', approvalLevel: 3 };
export const deniz: UserProfile = { id: 'u-deniz', username: 'deniz', displayName: 'Deniz Yılmaz', role: 'TRADER', approvalLevel: null };

/** What a step of the first login answers: the token to go on with, and the step that is next, if any. */
export const answerOf = (user: UserProfile, fields: Partial<LoginResponse> = {}): LoginResponse => ({
  accessToken: 'next-token', tokenType: 'Bearer', expiresAt: '2026-11-06T10:00:00Z', user, ...fields
});

/** The one-time password the admin handed over, and the password the person chooses. */
export const ONE_TIME = 'k7mq-2xte-p9rw';
export const CHOSEN = 'Yeni şifrem 2026';

/**
 * The app as a page load finds it: nothing but the session storage to go on. Gives the testing backend, which the spec
 * makes again after it has reset the module, as a reload does.
 */
export function configure(): HttpTestingController {
  TestBed.configureTestingModule({
    providers: [provideRouter([]), provideHttpClient(withInterceptors([authInterceptor])), provideHttpClientTesting()]
  });
  return TestBed.inject(HttpTestingController);
}

/** Starts a spec's test: Turkish, an empty session, a browser that gives a clipboard (as every secure address does), and the app. */
export function begin(): HttpTestingController {
  localStorage.setItem('mlas.lang', 'tr');
  sessionStorage.clear();
  Object.defineProperty(navigator, 'clipboard', { configurable: true, value: { writeText: vi.fn().mockResolvedValue(undefined) } });
  return configure();
}

/** Ends it: no call may be left open, and what the test put in the browser and on the page goes. */
export function finish(backend: HttpTestingController): void {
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
}

/** Signs in as {@code user}, who has {@code setup} to take, as the login leaves the session in the browser. */
export function signIn(user: UserProfile, setup: SetupStep, token = 'setup-token'): void {
  sessionStorage.setItem('mlas.token', JSON.stringify(token));
  sessionStorage.setItem('mlas.user', JSON.stringify(user));
  sessionStorage.setItem('mlas.setup', JSON.stringify(setup));
}

export const auth = () => TestBed.inject(Auth);

/** Where the person goes when nothing is left to take: the navigation is caught, and said to have happened. */
export const home = () => vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);

/** Everything the browser keeps beyond the page. */
export function stored(): string {
  const all: string[] = [];
  for (const storage of [sessionStorage, localStorage]) {
    for (let i = 0; i < storage.length; i++) all.push(`${storage.key(i)}=${storage.getItem(storage.key(i)!)}`);
  }
  return all.join('\n');
}

export const submitOf = (fixture: ComponentFixture<unknown>) => el(fixture).querySelector('button[type="submit"]') as HTMLButtonElement;

/** Types what a person types into the three boxes; the repeat is the new password again unless it is given. */
export function fillPassword(fixture: ComponentFixture<unknown>, current: string, next: string, repeat = next): void {
  type(fixture, 'pw-current', current);
  type(fixture, 'pw-new', next);
  type(fixture, 'pw-repeat', repeat);
}

/** Types the three boxes and presses the button. */
export function setPassword(fixture: ComponentFixture<unknown>, current: string, next: string, repeat = next): void {
  fillPassword(fixture, current, next, repeat);
  click(fixture, submitOf(fixture));
}

/** The helpers that need the testing backend, for a spec to make once it has one. */
export function onSetup(backend: () => HttpTestingController) {
  const { call } = onBackend(backend);

  /** Types the six digits of a code and presses the button; the server's answer is the test's to give. */
  function linkWith(fixture: ComponentFixture<unknown>, code: string): TestRequest {
    type(fixture, 'setup-code', code);
    click(fixture, submitOf(fixture));
    return call('POST', CODE_CONFIRM);
  }

  /** The password step, filled in right, and its answer. */
  async function takePasswordStep(fixture: ComponentFixture<unknown>, response: LoginResponse): Promise<void> {
    setPassword(fixture, ONE_TIME, CHOSEN);
    await answer(call('POST', PASSWORD), response);
    await show(fixture);
  }

  return { call, linkWith, takePasswordStep };
}
