import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { providePrimeNG } from 'primeng/config';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { PolicyView, QuorumRule } from '../../api/models';
import { Live } from '../../core/live.service';
import { alerts, announced, answer, buttonIn, buttonsIn, click, el, field, headers, labelsIn, liveStub, messagesIn, onBackend, pick, quiet, rowOf, rows, screen, show, text, tick, type } from '../../ui/page.testing';
import { PoliciesPage } from './policies.page';
import { PoliciesStore } from './policies.store';

const POLICIES = '/api/policies';
const rule = (level: number) => `/api/admin/policies/${level}`;
const BAD_REQUEST = { status: 400, statusText: 'Bad Request' };
const FAILED = { status: 500, statusText: 'Internal Server Error' };

const level = (n: number, name: string, quorum: QuorumRule, timeout: string, otpRequired = false, smsEnabled = false): PolicyView => ({
  level: n, name, policy: { quorum, timeout, otpRequired, smsEnabled }
});

/** The rules as the demo ships them. */
const LEVELS: PolicyView[] = [
  level(0, 'Auto', { type: 'AUTO' }, 'PT0S'),
  level(1, 'Low', { type: 'COUNT', approvals: 1 }, 'PT1H'),
  level(2, 'Moderate', { type: 'COUNT', approvals: 1 }, 'PT45M'),
  level(3, 'Medium', { type: 'COUNT', approvals: 2 }, 'PT30M'),
  level(4, 'High', { type: 'MAJORITY' }, 'PT15M', true, true),
  level(5, 'Critical', { type: 'ALL' }, 'PT10M', true, true)
];
/** What the server answers when level 3 is given three approvals and twenty minutes. */
const THREE_IN_TWENTY = level(3, 'Medium', { type: 'COUNT', approvals: 3 }, 'PT20M');

/** The first cell of the row of a level: its badge, which a row keeps while it is a form. */
const L1 = '1Çok düşük';
const L3 = '3Orta';
const L4 = '4Yüksek';
const L5 = '5Kritik';

