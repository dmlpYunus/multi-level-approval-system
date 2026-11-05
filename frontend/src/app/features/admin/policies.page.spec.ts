import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { providePrimeNG } from 'primeng/config';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { PolicyView, QuorumRule } from '../../api/models';
import { alerts, announced, answer, buttonIn, buttonsIn, click, el, field, headers, labelsIn, messagesIn, onBackend, pick, rowOf, rows, screen, settle, show, text, tick, type } from './admin.testing';
import { PoliciesPage } from './policies.page';

const POLICIES = '/api/policies';
const rule = (level: number) => `/api/admin/policies/${level}`;
const BAD_REQUEST = { status: 400, statusText: 'Bad Request' };
const NOT_FOUND = { status: 404, statusText: 'Not Found' };
const CONFLICT = { status: 409, statusText: 'Conflict' };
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

  beforeEach(() => {
    localStorage.setItem('mlas.lang', 'tr');
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), providePrimeNG({ theme: 'none' })] });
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

  const edit = (fixture: ComponentFixture<unknown>, row: string) => click(fixture, buttonIn(rowOf(fixture, row), 'Düzenle'));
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
        [L1, '1 onay', '60 dakika', 'Hayır', 'Hayır'],
        ['2Düşük', '1 onay', '45 dakika', 'Hayır', 'Hayır'],
        [L3, '2 onay', '30 dakika', 'Hayır', 'Hayır'],
        [L4, 'Yetkili onaycıların çoğunluğu', '15 dakika', 'Evet', 'Evet'],
        [L5, 'Tüm yetkili onaycılar', '10 dakika', 'Evet', 'Evet']
      ]);
    });

    it('says SMS bildirimi (planlandı). below the list, as the code is real now and the SMS is not', async () => {
      const fixture = await render();

      expect(text(el(fixture).querySelector('.note'))).toBe('SMS bildirimi (planlandı).');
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

  describe('changing a rule', () => {
    it('turns the row into a form with the rule the level has, the cursor in the first field, and its level in front', async () => {
      const fixture = await render();

      edit(fixture, L3);

      const row = rowOf(fixture, L3);
      expect(labelsIn(row)).toEqual(['Kural', 'Süre (dakika)', 'Kod', 'SMS']);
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
      expect(rows(fixture)[3]).toEqual([L3, '3 onay', '20 dakika', 'Hayır', 'Hayır', 'Düzenle Seviye 3 (Orta)']);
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
      expect(rows(fixture)[3]).toEqual([L3, '2 onay', '30 dakika', 'Hayır', 'Hayır', 'Düzenle Seviye 3 (Orta)']);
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

  describe('while a save is on its way', () => {
    it('nothing replaces the form, however fast it is pressed: Vazgeç, Düzenle of the other rows, and Kaydet again', async () => {
      const fixture = await render();
      edit(fixture, L3);
      type(fixture, 'pf-minutes', '20');
      // the buttons are taken before the screen has drawn that the save is on its way: they are still on, and only the guards of the code stand in the way
      const giveUp = buttonIn(rowOf(fixture, L3), 'Vazgeç')!;
      const others = [L1, L4, L5].map(row => buttonIn(rowOf(fixture, row), 'Düzenle')!);
      const send = save(fixture);

      send.click();
      [giveUp, ...others, send].forEach(button => button.click());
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

    it('offers nothing that would: Kaydet, Vazgeç and every Düzenle are off, and on again when it is answered', async () => {
      const fixture = await render();
      edit(fixture, L3);

      click(fixture, save(fixture));

      const off = (button: HTMLButtonElement | undefined) => button?.disabled;
      expect(off(save(fixture))).toBe(true);
      expect(save(fixture).getAttribute('aria-busy')).toBe('true');
      expect(off(buttonIn(rowOf(fixture, L3), 'Vazgeç'))).toBe(true);
      for (const row of [L1, L4, L5]) expect(off(buttonIn(rowOf(fixture, row), 'Düzenle')), row).toBe(true);
      await finishSave(fixture, 3, THREE_IN_TWENTY);
      for (const row of [L1, L3, L4, L5]) expect(off(buttonIn(rowOf(fixture, row), 'Düzenle')), row).toBe(false);
    });
  });

  describe('when the server turns a save down', () => {
    /** The way the server words a refusal: in English, in `detail`, never to be shown on a Turkish screen. */
    const problem = (status: number, detail: string) => ({ type: 'about:blank', title: 'x', status, detail });

    /** The screen, with a save of level 3 that the server turned down with {@code status}. */
    async function refused(status: { status: number; statusText: string }, detail: string): Promise<ComponentFixture<PoliciesPage>> {
      const fixture = await render();
      edit(fixture, L3);
      type(fixture, 'pf-minutes', '20');
      click(fixture, save(fixture));
      await answer(call('PUT', rule(3)), problem(status.status, detail), status);
      fixture.detectChanges();
      return fixture;
    }

    it('says Kural kaydedilemedi. for a 400, in the row, and not what the server says', async () => {
      const fixture = await refused(BAD_REQUEST, 'The time limit must be from 60 to 86400 seconds.');

      expect(alerts(rowOf(fixture, L3))).toEqual(['Kural kaydedilemedi.']);
      expect(el(fixture).textContent).not.toContain('seconds');
    });

    it('says the same for a failure of the server', async () => {
      const fixture = await refused(FAILED, 'Something broke.');

      expect(alerts(rowOf(fixture, L3))).toEqual(['Kural kaydedilemedi.']);
      expect(el(fixture).textContent).not.toContain('broke');
    });

    it('says the same when there is no answer at all', async () => {
      const fixture = await render();
      edit(fixture, L3);
      click(fixture, save(fixture));

      call('PUT', rule(3)).error(new ProgressEvent('error'));
      await settle();
      fixture.detectChanges();

      expect(alerts(rowOf(fixture, L3))).toEqual(['Kural kaydedilemedi.']);
    });

    it('says in its own words that the rule of this level cannot be changed, for a 409', async () => {
      const fixture = await refused(CONFLICT, 'Level 0 always passes without approval.');

      expect(alerts(rowOf(fixture, L3))).toEqual(['Bu seviyenin kuralı değiştirilemez.']);
      expect(el(fixture).textContent).not.toContain('Level 0');
    });

    it('says in its own words that the level was not found, for a 404', async () => {
      const fixture = await refused(NOT_FOUND, 'No policy for severity level 3');

      expect(alerts(rowOf(fixture, L3))).toEqual(['Seviye bulunamadı.']);
      expect(el(fixture).textContent).not.toContain('No policy');
    });

    it('keeps the form as it was typed, so that the next try is a click away', async () => {
      const fixture = await refused(BAD_REQUEST, 'English');

      expect(rowOf(fixture, L3).querySelector('form')).not.toBeNull();
      expect(field(fixture, 'pf-minutes').value).toBe('20');
      expect(save(fixture).disabled).toBe(false);
      expect(buttonIn(rowOf(fixture, L3), 'Vazgeç')!.disabled).toBe(false);

      click(fixture, save(fixture));
      await finishSave(fixture, 3, level(3, 'Medium', { type: 'COUNT', approvals: 2 }, 'PT20M'));

      expect(el(fixture).querySelector('form')).toBeNull();
      expect(rows(fixture)[3].slice(0, 3)).toEqual([L3, '2 onay', '20 dakika']);
    });

    it('takes the message away when the next try starts', async () => {
      const fixture = await refused(BAD_REQUEST, 'English');

      click(fixture, save(fixture));

      expect(alerts(rowOf(fixture, L3))).toEqual([]);
      call('PUT', rule(3)).flush(THREE_IN_TWENTY);
      await settle();
    });

    it('is not carried to the next row that is opened', async () => {
      const fixture = await refused(BAD_REQUEST, 'English');

      edit(fixture, L4);

      expect(alerts(el(fixture))).toEqual([]);
    });
  });

  describe('on a phone', () => {
    it('is the same table in its scrolling region as on a desk, and the form opens in the row', async () => {
      screen(true);
      const fixture = await render();

      expect(el(fixture).querySelectorAll('table')).toHaveLength(1);
      expect(el(fixture).querySelector('ul.rows')).toBeNull();
      expect(el(fixture).querySelector('.g-scroll table')).not.toBeNull();
      edit(fixture, L3);
      expect(el(fixture).querySelector('.g-scroll tr form')).not.toBeNull();
      click(fixture, buttonIn(rowOf(fixture, L3), 'Vazgeç'));
      expect(document.activeElement).toBe(buttonIn(rowOf(fixture, L3), 'Düzenle'));
    });
  });

  describe('in English', () => {
    beforeEach(() => localStorage.setItem('mlas.lang', 'en'));

    it('speaks the language of the interface, in the list and in the form', async () => {
      const fixture = await render();

      expect(text(el(fixture).querySelector('h1'))).toBe('Level rules');
      expect(headers(fixture)).toEqual(['Level', 'Approvals needed', 'Time limit', 'Code', 'SMS', 'Action']);
      expect(text(el(fixture).querySelector('.note'))).toBe('SMS notification (planned).');
      expect(rows(fixture).map(row => row[5])).toEqual([
        '', 'Edit Level 1 (Low)', 'Edit Level 2 (Moderate)', 'Edit Level 3 (Medium)', 'Edit Level 4 (High)', 'Edit Level 5 (Critical)'
      ]);

      click(fixture, buttonIn(rowOf(fixture, '3Medium'), 'Edit'));
      expect(labelsIn(rowOf(fixture, '3Medium'))).toEqual(['Rule', 'Time limit (minutes)', 'Code', 'SMS']);
      expect(Array.from(field(fixture, 'pf-kind').options).map(option => text(option))).toEqual(['n approvals', 'Majority', 'All']);
      expect(buttonsIn(rowOf(fixture, '3Medium'))).toEqual(['Save', 'Back']);
    });

    it('says what is wrong, what the server turned down, and how a save ended, in English', async () => {
      const fixture = await render();
      click(fixture, buttonIn(rowOf(fixture, '3Medium'), 'Edit'));
      type(fixture, 'pf-minutes', '0');
      click(fixture, save(fixture));
      expect(messagesIn(el(fixture))).toEqual(['Enter a time limit in whole minutes (1 to 1440).']);

      type(fixture, 'pf-minutes', '20');
      click(fixture, save(fixture));
      await answer(call('PUT', rule(3)), { detail: 'Nope.' }, BAD_REQUEST);
      fixture.detectChanges();
      expect(alerts(rowOf(fixture, '3Medium'))).toEqual(['The rule could not be saved.']);

      click(fixture, save(fixture));
      await finishSave(fixture, 3, THREE_IN_TWENTY);
      expect(announced(fixture)).toBe('Level 3 (Medium): Rule saved');
    });
  });
});
