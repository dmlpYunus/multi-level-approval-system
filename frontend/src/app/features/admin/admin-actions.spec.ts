import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { ApprovalView, UserSummary } from '../../api/models';
import { AppConfig } from '../../core/app-config';
import { Auth } from '../../core/auth/auth.service';
import { I18n } from '../../core/i18n/i18n.service';
import { AdminActions } from './admin-actions';
import { AdminStore } from './admin.store';
import { Body } from '../../ui/page.testing';

const BYPASS = '/api/approvals/r1/bypass';
const DEMO_CODE = '/api/auth/code/demo';
const REFUSED = { violation: 'CODE_REFUSED' };
const FORBIDDEN = { status: 403, statusText: 'Forbidden' };
const LOCKED = { status: 429, statusText: 'Too Many Requests' };
const CONFLICT = { status: 409, statusText: 'Conflict' };

/** A request of a level that asks for no code: a bypass asks for one all the same. */
const pending: ApprovalView = {
  id: 'r1', subject: { type: 'price-change', id: 'shop-17' }, title: 'Kulaklık indirimi %20', details: [], level: 3,
  status: 'PENDING_APPROVAL', requesterId: 'u1', submittedAt: '2026-11-04T09:00:00Z', deadline: '2099-01-01T00:00:00Z',
  eligibleApprovers: 2, requiredApprovals: 2, approvals: 1, rejections: 0, quorumReduced: false, adminOnly: false,
  otpRequired: false, decidedByMe: false, eligibleApproverIds: [], votes: []
};
const users: UserSummary[] = [{ id: 'u1', username: 'requester', displayName: 'Ayşe Şahin', role: 'REQUESTER', approvalLevel: null, memberSince: '2024-03-04T09:00:00Z' }];
const endsIn = (seconds: number) => new Date(Date.now() + seconds * 1000).toISOString();