describe('PoliciesPage', () => {
  let backend: HttpTestingController;
  let live: ReturnType<typeof liveStub>;

  beforeEach(() => {
    localStorage.setItem('mlas.lang', 'tr');
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), providePrimeNG({ theme: 'none' }), { provide: Live, useValue: live = liveStub() }] });
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    try {
      backend.verify();
    } finally {
      // a test that left a call open fails once, and does not leave the module to fail the tests after it
      TestBed.resetTestingModule();
      vi.unstubAllGlobals();
    }
  });

  const { call } = onBackend(() => backend);

  /** The screen, with the rules the server sends. */
  async function render(levels: PolicyView[] = LEVELS): Promise<ComponentFixture<PoliciesPage>> {
    const fixture = TestBed.createComponent(PoliciesPage);
    fixture.detectChanges();
    backend.expectOne(POLICIES).flush(levels);
    await show(fixture);
    return fixture;
  }

  /** Presses Düzenle on the row of a level, and types the admin's code in the form it opens, which every save asks for. */
  function edit(fixture: ComponentFixture<unknown>, row: string): void {
    click(fixture, buttonIn(rowOf(fixture, row), 'Düzenle'));
    if (field(fixture, 'pf-admin-code')) type(fixture, 'pf-admin-code', '482913');
  }
  const save = (fixture: ComponentFixture<unknown>) => el(fixture).querySelector('button[type="submit"]') as HTMLButtonElement;
  /** What is on its way to the server, apart from the lists: "PUT /api/admin/policies/3". */
  const sentNow = () => backend.match(r => r.method !== 'GET');
  const described = (sent: { request: { method: string; url: string } }[]) => sent.map(r => `${r.request.method} ${r.request.url}`);

  /** Answers the save that is on its way as the server does, and lets the screen show it. */
  async function finishSave(fixture: ComponentFixture<unknown>, level: number, changed: PolicyView): Promise<void> {
    await answer(call('PUT', rule(level)), changed);
    await show(fixture);
  }

  describe('the list', () => {
    it('is headed Seviye kuralları, with a column for each part of a rule and one for what is done to a row', async () => {
      const fixture = await render();

      expect(text(el(fixture).querySelector('h1'))).toBe('Seviye kuralları');
      expect(headers(fixture)).toEqual(['Seviye', 'Gereken onay', 'Süre', 'Kod', 'SMS', 'İşlem']);
    });

    it('lists every level with its rule, in the order the server sends', async () => {
      const fixture = await render();

      expect(rows(fixture).map(row => row.slice(0, 5))).toEqual([
        ['0Otomatik', 'Onay gerekmez', 'Süre yok', 'Hayır', 'Hayır'],
        [L1, '1 onay', '60 dk', 'Hayır', 'Hayır'],
        ['2Düşük', '1 onay', '45 dk', 'Hayır', 'Hayır'],
        [L3, '2 onay', '30 dk', 'Hayır', 'Hayır'],
        [L4, 'Yetkili onaycıların çoğunluğu', '15 dk', 'Evet', 'Evet'],
        [L5, 'Tüm yetkili onaycılar', '10 dk', 'Evet', 'Evet']
      ]);
    });

    it('the rules page carries no planned note', async () => {
      const fixture = await render();

      expect(el(fixture).querySelector('.note')).toBeNull();
      expect(el(fixture).textContent).not.toContain('planlandı');
    });

    it('says when the rules cannot be loaded, and loads them again on request', async () => {
      const fixture = TestBed.createComponent(PoliciesPage);
      fixture.detectChanges();
      backend.expectOne(POLICIES).flush(null, FAILED);
      await show(fixture);
      expect(alerts(el(fixture))).toEqual(['Bilgiler alınamadı. Tekrar dene']);
      expect(el(fixture).querySelector('table')).toBeNull();

      click(fixture, buttonIn(el(fixture), 'Tekrar dene'));
      backend.expectOne(POLICIES).flush(LEVELS);
      await show(fixture);

      expect(alerts(el(fixture))).toEqual([]);
      expect(rows(fixture)).toHaveLength(6);
    });
  });

  describe('Düzenle', () => {
    it('is on every level above 0 and not on level 0, which always passes without approval', async () => {
      const fixture = await render();

      expect(rows(fixture).map(row => row[5])).toEqual([
        '', 'Düzenle Seviye 1 (Çok düşük)', 'Düzenle Seviye 2 (Düşük)', 'Düzenle Seviye 3 (Orta)', 'Düzenle Seviye 4 (Yüksek)', 'Düzenle Seviye 5 (Kritik)'
      ]);
      expect(buttonIn(rowOf(fixture, '0Otomatik'), 'Düzenle')).toBeUndefined();
      expect(buttonsIn(rowOf(fixture, '0Otomatik'))).toEqual([]);
    });

    it('names its level to a screen reader, as every repeated button of these screens names its row', async () => {
      const fixture = await render();

      expect(text(buttonIn(rowOf(fixture, L3), 'Düzenle'))).toBe('Düzenle Seviye 3 (Orta)');
      expect(buttonIn(rowOf(fixture, L3), 'Düzenle')!.querySelector('.sr-only')).not.toBeNull();
    });
  });

  describe('the live stream', () => {
    it('loads the rules again on a message about level rules and on no other', async () => {
      const fixture = await render();

      (['users', 'systems', 'types'] as const).forEach(kind => live.send({ kind }));
      await quiet();
      backend.expectNone(POLICIES);

      live.send({ kind: 'policies' });
      await quiet();
      backend.expectOne(POLICIES).flush(LEVELS.map(p => (p.level === 3 ? THREE_IN_TWENTY : p)));
      await show(fixture);

      expect(text(rowOf(fixture, L3).querySelectorAll('td')[2])).toBe('20 dk');
    });

    it('shows the list that was asked for last, whichever answer comes last', async () => {
      const fixture = await render();
      live.send({ kind: 'policies' });
      await quiet();
      const older = backend.expectOne(POLICIES);
      live.send({ kind: 'policies' });
      await quiet();
      const newer = backend.expectOne(POLICIES);

      newer.flush(LEVELS.map(p => (p.level === 3 ? THREE_IN_TWENTY : p)));
      await show(fixture);
      older.flush(LEVELS);
      await show(fixture);

      expect(text(rowOf(fixture, L3).querySelectorAll('td')[2])).toBe('20 dk');
    });

    it('leaves the form of a level being changed, with what is typed in it, as it is', async () => {
      const fixture = await render();
      edit(fixture, L4);
      type(fixture, 'pf-minutes', '25');

      live.send({ kind: 'policies' });
      await quiet();
      backend.expectOne(POLICIES).flush(LEVELS.map(p => (p.level === 4 ? level(4, 'High', { type: 'ALL' }, 'PT20M', true, true) : p)));
      await show(fixture);

      expect(rowOf(fixture, L4).querySelector('form')).not.toBeNull();
      expect(field(fixture, 'pf-minutes').value).toBe('25');
      expect(field(fixture, 'pf-kind').value).toBe('MAJORITY');
    });
  });

  describe('changing a rule', () => {
    it('turns the row into a form with the rule the level has, the cursor in the first field, and its level in front', async () => {
      const fixture = await render();

      edit(fixture, L3);

      const row = rowOf(fixture, L3);
      expect(labelsIn(row)).toEqual(['Kural', 'Süre (dakika)', 'Kod', 'SMS', 'Doğrulama kodu']);
      expect(field(fixture, 'pf-kind').value).toBe('COUNT');
      expect(field(fixture, 'pf-approvals').value).toBe('2');
      expect(field(fixture, 'pf-minutes').value).toBe('30');
      expect(field(fixture, 'pf-otp').checked).toBe(false);
      expect(field(fixture, 'pf-sms').checked).toBe(false);
      expect(buttonsIn(row)).toEqual(['Kaydet', 'Vazgeç']);
      expect(document.activeElement).toBe(field(fixture, 'pf-kind'));
      expect(text(row.querySelector('td'))).toBe(L3);
      expect(row.querySelector('form')).not.toBeNull();
    });

    it('leaves the other rows as they were, with their own Düzenle', async () => {
      const fixture = await render();

      edit(fixture, L3);

      expect(rows(fixture).filter(row => row.length === 6).map(row => row[0])).toEqual(['0Otomatik', L1, '2Düşük', L4, L5]);
      expect(buttonIn(rowOf(fixture, L4), 'Düzenle')).toBeDefined();
    });

    it('shows what a level has that is not a number of approvals: a majority, with the code and the SMS ticked', async () => {
      const fixture = await render();

      edit(fixture, L4);

      expect(field(fixture, 'pf-kind').value).toBe('MAJORITY');
      expect(field(fixture, 'pf-approvals')).toBeNull();
      expect(field(fixture, 'pf-minutes').value).toBe('15');
      expect(field(fixture, 'pf-otp').checked).toBe(true);
      expect(field(fixture, 'pf-sms').checked).toBe(true);
    });

    it('puts n onay 3 and 20 minutes, and nothing else of what the level has', async () => {
      const fixture = await render();
      edit(fixture, L3);
      type(fixture, 'pf-approvals', '3');
      type(fixture, 'pf-minutes', '20');

      click(fixture, save(fixture));

      const sent = call('PUT', rule(3));
      expect(sent.request.body).toEqual({ quorum: { type: 'COUNT', approvals: 3 }, timeoutSeconds: 1200, otpRequired: false, smsEnabled: false });
      expect(sent.request.headers.get('X-One-Time-Code')).toBe('482913');
      await answer(sent, THREE_IN_TWENTY);
    });

    it('puts Çoğunluk and Hepsi without a number of approvals, with the code and the SMS as they are ticked', async () => {
      const fixture = await render();
      edit(fixture, L3);
      pick(fixture, 'pf-kind', 'MAJORITY');
      tick(fixture, 'pf-otp', true);
      tick(fixture, 'pf-sms', true);
      click(fixture, save(fixture));
      const majority = call('PUT', rule(3));
      expect(majority.request.body).toEqual({ quorum: { type: 'MAJORITY' }, timeoutSeconds: 1800, otpRequired: true, smsEnabled: true });
      await answer(majority, level(3, 'Medium', { type: 'MAJORITY' }, 'PT30M', true, true));
      await show(fixture);

      edit(fixture, L3);
      pick(fixture, 'pf-kind', 'ALL');
      click(fixture, save(fixture));

      const all = call('PUT', rule(3));
      expect(all.request.body).toEqual({ quorum: { type: 'ALL' }, timeoutSeconds: 1800, otpRequired: true, smsEnabled: true });
      expect(Object.keys((all.request.body as { quorum: object }).quorum)).toEqual(['type']);
      await answer(all, level(3, 'Medium', { type: 'ALL' }, 'PT30M', true, true));
    });

    it('turns 0 minutes and 1441 back, with the message under the field and the cursor in it, and sends nothing', async () => {
      const fixture = await render();
      edit(fixture, L3);

      for (const minutes of ['0', '1441']) {
        type(fixture, 'pf-minutes', minutes);
        click(fixture, save(fixture));

        backend.expectNone(r => r.method !== 'GET');
        expect(messagesIn(el(fixture)), minutes).toEqual(['Süre girin (1 ile 1440 dakika, tam sayı).']);
        expect(field(fixture, 'pf-minutes').getAttribute('aria-invalid'), minutes).toBe('true');
        expect(document.activeElement, minutes).toBe(field(fixture, 'pf-minutes'));
      }
    });

    it('takes the ends of the time limit, 1 minute and 24 hours', async () => {
      const fixture = await render();
      edit(fixture, L3);

      type(fixture, 'pf-minutes', '1');
      click(fixture, save(fixture));
      const shortest = call('PUT', rule(3));
      expect((shortest.request.body as { timeoutSeconds: number }).timeoutSeconds).toBe(60);
      await answer(shortest, level(3, 'Medium', { type: 'COUNT', approvals: 2 }, 'PT1M'));
      await show(fixture);

      edit(fixture, L3);
      type(fixture, 'pf-minutes', '1440');
      click(fixture, save(fixture));
      const longest = call('PUT', rule(3));
      expect((longest.request.body as { timeoutSeconds: number }).timeoutSeconds).toBe(86_400);
      await answer(longest, level(3, 'Medium', { type: 'COUNT', approvals: 2 }, 'PT24H'));
    });

    it('turns back a number of approvals below 1, which the server refuses too', async () => {
      const fixture = await render();
      edit(fixture, L3);
      type(fixture, 'pf-approvals', '0');

      click(fixture, save(fixture));

      backend.expectNone(r => r.method !== 'GET');
      expect(messagesIn(el(fixture))).toEqual(['Onay sayısı girin (tam sayı, en az 1).']);
      expect(document.activeElement).toBe(field(fixture, 'pf-approvals'));
    });

    it('shows the new rule in the row once the server has answered, closes the form, gives the cursor back to Düzenle and says so', async () => {
      const fixture = await render();
      edit(fixture, L3);
      type(fixture, 'pf-approvals', '3');
      type(fixture, 'pf-minutes', '20');
      expect(announced(fixture)).toBe('');

      click(fixture, save(fixture));
      await finishSave(fixture, 3, THREE_IN_TWENTY);

      expect(el(fixture).querySelector('form')).toBeNull();
      expect(rows(fixture)[3]).toEqual([L3, '3 onay', '20 dk', 'Hayır', 'Hayır', 'Düzenle Seviye 3 (Orta)']);
      expect(document.activeElement).toBe(buttonIn(rowOf(fixture, L3), 'Düzenle'));
      expect(announced(fixture)).toBe('Seviye 3 (Orta): Kural kaydedildi');
      // the list is not asked for again: the answer to the save is the level as it is now
      backend.expectNone(POLICIES);
    });

    it('announces a second save of the same level again, as the words of the first are gone when the next starts', async () => {
      const fixture = await render();
      edit(fixture, L3);
      click(fixture, save(fixture));
      await finishSave(fixture, 3, LEVELS[3]);
      expect(announced(fixture)).toBe('Seviye 3 (Orta): Kural kaydedildi');

      edit(fixture, L3);
      expect(announced(fixture)).toBe('');
      click(fixture, save(fixture));
      await finishSave(fixture, 3, LEVELS[3]);

      expect(announced(fixture)).toBe('Seviye 3 (Orta): Kural kaydedildi');
    });

    it('gives the form up with Vazgeç: the row is as it was, nothing is sent, and the cursor goes back to Düzenle', async () => {
      const fixture = await render();
      edit(fixture, L3);
      type(fixture, 'pf-approvals', '9');
      type(fixture, 'pf-minutes', '999');

      click(fixture, buttonIn(rowOf(fixture, L3), 'Vazgeç'));

      backend.expectNone(r => r.method !== 'GET');
      expect(el(fixture).querySelector('form')).toBeNull();
      expect(rows(fixture)[3]).toEqual([L3, '2 onay', '30 dk', 'Hayır', 'Hayır', 'Düzenle Seviye 3 (Orta)']);
      expect(document.activeElement).toBe(buttonIn(rowOf(fixture, L3), 'Düzenle'));
      expect(announced(fixture)).toBe('');
    });

    it('opens as the level has it after Vazgeç, whatever was typed and turned back before', async () => {
      const fixture = await render();
      edit(fixture, L3);
      type(fixture, 'pf-minutes', '0');
      click(fixture, save(fixture));
      pick(fixture, 'pf-kind', 'ALL');
      expect(messagesIn(el(fixture))).toHaveLength(1);
      click(fixture, buttonIn(rowOf(fixture, L3), 'Vazgeç'));

      edit(fixture, L3);

      expect(field(fixture, 'pf-kind').value).toBe('COUNT');
      expect(field(fixture, 'pf-approvals').value).toBe('2');
      expect(field(fixture, 'pf-minutes').value).toBe('30');
      expect(messagesIn(el(fixture))).toEqual([]);
      expect(field(fixture, 'pf-minutes').getAttribute('aria-invalid')).toBeNull();
    });

    it('is one row at a time: Düzenle on another row opens that one, with nothing of the first in it', async () => {
      const fixture = await render();
      edit(fixture, L3);
      type(fixture, 'pf-minutes', '0');
      click(fixture, save(fixture));
      expect(messagesIn(el(fixture))).toHaveLength(1);

      edit(fixture, L5);

      expect(el(fixture).querySelectorAll('form')).toHaveLength(1);
      expect(rowOf(fixture, L5).querySelector('form')).not.toBeNull();
      expect(rowOf(fixture, L3).querySelector('form')).toBeNull();
      expect(buttonIn(rowOf(fixture, L3), 'Düzenle')).toBeDefined();
      expect(field(fixture, 'pf-kind').value).toBe('ALL');
      expect(field(fixture, 'pf-minutes').value).toBe('10');
      expect(messagesIn(el(fixture))).toEqual([]);
      expect(document.activeElement).toBe(field(fixture, 'pf-kind'));
    });

    it('gives the cursor back to the Düzenle of the row that was left, when its form is given up', async () => {
      const fixture = await render();
      edit(fixture, L1);
      edit(fixture, L4);

      click(fixture, buttonIn(rowOf(fixture, L4), 'Vazgeç'));

      expect(document.activeElement).toBe(buttonIn(rowOf(fixture, L4), 'Düzenle'));
    });
  });

  /**
   * What only the page does while a save is on its way: the other rows are guarded, in the code and on the screen. The
   * form's own guards (Kaydet twice, Vazgeç, a save of another part of the screen) are in policy-form.spec.ts.
   */
  describe('while a save is on its way', () => {
    it('nothing replaces the form of the row, however fast the Düzenle of the other rows is pressed', async () => {
      const fixture = await render();
      edit(fixture, L3);
      type(fixture, 'pf-minutes', '20');
      // the buttons are taken before the screen has drawn that the save is on its way: they are still on, and only the guard of the code stands in the way
      const others = [L1, L4, L5].map(row => buttonIn(rowOf(fixture, row), 'Düzenle')!);

      save(fixture).click();
      others.forEach(button => button.click());
      fixture.detectChanges();

      expect(rowOf(fixture, L3).querySelector('form')).not.toBeNull();
      expect(field(fixture, 'pf-minutes').value).toBe('20');
      expect(el(fixture).querySelectorAll('form')).toHaveLength(1);
      // the save is the one call on its way
      const sent = sentNow();
      expect(described(sent)).toEqual([`PUT ${rule(3)}`]);
      sent[0].flush(THREE_IN_TWENTY);
      await show(fixture);
      expect(el(fixture).querySelector('form')).toBeNull();
    });

    it('takes nothing back for a press of Düzenle that opens nothing: the last announcement stays', async () => {
      const fixture = await render();
      edit(fixture, L3);
      click(fixture, save(fixture));
      await finishSave(fixture, 3, THREE_IN_TWENTY);
      expect(announced(fixture)).toBe('Seviye 3 (Orta): Kural kaydedildi');
      // another save of the screen is on its way; the button is taken before the screen has drawn that, so only the guard of the code stands in the way
      const store = fixture.debugElement.injector.get(PoliciesStore);
      const stale = buttonIn(rowOf(fixture, L4), 'Düzenle')!;
      void store.change(5, { quorum: { type: 'ALL' }, timeoutSeconds: 600, otpRequired: true, smsEnabled: true }, '482913');

      stale.click();
      fixture.detectChanges();

      expect(el(fixture).querySelector('form')).toBeNull();
      expect(announced(fixture)).toBe('Seviye 3 (Orta): Kural kaydedildi');
      const sent = sentNow();
      expect(described(sent)).toEqual([`PUT ${rule(5)}`]);
      sent[0].flush(LEVELS[5]);
      await show(fixture);
    });

    it('turns every Düzenle off, and on again when the save is answered', async () => {
      const fixture = await render();
      edit(fixture, L3);

      click(fixture, save(fixture));

      for (const row of [L1, L4, L5]) expect(buttonIn(rowOf(fixture, row), 'Düzenle')!.disabled, row).toBe(true);
      await finishSave(fixture, 3, THREE_IN_TWENTY);
      for (const row of [L1, L3, L4, L5]) expect(buttonIn(rowOf(fixture, row), 'Düzenle')!.disabled, row).toBe(false);
    });
  });

  /**
   * What only the page does with a refusal: it sits in the row of the level and goes with the form. The walk of the
   * statuses to their texts, the English of the server never shown, and the buttons on again are in policy-form.spec.ts.
   */
  describe('when the server turns a save down', () => {
    /** The screen, with a save of level 3 that the server turned down with a 400 worded in English, which is never shown. */
    async function refused(): Promise<ComponentFixture<PoliciesPage>> {
      const fixture = await render();
      edit(fixture, L3);
      type(fixture, 'pf-minutes', '20');
      click(fixture, save(fixture));
      await answer(call('PUT', rule(3)), { type: 'about:blank', title: 'x', status: 400, detail: 'The time limit must be from 60 to 86400 seconds.' }, BAD_REQUEST);
      fixture.detectChanges();
      return fixture;
    }

    it('is told in the row of the level, which stays a form as it was typed, and the next try that the server takes gives the row back', async () => {
      const fixture = await refused();

      expect(alerts(rowOf(fixture, L3))).toEqual(['Kural kaydedilemedi.']);
      expect(alerts(el(fixture))).toEqual(['Kural kaydedilemedi.']);
      expect(el(fixture).textContent).not.toContain('seconds');
      expect(rowOf(fixture, L3).querySelector('form')).not.toBeNull();
      expect(field(fixture, 'pf-minutes').value).toBe('20');

      click(fixture, save(fixture));
      await finishSave(fixture, 3, level(3, 'Medium', { type: 'COUNT', approvals: 2 }, 'PT20M'));

      expect(el(fixture).querySelector('form')).toBeNull();
      expect(alerts(el(fixture))).toEqual([]);
      expect(rows(fixture)[3]).toEqual([L3, '2 onay', '20 dk', 'Hayır', 'Hayır', 'Düzenle Seviye 3 (Orta)']);
      expect(document.activeElement).toBe(buttonIn(rowOf(fixture, L3), 'Düzenle'));
    });

    it('is not carried to the next row that is opened', async () => {
      const fixture = await refused();

      edit(fixture, L4);

      expect(alerts(el(fixture))).toEqual([]);
    });
  });

  /**
   * Below 720px the rules are a list, as the users and the connected systems are: an item for each level with its facts
   * and its Düzenle, from the same template as the table's, and the form takes the place of the item.
   */
  describe('on a phone', () => {
    /** The items of the list, which is how a phone shows the rules. */
    const items = (fixture: ComponentFixture<unknown>) => Array.from(el(fixture).querySelectorAll('ul.rows > li'));
    /** What each part of an item says; the actions, which are many, are told one after the other. */
    const partsOf = (item: Element) => Array.from(item.children)
      .map(part => (part.classList.contains('acts') ? Array.from(part.children).map(child => text(child)).join(' | ') : text(part)));

    it('lists the levels with the same facts, and no table', async () => {
      screen(true);
      const fixture = await render();

      expect(el(fixture).querySelector('table')).toBeNull();
      expect(items(fixture).map(partsOf)).toEqual([
        ['0Otomatik', 'Gereken onay: Onay gerekmez', 'Süre yok', 'Kod: Hayır', 'SMS: Hayır'],
        [L1, 'Gereken onay: 1 onay', 'Süre: 60 dk', 'Kod: Hayır', 'SMS: Hayır', 'Düzenle Seviye 1 (Çok düşük)'],
        ['2Düşük', 'Gereken onay: 1 onay', 'Süre: 45 dk', 'Kod: Hayır', 'SMS: Hayır', 'Düzenle Seviye 2 (Düşük)'],
        [L3, 'Gereken onay: 2 onay', 'Süre: 30 dk', 'Kod: Hayır', 'SMS: Hayır', 'Düzenle Seviye 3 (Orta)'],
        [L4, 'Gereken onay: Yetkili onaycıların çoğunluğu', 'Süre: 15 dk', 'Kod: Evet', 'SMS: Evet', 'Düzenle Seviye 4 (Yüksek)'],
        [L5, 'Gereken onay: Tüm yetkili onaycılar', 'Süre: 10 dk', 'Kod: Evet', 'SMS: Evet', 'Düzenle Seviye 5 (Kritik)']
      ]);
    });

    it('has Düzenle on the levels above 0 only', async () => {
      screen(true);
      const fixture = await render();

      expect(items(fixture).map(item => buttonsIn(item))).toEqual([
        [], ['Düzenle Seviye 1 (Çok düşük)'], ['Düzenle Seviye 2 (Düşük)'], ['Düzenle Seviye 3 (Orta)'], ['Düzenle Seviye 4 (Yüksek)'], ['Düzenle Seviye 5 (Kritik)']
      ]);
    });

    it('takes the list style the admin screens share', async () => {
      screen(true);
      const fixture = await render();

      // a grid of the facts, as in admin-rows.css: an item of any other list is not
      expect(getComputedStyle(items(fixture)[3]).display).toBe('grid');
    });

    it('opens the form in the place of the item, with the level in front and nothing else of the list changed', async () => {
      screen(true);
      const fixture = await render();

      click(fixture, buttonIn(items(fixture)[3], 'Düzenle'));

      expect(items(fixture)).toHaveLength(6);
      const open = items(fixture)[3];
      expect(open.classList.contains('editing')).toBe(true);
      expect(partsOf(open)[0]).toBe(L3);
      expect(open.querySelector('form')).not.toBeNull();
      expect(open.textContent).not.toContain('Gereken onay: 2 onay');
      expect(buttonsIn(open)).toEqual(['Kaydet', 'Vazgeç']);
      // the form takes the whole width of the item
      expect(open.querySelector('g-policy-form')!.classList.contains('wide')).toBe(true);
      expect(el(fixture).querySelectorAll('form')).toHaveLength(1);
      expect(document.activeElement).toBe(field(fixture, 'pf-kind'));
      expect(partsOf(items(fixture)[4])).toEqual([L4, 'Gereken onay: Yetkili onaycıların çoğunluğu', 'Süre: 15 dk', 'Kod: Evet', 'SMS: Evet', 'Düzenle Seviye 4 (Yüksek)']);
    });

    it('saves from the item as from the row: the item shows the new rule, the cursor goes back to Düzenle, and it is said', async () => {
      screen(true);
      const fixture = await render();
      click(fixture, buttonIn(items(fixture)[3], 'Düzenle'));
      type(fixture, 'pf-approvals', '3');
      type(fixture, 'pf-minutes', '20');
      type(fixture, 'pf-admin-code', '482913');

      click(fixture, save(fixture));
      const sent = call('PUT', rule(3));
      expect(sent.request.body).toEqual({ quorum: { type: 'COUNT', approvals: 3 }, timeoutSeconds: 1200, otpRequired: false, smsEnabled: false });
      expect(sent.request.headers.get('X-One-Time-Code')).toBe('482913');
      await answer(sent, THREE_IN_TWENTY);
      await show(fixture);

      expect(el(fixture).querySelector('form')).toBeNull();
      expect(partsOf(items(fixture)[3])).toEqual([L3, 'Gereken onay: 3 onay', 'Süre: 20 dk', 'Kod: Hayır', 'SMS: Hayır', 'Düzenle Seviye 3 (Orta)']);
      expect(document.activeElement).toBe(buttonIn(items(fixture)[3], 'Düzenle'));
      expect(announced(fixture)).toBe('Seviye 3 (Orta): Kural kaydedildi');
    });

    it('gives the cursor back to Düzenle when the form is given up, and tells a refusal in the item', async () => {
      screen(true);
      const fixture = await render();
      click(fixture, buttonIn(items(fixture)[3], 'Düzenle'));
      click(fixture, buttonIn(items(fixture)[3], 'Vazgeç'));
      expect(document.activeElement).toBe(buttonIn(items(fixture)[3], 'Düzenle'));
      backend.expectNone(r => r.method !== 'GET');

      click(fixture, buttonIn(items(fixture)[3], 'Düzenle'));
      type(fixture, 'pf-admin-code', '482913');
      click(fixture, save(fixture));
      await answer(call('PUT', rule(3)), { detail: 'English.' }, BAD_REQUEST);
      fixture.detectChanges();

      expect(alerts(items(fixture)[3])).toEqual(['Kural kaydedilemedi.']);
      expect(items(fixture)[3].querySelector('form')).not.toBeNull();
    });

    it('follows the screen between a phone and a desk, the open row staying open', async () => {
      const display = screen(false);
      const fixture = await render();
      expect(el(fixture).querySelector('ul.rows')).toBeNull();
      expect(el(fixture).querySelectorAll('table')).toHaveLength(1);
      edit(fixture, L3);

      display.resize(true);
      fixture.detectChanges();
      expect(el(fixture).querySelector('table')).toBeNull();
      expect(items(fixture)).toHaveLength(6);
      expect(items(fixture)[3].classList.contains('editing')).toBe(true);
      expect(el(fixture).querySelectorAll('form')).toHaveLength(1);

      display.resize(false);
      fixture.detectChanges();
      expect(el(fixture).querySelector('ul.rows')).toBeNull();
      expect(el(fixture).querySelectorAll('table')).toHaveLength(1);
      expect(rowOf(fixture, L3).classList.contains('editing')).toBe(true);
      expect(el(fixture).querySelectorAll('form')).toHaveLength(1);
    });
  });

  /** The words of the form (its labels, kinds, buttons, messages and refusals) in English are in policy-form.spec.ts. */
  describe('in English', () => {
    beforeEach(() => localStorage.setItem('mlas.lang', 'en'));

    it('speaks the language of the interface, in the table', async () => {
      const fixture = await render();

      expect(text(el(fixture).querySelector('h1'))).toBe('Level rules');
      expect(headers(fixture)).toEqual(['Level', 'Approvals needed', 'Time limit', 'Code', 'SMS', 'Action']);
      expect(el(fixture).querySelector('.note')).toBeNull();
      expect(el(fixture).textContent).not.toContain('planned');
      expect(rows(fixture).map(row => row[5])).toEqual([
        '', 'Edit Level 1 (Low)', 'Edit Level 2 (Moderate)', 'Edit Level 3 (Medium)', 'Edit Level 4 (High)', 'Edit Level 5 (Critical)'
      ]);
    });

    it('speaks it in the list of a phone', async () => {
      screen(true);
      const fixture = await render();

      const parts = Array.from(el(fixture).querySelectorAll('ul.rows > li')).map(item => Array.from(item.children).map(part => text(part)));
      expect(parts[0]).toEqual(['0Automatic', 'Approvals needed: No approval needed', 'No time limit', 'Code: No', 'SMS: No']);
      expect(parts[3]).toEqual(['3Medium', 'Approvals needed: 2 approvals', 'Time limit: 30 min', 'Code: No', 'SMS: No', 'Edit Level 3 (Medium)']);
    });

    it('says how a save ended', async () => {
      const fixture = await render();
      click(fixture, buttonIn(rowOf(fixture, '3Medium'), 'Edit'));
      type(fixture, 'pf-admin-code', '482913');

      click(fixture, save(fixture));
      await finishSave(fixture, 3, THREE_IN_TWENTY);

      expect(announced(fixture)).toBe('Level 3 (Medium): Rule saved');
    });
  });
});
