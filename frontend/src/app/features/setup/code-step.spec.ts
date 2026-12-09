import { HttpTestingController } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { AppConfig } from '../../core/app-config';
import { alerts, answer, buttonIn, buttonsIn, click, el, field, labelsIn, show, text, type, unreachable } from '../../ui/page.testing';
import { QUIET_ZONE, qrOf } from '../../ui/qr-path';
import { CodeStep } from './code-step';
import { BAD_REQUEST, CODE_CONFIRM, CODE_SETUP, CONFIG, CONFLICT, DEMO_CODE, FAILED, FORBIDDEN, KEY, OTHER_KEY, OTHER_URI, TOO_MANY, URI, answerOf, auth, ayse, begin, configure, finish, onSetup, signIn, stored, submitOf } from './setup.testing';

/**
 * The second step of a first login on its own: the key and what is made of it, the box for the code, the call, and what the
 * server says to it. It is mounted alone, so it stays when it has had its answer, and what is seen then is what the step does
 * itself. The page, which takes the step away and goes home, and the cover around it have a spec of their own; so has the
 * password step, and the drawing of the QR code (`qrOf`).
 */
describe('CodeStep', () => {
  let backend: HttpTestingController;

  beforeEach(() => {
    backend = begin();
    signIn(ayse, 'CODE');
  });

  afterEach(() => finish(backend));

  const { call, linkWith } = onSetup(() => backend);

  function render(): ComponentFixture<CodeStep> {
    const fixture = TestBed.createComponent(CodeStep);
    fixture.detectChanges();
    return fixture;
  }

  /** The step, with the key the server gave. */
  async function startCodeStep(): Promise<ComponentFixture<CodeStep>> {
    const fixture = render();
    call('POST', CODE_SETUP).flush({ key: KEY, uri: URI });
    await show(fixture);
    return fixture;
  }

  /** The server says how the installation runs, as it does when the app starts. */
  async function configureDemo(demo: boolean): Promise<void> {
    const loaded = TestBed.inject(AppConfig).load();
    backend.expectOne(CONFIG).flush({ demo });
    await loaded;
  }

  it('asks for the key once, as it is entered, and says that it is loading until the key comes', async () => {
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
    const svgOf = (fixture: ComponentFixture<unknown>) => el(fixture).querySelector('svg') as SVGSVGElement;
    const pathOf = (fixture: ComponentFixture<unknown>) => svgOf(fixture).querySelector('path')!.getAttribute('d')!;

    it('is an image with a name, which is all of it that a reader of the screen needs', async () => {
      const fixture = await startCodeStep();

      const svg = svgOf(fixture);
      expect(svg.getAttribute('role')).toBe('img');
      expect(svg.getAttribute('aria-label')).toBe('QR kodu');
      expect(svg.querySelectorAll('path').length).toBe(1);
    });

    it('is the QR code of the link the server gave, and of no other', async () => {
      const first = pathOf(await startCodeStep());
      expect(first).toBe(qrOf(URI).path);
      TestBed.resetTestingModule();
      sessionStorage.clear();
      backend = configure();
      signIn(ayse, 'CODE');
      const other = render();
      call('POST', CODE_SETUP).flush({ key: OTHER_KEY, uri: OTHER_URI });
      await show(other);

      expect(pathOf(other)).toBe(qrOf(OTHER_URI).path);
      expect(pathOf(other)).not.toBe(first);
    });

    it('is drawn in a quiet zone of four modules all around it, as the standard asks', async () => {
      const fixture = await startCodeStep();

      const side = qrOf(URI).side + 2 * QUIET_ZONE;
      expect(svgOf(fixture).getAttribute('viewBox')).toBe(`-4 -4 ${side} ${side}`);
    });

    it('has a light ground of its own, so that the quiet zone is light whatever it sits on', async () => {
      const fixture = await startCodeStep();

      const ground = svgOf(fixture).querySelector('rect')!;
      const side = qrOf(URI).side + 8;
      expect([ground.getAttribute('x'), ground.getAttribute('y'), ground.getAttribute('width'), ground.getAttribute('height')])
        .toEqual(['-4', '-4', String(side), String(side)]);
    });
  });

  it('has no demo code beside the box, and asks for none: where there is a setup there is no demo', async () => {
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

  it('sends the six digits, as they were typed in groups, with the token it has', async () => {
    const fixture = await startCodeStep();

    const request = linkWith(fixture, '482 913');

    expect(request.request.body).toEqual({ code: '482913' });
    expect(request.request.headers.get('Authorization')).toBe('Bearer setup-token');
    await answer(request, answerOf(ayse));
  });

  it('takes the token with the roles at once', async () => {
    const fixture = await startCodeStep();

    await answer(linkWith(fixture, '482913'), answerOf(ayse, { accessToken: 'token-with-the-roles' }));
    await show(fixture);

    expect(auth().token()).toBe('token-with-the-roles');
    expect(auth().setup()).toBeNull();
    expect(sessionStorage.getItem('mlas.token')).toBe('"token-with-the-roles"');
    expect(sessionStorage.getItem('mlas.setup')).toBeNull();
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

  it('says a code that was used in the words of the app, and empties the box for the next one', async () => {
    const fixture = await startCodeStep();

    await answer(linkWith(fixture, '482913'), { reason: 'CODE_USED', detail: 'The one-time code was used already: the next one is needed' }, FORBIDDEN);
    await show(fixture);

    expect(alerts(el(fixture))).toEqual(['Bu kod kullanıldı. Sıradaki kodu girin.']);
    expect(el(fixture).textContent).not.toContain('the next one is needed');
    expect(field(fixture, 'setup-code').value).toBe('');
    expect(field(fixture, 'setup-code').getAttribute('aria-invalid')).toBe('true');
    expect(document.activeElement).toBe(field(fixture, 'setup-code'));
  });

  it('says a lock in the words of the app, and keeps what was typed', async () => {
    const fixture = await startCodeStep();

    await answer(linkWith(fixture, '482913'), { reason: 'CODE_LOCKED', detail: 'Too many wrong one-time codes in a row' }, TOO_MANY);
    await show(fixture);

    expect(alerts(el(fixture))).toEqual(['Çok sayıda hatalı kod girildi. Bir süre sonra yeniden deneyin.']);
    expect(field(fixture, 'setup-code').value).toBe('482913');
    expect(document.activeElement).toBe(field(fixture, 'setup-code'));
    expect(el(fixture).textContent).not.toContain('Too many');
  });

  it('says until when code entry is closed, when the server says it', async () => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date(2026, 11, 9, 14, 10));
    try {
      const fixture = await startCodeStep();

      await answer(linkWith(fixture, '482913'), { reason: 'CODE_LOCKED', lockedUntil: new Date(2026, 11, 9, 14, 35).toISOString() }, TOO_MANY);
      await show(fixture);

      expect(alerts(el(fixture))).toEqual(['Kod girişi kapalı. Açılış saati: 14:35.']);
    } finally {
      vi.useRealTimers();
    }
  });

  it('takes the next code after a refusal, and the first right one is the end', async () => {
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
    expect(alerts(el(fixture))).toEqual(['Bu rol için telefon bağlanmaz.']);
    expect(el(fixture).textContent).not.toContain('approvers');
  });

  it('tells a connection that fails in the general words of the app, with nothing of the server\'s, and keeps the code for the next try', async () => {
    const fixture = await startCodeStep();

    await unreachable(linkWith(fixture, '482913'));
    await show(fixture);

    expect(alerts(el(fixture))).toEqual(['Telefon bağlanamadı.']);
    expect(el(fixture).textContent).not.toContain('Http failure');
    expect(field(fixture, 'setup-code').value).toBe('482913');
    expect(submitOf(fixture).disabled).toBe(false);
    const again = linkWith(fixture, '482913');
    expect(alerts(el(fixture))).toEqual([]);
    await answer(again, answerOf(ayse));
  });

  it('sends one call at a time: a second press while the first is on its way does nothing', async () => {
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

  it('puts the cursor on the step, where a person arriving hears what it is, and not in the box, which would hide the QR code behind a keyboard on a phone', async () => {
    const fixture = await startCodeStep();

    expect(document.activeElement).toBe(el(fixture).querySelector('h1'));
  });

  describe('when the key cannot be had', () => {
    it('says so, with a button to try again, and no QR code, key or box', async () => {
      const fixture = render();

      await answer(call('POST', CODE_SETUP), null, FAILED);
      await show(fixture);

      expect(alerts(el(fixture))).toEqual(['Kurulum anahtarı alınamadı. Tekrar dene']);
      expect(el(fixture).querySelector('svg, g-secret-once, g-code-field, form')).toBeNull();
    });

    it('asks again when the button is pressed, and then shows the key', async () => {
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

    it('tells a connection that fails in the general words of the app, with nothing of the server\'s, and offers the button to try again', async () => {
      const fixture = render();

      await unreachable(call('POST', CODE_SETUP));
      await show(fixture);

      expect(alerts(el(fixture))).toEqual(['Kurulum anahtarı alınamadı. Tekrar dene']);
      expect(el(fixture).textContent).not.toContain('Http failure');
      expect(el(fixture).querySelector('svg, g-secret-once, g-code-field, form')).toBeNull();
    });

    /** What a new call can end differently: the server did not answer well, or the setup lost a race, and a new call replaces the one that stands. */
    it.each([
      ['a 503', { detail: 'Service Unavailable' }, { status: 503, statusText: 'Service Unavailable' }, 'Kurulum anahtarı alınamadı.'],
      ['a setup that was started elsewhere (CODE_SETUP_RACE)', { reason: 'CODE_SETUP_RACE', detail: 'A setup was started at the same moment.' }, CONFLICT, 'Kurulum başka bir yerde başlatıldı.']
    ])('offers the button to try again for %s', async (_, body, status, words) => {
      const fixture = render();

      await answer(call('POST', CODE_SETUP), body, status);
      await show(fixture);

      expect(alerts(el(fixture))).toEqual([`${words} Tekrar dene`]);
      expect(el(fixture).textContent).not.toContain(body.detail);
      expect(el(fixture).querySelector('svg, g-secret-once, g-code-field, form')).toBeNull();
    });

    /** What a new call cannot change: the server's answer to this person, which is the same again. The words stay, with no button. */
    it.each([
      ['a phone that is linked already (CODE_LINKED)', { reason: 'CODE_LINKED', detail: 'A phone is linked already.' }, CONFLICT, 'Telefonunuz zaten bağlı. Yeniden giriş yapın.'],
      ['a role that links no phone (CODE_NOT_FOR_ROLE)', { reason: 'CODE_NOT_FOR_ROLE', detail: 'Only approvers and admins link a phone.' }, CONFLICT, 'Bu rol için telefon bağlanmaz.'],
      ['the demo data (DEMO_DATA)', { reason: 'DEMO_DATA', detail: 'Not available with the demo data.' }, CONFLICT, 'Demo verisi açıkken bu işlem yapılamaz.'],
      ['a 400', { detail: 'The request is not valid.' }, BAD_REQUEST, 'Kurulum anahtarı alınamadı.'],
      ['a 404', { detail: 'Nothing is here.' }, { status: 404, statusText: 'Not Found' }, 'Kurulum anahtarı alınamadı.']
    ])('shows its words, and no button to try again, for %s', async (_, body, status, words) => {
      const fixture = render();

      await answer(call('POST', CODE_SETUP), body, status);
      await show(fixture);

      expect(alerts(el(fixture))).toEqual([words]);
      expect(buttonIn(el(fixture), 'Tekrar dene')).toBeUndefined();
      expect(el(fixture).textContent).not.toContain(body.detail);
      expect(el(fixture).querySelector('svg, g-secret-once, g-code-field, form')).toBeNull();
    });
  });

  it('has no key, link, QR code or code on its screen once the phone is linked', async () => {
    const fixture = await startCodeStep();

    await answer(linkWith(fixture, '482913'), answerOf(ayse));
    await show(fixture);

    expect(el(fixture).querySelector('svg, a, g-secret-once, g-code-field, input, form')).toBeNull();
    for (const secret of [KEY, KEY.replaceAll(' ', ''), URI, '482913', '482 913']) {
      expect(el(fixture).innerHTML).not.toContain(secret);
      expect(stored()).not.toContain(secret);
    }
  });
});