describe('AdminActions', () => {
  let backend: HttpTestingController;

  beforeEach(() => {
    localStorage.setItem('mlas.lang', 'tr');
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting(), AdminStore]
    });
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => TestBed.resetTestingModule());

  const settle = () => new Promise(resolve => setTimeout(resolve));

  /** Answers the call the store has made to {@code url}. */
  async function answer(url: string, body: Body): Promise<void> {
    await settle();
    backend.expectOne(r => r.url === url).flush(body);
  }

  /** The server says how the installation runs, as it does when the app starts. */
  async function configure(demo: boolean): Promise<void> {
    const loaded = TestBed.inject(AppConfig).load();
    backend.expectOne('/api/config').flush({ demo });
    await loaded;
  }

  /** The actions of a request, with the store behind them done with its first load. */
  async function render(request: ApprovalView = pending): Promise<ComponentFixture<AdminActions>> {
    const fixture = TestBed.createComponent(AdminActions);
    fixture.componentRef.setInput('approval', request);
    fixture.detectChanges();
    await answer('/api/approvals', []);
    await answer('/api/users', users);
    await settle();
    return fixture;
  }

  const el = (fixture: ComponentFixture<AdminActions>) => fixture.nativeElement as HTMLElement;
  const text = (node: Element | null | undefined) => node?.textContent?.replace(/\s+/g, ' ').trim();
  const toggle = (fixture: ComponentFixture<AdminActions>) => el(fixture).querySelector('[aria-controls="bypass"]') as HTMLButtonElement;
  const form = (fixture: ComponentFixture<AdminActions>) => el(fixture).querySelector('.bypass') as HTMLElement | null;
  const codeBox = (fixture: ComponentFixture<AdminActions>) => el(fixture).querySelector('g-code-field input') as HTMLInputElement;
  const reasonBox = (fixture: ComponentFixture<AdminActions>) => el(fixture).querySelector('.bypass .field input') as HTMLInputElement;
  const submit = (fixture: ComponentFixture<AdminActions>) => el(fixture).querySelector('.bypass .btn.primary') as HTMLButtonElement;
  const alerts = (fixture: ComponentFixture<AdminActions>) => Array.from(el(fixture).querySelectorAll('[role="alert"]')).map(a => text(a));

  function type(fixture: ComponentFixture<AdminActions>, box: HTMLInputElement, typed: string): void {
    box.value = typed;
    box.dispatchEvent(new Event('input'));
    fixture.detectChanges();
  }

  /** Opens the bypass form, and gives its fields the moment they need to take what is typed. */
  async function open(fixture: ComponentFixture<AdminActions>): Promise<void> {
    toggle(fixture).click();
    fixture.detectChanges();
    await settle();
  }

  /** Opens the bypass form, unless it is open, and fills it. */
  async function fill(fixture: ComponentFixture<AdminActions>, code = '482913', reason = 'Seviye 5 onaycısı izinde'): Promise<void> {
    if (!form(fixture)) await open(fixture);
    type(fixture, codeBox(fixture), code);
    type(fixture, reasonBox(fixture), reason);
  }

  describe('an admin\'s own request', () => {
    it('offers neither the rejection nor the bypass, only the trail', async () => {
      TestBed.inject(Auth).user.set({ id: 'u1', username: 'admin', displayName: 'Admin', role: 'ADMIN' } as never);
      const fixture = await render();

      expect(el(fixture).querySelector('.btn.danger')).toBeNull();
      expect(toggle(fixture)).toBeNull();
      expect(el(fixture).querySelector('.trail')).not.toBeNull();
    });

    it('still offers both on the request of somebody else', async () => {
      TestBed.inject(Auth).user.set({ id: 'u9', username: 'admin', displayName: 'Admin', role: 'ADMIN' } as never);
      const fixture = await render();

      expect(el(fixture).querySelector('.btn.danger')).not.toBeNull();
      expect(toggle(fixture)).not.toBeNull();
    });
  });

  describe('the bypass form', () => {
    it('stays behind its button until it is asked for', async () => {
      const fixture = await render();
      expect(form(fixture)).toBeNull();
      expect(toggle(fixture).getAttribute('aria-expanded')).toBe('false');

      toggle(fixture).click();
      fixture.detectChanges();

      expect(form(fixture)).not.toBeNull();
      expect(toggle(fixture).getAttribute('aria-expanded')).toBe('true');
    });

    it('asks for the code and for the reason, both required, with no word of what is planned', async () => {
      const fixture = await render();

      toggle(fixture).click();
      fixture.detectChanges();

      const labels = Array.from(form(fixture)!.querySelectorAll('label')).map(label => text(label));
      expect(labels).toEqual(['Doğrulama kodu', 'Bypass gerekçesi (zorunlu)']);
      expect(codeBox(fixture).disabled).toBe(false);
      expect(reasonBox(fixture).disabled).toBe(false);
      expect(el(fixture).textContent).not.toContain('planlandı');
      expect(el(fixture).querySelector('.bypass .note')).toBeNull();
    });

    it('asks for the code of a request of a level that asks for none as well', async () => {
      const fixture = await render({ ...pending, level: 1, otpRequired: false });

      toggle(fixture).click();
      fixture.detectChanges();

      expect(codeBox(fixture)).not.toBeNull();
    });

    it('keeps Bypass ile onayla off until the code is six digits and a reason is given', async () => {
      const fixture = await render();
      await open(fixture);
      expect(text(submit(fixture))).toBe('Bypass ile onayla');
      expect(submit(fixture).disabled).toBe(true);

      type(fixture, codeBox(fixture), '482913');
      expect(submit(fixture).disabled).toBe(true);

      type(fixture, reasonBox(fixture), 'Seviye 5 onaycısı izinde');
      expect(submit(fixture).disabled).toBe(false);

      type(fixture, codeBox(fixture), '48291');
      expect(submit(fixture).disabled).toBe(true);

      type(fixture, codeBox(fixture), '482913');
      type(fixture, reasonBox(fixture), '  ');
      expect(submit(fixture).disabled).toBe(true);
    });

    it('lets no click through while it is off', async () => {
      const fixture = await render();
      await open(fixture);
      type(fixture, reasonBox(fixture), 'Seviye 5 onaycısı izinde');

      submit(fixture).click();

      backend.expectNone(BYPASS);
    });

    it('sends the reason and the code', async () => {
      const fixture = await render();
      await fill(fixture, '482913', '  Seviye 5 onaycısı izinde  ');

      submit(fixture).click();

      const sent = backend.expectOne(BYPASS);
      expect(sent.request.method).toBe('POST');
      expect(sent.request.body).toEqual({ reason: 'Seviye 5 onaycısı izinde', code: '482913' });
    });

    it('takes a code pasted as it is shown, in two groups, as six digits', async () => {
      const fixture = await render();
      await fill(fixture, '482 913');

      submit(fixture).click();

      expect(backend.expectOne(BYPASS).request.body).toEqual({ reason: 'Seviye 5 onaycısı izinde', code: '482913' });
    });

    it('sends nothing twice while the first is on its way', async () => {
      const fixture = await render();
      await fill(fixture);

      submit(fixture).click();
      fixture.detectChanges();
      expect(submit(fixture).disabled).toBe(true);
      submit(fixture).click();

      expect(backend.match(BYPASS)).toHaveLength(1);
    });

    it('sends one bypass for two presses that come before the screen has drawn the first', async () => {
      const fixture = await render();
      await fill(fixture);

      submit(fixture).click();
      submit(fixture).click();

      expect(backend.match(BYPASS)).toHaveLength(1);
    });

    it('says the request was approved once the bypass went through, and loads the pending requests again', async () => {
      const fixture = await render();
      await fill(fixture);

      submit(fixture).click();
      backend.expectOne(BYPASS).flush(null);
      await answer('/api/approvals', []);
      await settle();
      fixture.detectChanges();

      const status = el(fixture).querySelector('[role="status"]');
      expect(text(status)).toBe('Talep onaylandı.');
      expect(alerts(fixture)).toEqual([]);
    });

    it('says it in English', async () => {
      const fixture = await render();
      TestBed.inject(I18n).setLang('en');
      fixture.detectChanges();
      await fill(fixture);

      submit(fixture).click();
      backend.expectOne(BYPASS).flush(null);
      await answer('/api/approvals', []);
      await settle();
      fixture.detectChanges();

      expect(text(el(fixture).querySelector('[role="status"]'))).toBe('The request was approved.');
    });

    it('says the request was approved after it has left the pending ones, too', async () => {
      const fixture = await render();
      await fill(fixture);

      submit(fixture).click();
      backend.expectOne(BYPASS).flush(null);
      await answer('/api/approvals', []);
      await settle();
      fixture.componentRef.setInput('approval', { ...pending, status: 'APPROVED' });
      fixture.detectChanges();

      expect(form(fixture)).toBeNull();
      expect(text(el(fixture).querySelector('[role="status"]'))).toBe('Talep onaylandı.');
    });
  });

  describe('when the server turns the code down', () => {
    async function refuse(fixture: ComponentFixture<AdminActions>): Promise<void> {
      await fill(fixture);
      submit(fixture).focus();
      submit(fixture).click();
      backend.expectOne(BYPASS).flush(REFUSED, FORBIDDEN);
      await settle();
      fixture.detectChanges();
    }

    it('keeps the form open, says the code was not accepted, empties the box and keeps the reason', async () => {
      const fixture = await render();

      await refuse(fixture);

      expect(alerts(fixture)).toEqual(['Kod kabul edilmedi.']);
      expect(form(fixture)).not.toBeNull();
      expect(codeBox(fixture).value).toBe('');
      expect(reasonBox(fixture).value).toBe('Seviye 5 onaycısı izinde');
      expect(submit(fixture).disabled).toBe(true);
    });

    it('marks the box, points it at the text, and puts the cursor in it', async () => {
      const fixture = await render();

      await refuse(fixture);

      expect(codeBox(fixture).getAttribute('aria-invalid')).toBe('true');
      const alert = el(fixture).querySelector('[role="alert"]') as HTMLElement;
      expect((codeBox(fixture).getAttribute('aria-describedby') ?? '').split(' ')).toContain(alert.id);
      expect(document.activeElement).toBe(codeBox(fixture));
    });

    it('takes the next code, and the text is gone as soon as it is sent', async () => {
      const fixture = await render();
      await refuse(fixture);

      type(fixture, codeBox(fixture), '135790');
      submit(fixture).click();
      fixture.detectChanges();

      expect(backend.expectOne(BYPASS).request.body).toEqual({ reason: 'Seviye 5 onaycısı izinde', code: '135790' });
      expect(alerts(fixture)).toEqual([]);
    });

    it('says a code that was used is so, empties the box and keeps the reason', async () => {
      const fixture = await render();
      await fill(fixture);

      submit(fixture).click();
      backend.expectOne(BYPASS).flush({ violation: 'CODE_USED' }, FORBIDDEN);
      await settle();
      fixture.detectChanges();

      expect(alerts(fixture)).toEqual(['Bu kod kullanıldı. Sıradaki kodu girin.']);
      expect(form(fixture)).not.toBeNull();
      expect(codeBox(fixture).value).toBe('');
      expect(codeBox(fixture).getAttribute('aria-invalid')).toBe('true');
      expect(reasonBox(fixture).value).toBe('Seviye 5 onaycısı izinde');
    });

    it('says until when code entry is closed, with the day when that is not today', async () => {
      vi.useFakeTimers({ toFake: ['Date'] });
      vi.setSystemTime(new Date(2026, 11, 9, 23, 50));
      try {
        const fixture = await render();
        await fill(fixture);

        submit(fixture).click();
        backend.expectOne(BYPASS).flush({ violation: 'CODE_LOCKED', lockedUntil: new Date(2026, 11, 10, 9, 5).toISOString() }, LOCKED);
        await settle();
        fixture.detectChanges();

        expect(alerts(fixture)).toEqual(['Kod girişi kapalı. Açılış saati: Yarın 09:05.']);
      } finally {
        vi.useRealTimers();
      }
    });

    it('says too many wrong codes were tried, on a 429, and keeps the form open', async () => {
      const fixture = await render();
      await fill(fixture);

      submit(fixture).click();
      backend.expectOne(BYPASS).flush({ violation: 'CODE_LOCKED' }, LOCKED);
      await settle();
      fixture.detectChanges();

      expect(alerts(fixture)).toEqual(['Çok sayıda hatalı kod girildi. Bir süre sonra yeniden deneyin.']);
      expect(form(fixture)).not.toBeNull();
      expect(codeBox(fixture).getAttribute('aria-invalid')).toBe('true');
    });

    it('says both in English', async () => {
      const fixture = await render();
      TestBed.inject(I18n).setLang('en');
      fixture.detectChanges();
      await fill(fixture);

      submit(fixture).click();
      backend.expectOne(BYPASS).flush(REFUSED, FORBIDDEN);
      await settle();
      fixture.detectChanges();
      expect(alerts(fixture)).toEqual(['The code was not accepted.']);

      type(fixture, codeBox(fixture), '135790');
      submit(fixture).click();
      backend.expectOne(BYPASS).flush({ violation: 'CODE_LOCKED' }, LOCKED);
      await settle();
      fixture.detectChanges();
      expect(alerts(fixture)).toEqual(['Too many wrong codes. Try again later.']);
    });

    it('says the time for deciding has run out when the deadline has passed', async () => {
      const fixture = await render();
      await fill(fixture);

      submit(fixture).click();
      backend.expectOne(BYPASS).flush({ violation: 'DEADLINE_PASSED' }, CONFLICT);
      await settle();
      fixture.detectChanges();

      expect(alerts(fixture)).toEqual(['Bu talep için karar verme süresi doldu.']);
    });

    it('says the decision could not be recorded for any other failure, and does not blame the code', async () => {
      const fixture = await render();
      await fill(fixture);

      submit(fixture).click();
      backend.expectOne(BYPASS).flush({ violation: 'NOT_PENDING' }, CONFLICT);
      await settle();
      fixture.detectChanges();

      expect(alerts(fixture)).toEqual(['Karar kaydedilemedi.']);
      expect(codeBox(fixture).getAttribute('aria-invalid')).toBe('false');
      expect(form(fixture)).not.toBeNull();
    });

    it('treats a 403 that is not about the code as any other failure', async () => {
      const fixture = await render();
      await fill(fixture);

      submit(fixture).click();
      backend.expectOne(BYPASS).flush({ violation: 'OWN_REQUEST' }, FORBIDDEN);
      await settle();
      fixture.detectChanges();

      expect(alerts(fixture)).toEqual(['Karar kaydedilemedi.']);
    });

    describe('and opened again', () => {
      /** Closes the form, which the button that opens it does as well. */
      const close = (fixture: ComponentFixture<AdminActions>) => {
        toggle(fixture).click();
        fixture.detectChanges();
      };

      it('starts clean after a refusal: no text, no mark, an empty box', async () => {
        const fixture = await render();
        await refuse(fixture);
        expect(alerts(fixture)).toEqual(['Kod kabul edilmedi.']);
        expect(codeBox(fixture).getAttribute('aria-invalid')).toBe('true');

        close(fixture);
        await open(fixture);

        expect(alerts(fixture)).toEqual([]);
        expect(codeBox(fixture).getAttribute('aria-invalid')).toBe('false');
        expect(codeBox(fixture).value).toBe('');
      });

      it('starts clean after a lock, which kept the code that was typed', async () => {
        const fixture = await render();
        await fill(fixture);
        submit(fixture).click();
        backend.expectOne(BYPASS).flush({ violation: 'CODE_LOCKED' }, LOCKED);
        await settle();
        fixture.detectChanges();
        expect(alerts(fixture)).toEqual(['Çok sayıda hatalı kod girildi. Bir süre sonra yeniden deneyin.']);
        expect(codeBox(fixture).value).toBe('482913');

        close(fixture);
        await open(fixture);

        expect(alerts(fixture)).toEqual([]);
        expect(codeBox(fixture).getAttribute('aria-invalid')).toBe('false');
        expect(codeBox(fixture).value).toBe('');
      });

      it('starts clean after any other failure: no text that the decision could not be recorded', async () => {
        const fixture = await render();
        await fill(fixture);
        submit(fixture).click();
        backend.expectOne(BYPASS).flush({ violation: 'NOT_PENDING' }, CONFLICT);
        await settle();
        fixture.detectChanges();
        expect(alerts(fixture)).toEqual(['Karar kaydedilemedi.']);

        close(fixture);
        await open(fixture);

        expect(alerts(fixture)).toEqual([]);
      });

      it('keeps the reason that was typed', async () => {
        const fixture = await render();
        await refuse(fixture);

        close(fixture);
        await open(fixture);

        expect(reasonBox(fixture).value).toBe('Seviye 5 onaycısı izinde');
      });
    });

    it('lets the button through again once it failed', async () => {
      const fixture = await render();
      await fill(fixture);

      submit(fixture).click();
      backend.expectOne(BYPASS).flush(null, { status: 500, statusText: 'Internal Server Error' });
      await settle();
      fixture.detectChanges();

      expect(submit(fixture).disabled).toBe(false);
    });
  });

  describe('in the demo', () => {
    it('shows the code to type beside the box while the form is open, and asks for it no longer once it closes', async () => {
      await configure(true);
      const fixture = await render();
      backend.expectNone(DEMO_CODE);

      toggle(fixture).click();
      fixture.detectChanges();
      backend.expectOne(DEMO_CODE).flush({ code: '482913', validUntil: endsIn(23) });
      fixture.detectChanges();
      expect(text(form(fixture)!.querySelector('.demo'))).toBe('Demo kodu: 482 913');

      toggle(fixture).click();
      fixture.detectChanges();
      expect(form(fixture)).toBeNull();
      toggle(fixture).click();
      fixture.detectChanges();
      backend.expectOne(DEMO_CODE);
    });

    it('shows no code outside the demo, and asks for none', async () => {
      await configure(false);
      const fixture = await render();

      toggle(fixture).click();
      fixture.detectChanges();

      expect(form(fixture)!.querySelector('.demo')).toBeNull();
      backend.expectNone(DEMO_CODE);
    });

    const attempts: [string, (request: TestRequest) => void][] = [
      ['refused', r => r.flush(REFUSED, FORBIDDEN)],
      ['locked', r => r.flush({ violation: 'CODE_LOCKED' }, LOCKED)],
      ['too late, the request being decided meanwhile', r => r.flush({ violation: 'NOT_PENDING' }, CONFLICT)],
      ['lost to a failure', r => r.flush(null, { status: 500, statusText: 'Internal Server Error' })]
    ];
    for (const [outcome, reply] of attempts) {
      it(`asks for the code again after an attempt that was ${outcome}, since the one shown was spent`, async () => {
        await configure(true);
        const fixture = await render();
        toggle(fixture).click();
        fixture.detectChanges();
        backend.expectOne(DEMO_CODE).flush({ code: '482913', validUntil: endsIn(23) });
        await fill(fixture);

        submit(fixture).click();
        reply(backend.expectOne(BYPASS));
        await settle();

        backend.expectOne(DEMO_CODE);
      });
    }

    it('asks for the code again after an attempt that was accepted, once the pending requests are loaded again', async () => {
      await configure(true);
      const fixture = await render();
      toggle(fixture).click();
      fixture.detectChanges();
      backend.expectOne(DEMO_CODE).flush({ code: '482913', validUntil: endsIn(23) });
      await fill(fixture);

      submit(fixture).click();
      backend.expectOne(BYPASS).flush(null);
      await answer('/api/approvals', []);
      await settle();

      backend.expectOne(DEMO_CODE);
    });

    it('shows the next code in the form that stays open after a refusal', async () => {
      await configure(true);
      const fixture = await render();
      toggle(fixture).click();
      fixture.detectChanges();
      backend.expectOne(DEMO_CODE).flush({ code: '482913', validUntil: endsIn(23) });
      await fill(fixture, '999999');

      submit(fixture).click();
      backend.expectOne(BYPASS).flush(REFUSED, FORBIDDEN);
      await settle();
      backend.expectOne(DEMO_CODE).flush({ code: '135790', validUntil: endsIn(30) });
      fixture.detectChanges();

      expect(text(form(fixture)!.querySelector('.demo'))).toBe('Demo kodu: 135 790');
    });
  });

  describe('rejecting alone', () => {
    const rejectButton = (fixture: ComponentFixture<AdminActions>) =>
      Array.from(el(fixture).querySelectorAll('button')).find(b => b.textContent?.includes('Talebi reddet')) as HTMLButtonElement;
    const rejectReason = (fixture: ComponentFixture<AdminActions>) => el(fixture).querySelector('.act .field input') as HTMLInputElement;

    it('sends the reason without a code, and says the request was rejected', async () => {
      const fixture = await render();
      type(fixture, rejectReason(fixture), '  Limit aşıldı  ');

      rejectButton(fixture).click();
      const sent = backend.expectOne('/api/approvals/r1/admin-reject');
      expect(sent.request.body).toEqual({ reason: 'Limit aşıldı' });
      sent.flush(null);
      await answer('/api/approvals', []);
      await settle();
      fixture.detectChanges();

      expect(text(el(fixture).querySelector('[role="status"]'))).toBe('Talep reddedildi.');
    });

    it('sends one rejection for two presses that come before the screen has drawn the first', async () => {
      const fixture = await render();
      type(fixture, rejectReason(fixture), 'Limit aşıldı');

      rejectButton(fixture).click();
      rejectButton(fixture).click();

      expect(backend.match('/api/approvals/r1/admin-reject')).toHaveLength(1);
    });

    it('sends nothing for a press that comes after the reason was emptied, before the screen has drawn it', async () => {
      const fixture = await render();
      type(fixture, rejectReason(fixture), 'Limit aşıldı');

      // the button is still on when it is pressed
      rejectReason(fixture).value = '  ';
      rejectReason(fixture).dispatchEvent(new Event('input'));
      rejectButton(fixture).click();

      backend.expectNone('/api/approvals/r1/admin-reject');
    });

    it('keeps its reason apart from the bypass reason', async () => {
      const fixture = await render();
      type(fixture, rejectReason(fixture), 'Limit aşıldı');

      toggle(fixture).click();
      fixture.detectChanges();

      expect(reasonBox(fixture).value).toBe('');
      expect(rejectButton(fixture).disabled).toBe(false);
    });
  });
});
