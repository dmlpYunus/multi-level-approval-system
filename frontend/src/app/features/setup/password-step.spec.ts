import { HttpTestingController } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { alerts, answer, buttonsIn, click, el, field, labelsIn, messagesIn, show, text, type, unreachable } from '../../ui/page.testing';
import { PasswordStep } from './password-step';
import { BAD_REQUEST, CHOSEN, CONFLICT, FAILED, FORBIDDEN, ONE_TIME, PASSWORD, answerOf, auth, ayse, begin, deniz, fillPassword, finish, onSetup, setPassword, signIn, submitOf } from './setup.testing';

/**
 * The first step of a first login on its own: its boxes, its checks, its call, and what the server says to it. It is mounted
 * alone, so it stays when it has had its answer, and what is seen then is what the step does itself. The page, which takes
 * the step away and shows the next one, and the cover around it have a spec of their own; so has the phone step.
 */
describe('PasswordStep', () => {
  let backend: HttpTestingController;

  beforeEach(() => {
    backend = begin();
    signIn(deniz, 'PASSWORD');
  });

  afterEach(() => finish(backend));

  const { call } = onSetup(() => backend);

  function render(): ComponentFixture<PasswordStep> {
    const fixture = TestBed.createComponent(PasswordStep);
    fixture.detectChanges();
    return fixture;
  }

  it('has a title, the three boxes with their labels, and one button', () => {
    const fixture = render();

    expect(text(el(fixture).querySelector('h1'))).toBe('Şifrenizi belirleyin');
    expect(labelsIn(el(fixture))).toEqual(['Mevcut şifre', 'Yeni şifre', 'Yeni şifre (tekrar)']);
    expect(buttonsIn(el(fixture))).toEqual(['Şifreyi belirle']);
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
    ['a tab and a vertical tab', '\t\u000b', true],
    ['an ideographic space and an em space', '\u3000\u2003', true],
    ['a control that Java counts as white space', '\u001f', true],
    ['a no-break space, which is no white space to Java', '\u00a0', false],
    ['a figure space, which is none either', '\u2007', false],
    ['a letter between spaces', ' a ', false]
  ])('a current password of %s', (_, current, blank) => {
    it(blank ? 'is asked for again, and nothing is sent' : 'is sent', async () => {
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

  const SHORT = 'Yeni şifre en az 10 karakter olmalı.';
  const LONG = 'Yeni şifre en fazla 72 bayt olabilir (ç, ş gibi harfler 2 bayt sayılır).';
  const BLANK = 'Yeni şifre yalnızca boşluk karakterlerinden oluşamaz.';

  /**
   * The server counts a password as Java does: its length in the units of UTF-16 (at least 10), and the bytes of its UTF-8
   * (at most 72), where a letter such as ş takes two, a euro sign three, a character such as an emoji four, and half of a
   * pair that makes one (which nobody types) one. Its `@NotBlank` is `isBlank`, white space as `Character.isWhitespace` knows
   * it, which is not what JavaScript's `trim` takes off. Each row is sent (null), or turned back with these words.
   */
  describe.each<[string, string, string | null]>([
    ['9 characters', 'abcdefgh1', SHORT],
    ['10 characters', 'abcdefgh12', null],
    ['10 units of UTF-16, as 5 emoji are', '😀'.repeat(5), null],
    ['72 letters of ASCII', 'a'.repeat(72), null],
    ['73 letters of ASCII', 'a'.repeat(73), LONG],
    ['36 Turkish letters, which are 72 bytes', 'ş'.repeat(36), null],
    ['37 Turkish letters, which are 74', 'ş'.repeat(37), LONG],
    ['24 euro signs, which are 72 bytes', '€'.repeat(24), null],
    ['25 euro signs, which are 75', '€'.repeat(25), LONG],
    ['18 emoji, which are 72 bytes', '😀'.repeat(18), null],
    ['19 emoji, which are 76', '😀'.repeat(19), LONG],
    ['71 letters and half of a pair, which Java counts as 72 bytes', `${'a'.repeat(71)}\ud800`, null],
    ['72 letters and half of a pair, which are 73', `${'a'.repeat(72)}\udc00`, LONG],
    ['a letter and a pair that is the wrong way round, one byte each', `${'a'.repeat(70)}\udc00\ud800`, null],
    ['9 spaces, which are too few before they are blank', ' '.repeat(9), SHORT],
    ['10 spaces', ' '.repeat(10), BLANK],
    ['80 spaces, which are blank before they are too long', ' '.repeat(80), BLANK],
    // a box takes no line break (the browser strips it from what is typed), so the controls here are a tab and a vertical tab
    ['10 tabs and vertical tabs, which Java counts as white space', '\t\u000b'.repeat(5), BLANK],
    ['10 ideographic and em spaces, which Java counts as white space', '\u3000\u2003'.repeat(5), BLANK],
    ['10 controls that Java counts as white space', '\u001f'.repeat(10), BLANK],
    ['10 no-break spaces, which are no white space to Java', '\u00a0'.repeat(10), null],
    ['10 figure spaces, which are none either', '\u2007'.repeat(10), null]
  ])('a new password of %s', (_, next, refusal) => {
    it(refusal === null ? 'is sent' : 'is turned back, in words of its own', async () => {
      const fixture = render();

      setPassword(fixture, ONE_TIME, next);

      if (refusal === null) {
        expect(messagesIn(el(fixture))).toEqual([]);
        const request = call('POST', PASSWORD);
        expect(request.request.body.password).toBe(next);
        await answer(request, answerOf(deniz));
      } else {
        expect(messagesIn(el(fixture))).toEqual([refusal]);
        expect(document.activeElement).toBe(field(fixture, 'pw-new'));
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

  it('tells a connection that fails in the general words of the app, with nothing of the server\'s, and sends again when the person presses again', async () => {
    const fixture = render();
    setPassword(fixture, ONE_TIME, CHOSEN);

    await unreachable(call('POST', PASSWORD));
    await show(fixture);

    expect(alerts(el(fixture))).toEqual(['Şifre belirlenemedi.']);
    expect(el(fixture).textContent).not.toContain('Http failure');
    expect(auth().token()).toBe('setup-token');
    expect(submitOf(fixture).disabled).toBe(false);
    click(fixture, submitOf(fixture));
    const again = call('POST', PASSWORD);
    expect(again.request.body).toEqual({ current: ONE_TIME, password: CHOSEN });
    await answer(again, answerOf(deniz));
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
    await answer(call('POST', PASSWORD), answerOf(deniz));
  });

  it('has no password left in its boxes, and nothing to say of them, once the answer is taken', async () => {
    signIn(ayse, 'PASSWORD');
    const fixture = render();
    setPassword(fixture, ONE_TIME, CHOSEN);

    await answer(call('POST', PASSWORD), answerOf(ayse, { setup: 'CODE' }));
    await show(fixture);

    expect(['pw-current', 'pw-new', 'pw-repeat'].map(id => field(fixture, id).value)).toEqual(['', '', '']);
    expect(messagesIn(el(fixture))).toEqual([]);
  });
});
