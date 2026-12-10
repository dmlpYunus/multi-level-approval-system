import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { ApprovalView, OrderView } from '../../api/models';
import { AppConfig } from '../../core/app-config';
import { DemoCode } from '../../core/demo-code';
import { I18n } from '../../core/i18n/i18n.service';
import { ApproverStore } from './approver.store';
import { DecisionPanel } from './decision-panel';

const order: OrderView = {
  id: 'o1', traderId: 't', symbol: 'ASELS', side: 'BUY', quantity: 2000, price: 142.3, amount: 284600,
  status: 'PENDING_APPROVAL', createdAt: '2026-10-31T10:56:00Z', level: 4, approvalRequestId: 'r1'
};
const approval: ApprovalView = {
  id: 'r1', subject: { type: 'trade-order', id: 'o1' }, title: 'ASELS BUY 2000 @ 142.30', details: [], level: 4, status: 'PENDING_APPROVAL', requesterId: 't',
  submittedAt: '2026-10-31T10:56:00Z', deadline: '2099-01-01T00:00:00Z', eligibleApprovers: 2, requiredApprovals: 2,
  approvals: 1, rejections: 0, quorumReduced: false, adminOnly: false, otpRequired: true, decidedByMe: false,
  eligibleApproverIds: null, votes: null
};
const priceChange: ApprovalView = {
  ...approval, subject: { type: 'price-change', id: 'shop-17' }, title: 'Kulaklık indirimi %20',
  details: [{ label: 'Ürün', value: 'Kulaklık' }]
};

describe('DecisionPanel', () => {
  let backend: HttpTestingController;

  beforeEach(() => {
    localStorage.setItem('mlas.lang', 'tr');
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting(), ApproverStore]
    });
    backend = TestBed.inject(HttpTestingController);
    // the store's first load is not what these tests are about
    backend.match(() => true).forEach(r => r.flush([]));
  });

  afterEach(() => TestBed.resetTestingModule());

  function render(request: ApprovalView = approval, withOrder: OrderView | null = order) {
    const fixture = TestBed.createComponent(DecisionPanel);
    fixture.componentRef.setInput('approval', request);
    fixture.componentRef.setInput('order', withOrder);
    fixture.componentRef.setInput('cautious', true);
    fixture.detectChanges();
    return fixture;
  }

  const button = (el: HTMLElement, text: string) =>
    Array.from(el.querySelectorAll('button')).find(b => b.textContent?.includes(text)) as HTMLButtonElement;
  const settle = () => new Promise(resolve => setTimeout(resolve));

  /** Types, or pastes, what the box for the code then holds. */
  function enterCode(fixture: ComponentFixture<DecisionPanel>, typed: string): HTMLInputElement {
    const box = fixture.nativeElement.querySelector('g-code-field input') as HTMLInputElement;
    box.value = typed;
    box.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    return box;
  }

  it('restates the consequence before an approval that completes the quorum', () => {
    const fixture = render();
    button(fixture.nativeElement, 'Onayla').click();
    fixture.detectChanges();

    expect(fixture.nativeElement.querySelector('.conseq').textContent)
      .toBe('Talep onaylanacak ve ₺284.600,00 tutarındaki ASELS alış emri iletilecek.');
    expect(button(fixture.nativeElement, 'Onayı tamamla')).toBeTruthy();
  });

  it('sends the optional reason with the decision', async () => {
    const fixture = render();
    const textarea: HTMLTextAreaElement = fixture.nativeElement.querySelector('textarea');
    textarea.value = 'Pozisyon kontrolü gerekli.';
    textarea.dispatchEvent(new Event('input'));
    button(fixture.nativeElement, 'Reddet').click();
    fixture.detectChanges();
    button(fixture.nativeElement, 'Reddi tamamla').click();

    const sent = backend.expectOne('/api/approvals/r1/reject');
    expect(sent.request.body).toEqual({ reason: 'Pozisyon kontrolü gerekli.' });
  });

  it('shows the new status when someone else decided first', async () => {
    const fixture = render();
    button(fixture.nativeElement, 'Onayla').click();
    fixture.detectChanges();
    enterCode(fixture, '482913');
    button(fixture.nativeElement, 'Onayı tamamla').click();

    backend.expectOne('/api/approvals/r1/approve').flush({ violation: 'NOT_PENDING' }, { status: 409, statusText: 'Conflict' });
    await new Promise(resolve => setTimeout(resolve));
    backend.expectOne('/api/approvals/r1').flush({ ...approval, status: 'APPROVED' });
    fixture.componentRef.setInput('approval', { ...approval, status: 'APPROVED' });
    await new Promise(resolve => setTimeout(resolve));
    fixture.detectChanges();

    expect(fixture.nativeElement.textContent).toContain('Talep, kararınızdan önce sonuçlandı.');
    expect(fixture.nativeElement.textContent).toContain('Onaylandı');
  });

  it('says the time ran out when the deadline passed while the request is still listed as pending', async () => {
    const fixture = render();
    button(fixture.nativeElement, 'Reddet').click();
    fixture.detectChanges();
    button(fixture.nativeElement, 'Reddi tamamla').click();

    backend.expectOne('/api/approvals/r1/reject').flush({ violation: 'DEADLINE_PASSED' }, { status: 409, statusText: 'Conflict' });
    await settle();
    fixture.detectChanges();

    expect(fixture.nativeElement.querySelector('[role="alert"]')?.textContent).toContain('Bu talep için karar verme süresi doldu.');
  });

  describe('a request that is not an order', () => {
    it('says only that it will be approved, and its receipt has no word about an order', async () => {
      const fixture = render(priceChange, null);
      button(fixture.nativeElement, 'Onayla').click();
      fixture.detectChanges();

      expect(fixture.nativeElement.querySelector('.conseq').textContent).toBe('Talep onaylanacak.');

      enterCode(fixture, '482913');
      button(fixture.nativeElement, 'Onayı tamamla').click();
      backend.expectOne('/api/approvals/r1/approve').flush(null);
      await new Promise(resolve => setTimeout(resolve));
      backend.expectOne('/api/approvals/r1').flush({ ...priceChange, status: 'APPROVED' });
      fixture.componentRef.setInput('approval', { ...priceChange, status: 'APPROVED' });
      await new Promise(resolve => setTimeout(resolve));
      fixture.detectChanges();

      const receipt: HTMLElement = fixture.nativeElement.querySelector('.receipt');
      expect(receipt.textContent).toContain('Onaylandı');
      expect(receipt.textContent).not.toContain('Emir iletildi.');
    });

    it('says only that it will be rejected', () => {
      const fixture = render(priceChange, null);
      button(fixture.nativeElement, 'Reddet').click();
      fixture.detectChanges();

      expect(fixture.nativeElement.querySelector('.conseq').textContent).toBe('Talep reddedilecek.');
    });

    it('still says how many approvals are needed, or that the request stays open', () => {
      const fixture = render({ ...priceChange, approvals: 0, eligibleApprovers: 3 }, null);
      button(fixture.nativeElement, 'Onayla').click();
      fixture.detectChanges();
      expect(fixture.nativeElement.querySelector('.conseq').textContent).toBe('Onayınız kaydedilecek. Kalan gerekli onay: 1.');

      button(fixture.nativeElement, 'Vazgeç').click();
      fixture.detectChanges();
      button(fixture.nativeElement, 'Reddet').click();
      fixture.detectChanges();
      expect(fixture.nativeElement.querySelector('.conseq').textContent).toBe('Reddiniz kaydedilecek. Talep açık kalacak.');
    });

    it('shows a settled receipt as its status alone, and one that waits for the others as such', () => {
      const receipt = (status: ApprovalView['status']) => {
        const fixture = render({ ...priceChange, status, decidedByMe: true }, null);
        return fixture.nativeElement.querySelector('.receipt').textContent as string;
      };

      expect(receipt('APPROVED')).toContain('Onaylandı');
      expect(receipt('REJECTED')).toContain('Reddedildi');
      expect(receipt('PENDING_APPROVAL')).toContain('Diğer onaycıların kararı bekleniyor.');
      for (const status of ['APPROVED', 'REJECTED', 'EXPIRED', 'CANCELLED'] as const) {
        expect(receipt(status), status).not.toMatch(/Emir iletil/);
      }
    });
  });

  describe('an order', () => {
    it('says the order will not be sent when it is rejected', () => {
      const fixture = render();
      button(fixture.nativeElement, 'Reddet').click();
      fixture.detectChanges();

      expect(fixture.nativeElement.querySelector('.conseq').textContent).toBe('Talep reddedilecek; emir iletilmeyecek.');
    });

    it('ends its receipt with whether the order was sent', () => {
      const receipt = (status: ApprovalView['status']) =>
        render({ ...approval, status, decidedByMe: true }).nativeElement.querySelector('.receipt').textContent as string;

      expect(receipt('APPROVED')).toContain('Emir iletildi.');
      expect(receipt('REJECTED')).toContain('Emir iletilmedi.');
    });

    it('keeps its order texts when its order could not be loaded', () => {
      const fixture = render(approval, null);
      button(fixture.nativeElement, 'Onayla').click();
      fixture.detectChanges();
      expect(fixture.nativeElement.querySelector('.conseq').textContent).toContain('emri iletilecek.');

      button(fixture.nativeElement, 'Vazgeç').click();
      fixture.detectChanges();
      button(fixture.nativeElement, 'Reddet').click();
      fixture.detectChanges();
      expect(fixture.nativeElement.querySelector('.conseq').textContent).toBe('Talep reddedilecek; emir iletilmeyecek.');

      const settled = render({ ...approval, status: 'APPROVED', decidedByMe: true }, null);
      expect(settled.nativeElement.querySelector('.receipt').textContent).toContain('Emir iletildi.');
    });
  });

  describe('a decision that takes a one-time code', () => {
    const APPROVE = '/api/approvals/r1/approve';
    const DEMO_CODE = '/api/auth/code/demo';
    const REFUSED = { violation: 'CODE_REFUSED' };
    const FORBIDDEN = { status: 403, statusText: 'Forbidden' };
    const LOCKED = { status: 429, statusText: 'Too Many Requests' };
    const endsIn = (seconds: number) => new Date(Date.now() + seconds * 1000).toISOString();

    /** The server says how the installation runs, as it does when the app starts. */
    async function configure(demo: boolean): Promise<void> {
      const loaded = TestBed.inject(AppConfig).load();
      backend.expectOne('/api/config').flush({ demo });
      await loaded;
    }

    /** Chooses a verdict, which opens the confirm step. */
    function choose(fixture: ComponentFixture<DecisionPanel>, verdict: 'Onayla' | 'Reddet' = 'Onayla'): void {
      button(fixture.nativeElement, verdict).click();
      fixture.detectChanges();
    }

    const field = (fixture: ComponentFixture<DecisionPanel>) => fixture.nativeElement.querySelector('g-code-field') as HTMLElement | null;
    const box = (fixture: ComponentFixture<DecisionPanel>) => fixture.nativeElement.querySelector('g-code-field input') as HTMLInputElement;
    const demoHint = (fixture: ComponentFixture<DecisionPanel>) =>
      field(fixture)?.querySelector('.demo')?.textContent?.replace(/\s+/g, ' ').trim();
    const alert = (fixture: ComponentFixture<DecisionPanel>) => fixture.nativeElement.querySelector('[role="alert"]') as HTMLElement | null;
    const confirmButton = (fixture: ComponentFixture<DecisionPanel>) => button(fixture.nativeElement, 'Onayı tamamla');
    const follows = (first: Element, second: Element) => !!(first.compareDocumentPosition(second) & Node.DOCUMENT_POSITION_FOLLOWING);

    /** Types the code and presses Onayı tamamla, which a click leaves with the focus; the server has not answered yet. */
    function approveWith(fixture: ComponentFixture<DecisionPanel>, code: string): void {
      enterCode(fixture, code);
      confirmButton(fixture).focus();
      confirmButton(fixture).click();
    }

    describe('in the confirm step', () => {
      it('asks for the code when approving, and not before the step opens', () => {
        const fixture = render();
        expect(field(fixture)).toBeNull();

        choose(fixture);

        const label = fixture.nativeElement.querySelector('g-code-field label') as HTMLLabelElement;
        expect(label.textContent?.trim()).toBe('Doğrulama kodu');
        expect(label.htmlFor).toBe(box(fixture).id);
        expect(box(fixture).getAttribute('inputmode')).toBe('numeric');
        expect(box(fixture).getAttribute('autocomplete')).toBe('one-time-code');
      });

      it('puts the code between what the approval means and the buttons that complete it', () => {
        const fixture = render();
        choose(fixture);

        const conseq = fixture.nativeElement.querySelector('.conseq'), actions = fixture.nativeElement.querySelector('.actions');
        expect(follows(conseq, field(fixture)!)).toBe(true);
        expect(follows(field(fixture)!, actions)).toBe(true);
      });

      it('puts the cursor in the box, where the person types next', () => {
        const fixture = render();

        choose(fixture);

        expect(document.activeElement).toBe(box(fixture));
      });

      it('does not ask when rejecting, and rejects without one', () => {
        const fixture = render();

        choose(fixture, 'Reddet');

        expect(field(fixture)).toBeNull();
        expect(button(fixture.nativeElement, 'Reddi tamamla').disabled).toBe(false);
        button(fixture.nativeElement, 'Reddi tamamla').click();
        expect(backend.expectOne('/api/approvals/r1/reject').request.body).toBeNull();
      });

      it('does not ask when the request asks for none, and approves without one', () => {
        const fixture = render({ ...approval, level: 3, otpRequired: false });

        choose(fixture);

        expect(field(fixture)).toBeNull();
        expect(confirmButton(fixture).disabled).toBe(false);
        confirmButton(fixture).click();
        expect(backend.expectOne(APPROVE).request.body).toBeNull();
      });

      it('starts with an empty box each time the step opens', () => {
        const fixture = render();
        choose(fixture);
        enterCode(fixture, '482913');

        button(fixture.nativeElement, 'Vazgeç').click();
        fixture.detectChanges();
        expect(field(fixture)).toBeNull();
        choose(fixture);

        expect(box(fixture).value).toBe('');
        expect(confirmButton(fixture).disabled).toBe(true);
      });
    });

    describe('typing it', () => {
      it('keeps Onayı tamamla off until six digits are there', () => {
        const fixture = render();
        choose(fixture);
        expect(confirmButton(fixture).disabled).toBe(true);

        enterCode(fixture, '48291');
        expect(confirmButton(fixture).disabled).toBe(true);

        enterCode(fixture, '482913');
        expect(confirmButton(fixture).disabled).toBe(false);

        enterCode(fixture, '4829');
        expect(confirmButton(fixture).disabled).toBe(true);
      });

      it('lets no click through while the code is short', () => {
        const fixture = render();
        choose(fixture);
        enterCode(fixture, '48291');

        confirmButton(fixture).click();

        backend.expectNone(APPROVE);
      });

      it('takes a code pasted as it is shown, in two groups, as six digits', () => {
        const fixture = render();
        choose(fixture);

        expect(enterCode(fixture, '482 913').value).toBe('482913');
        expect(confirmButton(fixture).disabled).toBe(false);
        confirmButton(fixture).click();

        expect(backend.expectOne(APPROVE).request.body).toEqual({ code: '482913' });
      });

      it('sends the code with the approval, and with the reason if there is one', () => {
        const fixture = render();
        const textarea: HTMLTextAreaElement = fixture.nativeElement.querySelector('textarea');
        textarea.value = 'Limit içinde.';
        textarea.dispatchEvent(new Event('input'));
        choose(fixture);

        approveWith(fixture, '482913');

        expect(backend.expectOne(APPROVE).request.body).toEqual({ reason: 'Limit içinde.', code: '482913' });
      });

      it('gives the receipt once the approval went through, with no word of the code', async () => {
        const fixture = render();
        choose(fixture);

        approveWith(fixture, '482913');
        backend.expectOne(APPROVE).flush(null);
        await settle();
        fixture.detectChanges();

        expect(fixture.nativeElement.querySelector('.receipt').textContent).toContain('Kararınız kaydedildi');
        expect(field(fixture)).toBeNull();
        expect(fixture.nativeElement.textContent).not.toContain('Kod kabul edilmedi.');
      });
    });

    describe('pressing Onayı tamamla more than once', () => {
      /** A press that reaches the handler of the button whether or not the button is off, as the template's listener can be called. */
      const pressAnyway = (fixture: ComponentFixture<DecisionPanel>) =>
        fixture.debugElement.query(el => el.name === 'button' && !!el.nativeElement.textContent?.includes('Onayı tamamla'))
          .triggerEventHandler('click');

      it('sends the decision once while it is on its way: the button is off, and a second click does nothing', () => {
        const fixture = render();
        choose(fixture);
        approveWith(fixture, '482913');
        fixture.detectChanges();

        expect(confirmButton(fixture).disabled).toBe(true);
        expect(confirmButton(fixture).getAttribute('aria-busy')).toBe('true');
        confirmButton(fixture).click();

        expect(backend.match(APPROVE)).toHaveLength(1);
      });

      it('sends it once when the second click comes before the button has turned off', () => {
        const fixture = render();
        choose(fixture);
        enterCode(fixture, '482913');

        confirmButton(fixture).click();
        confirmButton(fixture).click();

        expect(backend.match(APPROVE)).toHaveLength(1);
      });

      it('sends nothing for a press that reaches the handler while the code is short', () => {
        const fixture = render();
        choose(fixture);
        enterCode(fixture, '48291');
        expect(confirmButton(fixture).disabled).toBe(true);

        pressAnyway(fixture);

        backend.expectNone(APPROVE);
      });
    });

    describe('when the server turns it down', () => {
      async function refuse(fixture: ComponentFixture<DecisionPanel>): Promise<void> {
        choose(fixture);
        approveWith(fixture, '482913');
        backend.expectOne(APPROVE).flush(REFUSED, FORBIDDEN);
        await settle();
        fixture.detectChanges();
      }

      it('keeps the step open, says the code was not accepted, and empties the box', async () => {
        const fixture = render();

        await refuse(fixture);

        expect(alert(fixture)?.textContent?.trim()).toBe('Kod kabul edilmedi.');
        expect(fixture.nativeElement.querySelector('.conseq').textContent).toContain('Talep onaylanacak');
        expect(box(fixture).value).toBe('');
        expect(fixture.nativeElement.textContent).not.toContain('Karar kaydedilemedi.');
      });

      it('marks the box, and points it at the text', async () => {
        const fixture = render();

        await refuse(fixture);

        expect(box(fixture).getAttribute('aria-invalid')).toBe('true');
        expect((box(fixture).getAttribute('aria-describedby') ?? '').split(' ')).toContain(alert(fixture)!.id);
      });

      it('puts the cursor back in the box, since the button that was pressed is off again', async () => {
        const fixture = render();
        choose(fixture);
        approveWith(fixture, '482913');
        expect(document.activeElement).toBe(confirmButton(fixture));

        backend.expectOne(APPROVE).flush(REFUSED, FORBIDDEN);
        await settle();
        fixture.detectChanges();

        expect(confirmButton(fixture).disabled).toBe(true);
        expect(document.activeElement).toBe(box(fixture));
      });

      it('takes the next code, and the text is gone as soon as it is sent', async () => {
        const fixture = render();
        await refuse(fixture);

        approveWith(fixture, '135790');
        fixture.detectChanges();

        expect(backend.expectOne(APPROVE).request.body).toEqual({ code: '135790' });
        expect(alert(fixture)).toBeNull();
        expect(box(fixture).getAttribute('aria-invalid')).toBe('false');
      });

      it('says a code that was used is so, asks for the next one, and empties the box', async () => {
        const fixture = render();
        choose(fixture);

        approveWith(fixture, '482913');
        backend.expectOne(APPROVE).flush({ violation: 'CODE_USED' }, FORBIDDEN);
        await settle();
        fixture.detectChanges();

        expect(alert(fixture)?.textContent?.trim()).toBe('Bu kod kullanıldı. Sıradaki kodu girin.');
        expect(fixture.nativeElement.querySelector('.conseq')).not.toBeNull();
        expect(box(fixture).value).toBe('');
        expect(box(fixture).getAttribute('aria-invalid')).toBe('true');
        expect(document.activeElement).toBe(box(fixture));
      });

      it('says too many wrong codes were tried, on a 429, and keeps the step open', async () => {
        const fixture = render();
        choose(fixture);

        approveWith(fixture, '482913');
        backend.expectOne(APPROVE).flush({ violation: 'CODE_LOCKED' }, LOCKED);
        await settle();
        fixture.detectChanges();

        expect(alert(fixture)?.textContent?.trim()).toBe('Çok sayıda hatalı kod girildi. Bir süre sonra yeniden deneyin.');
        expect(fixture.nativeElement.querySelector('.conseq')).not.toBeNull();
        expect(box(fixture).getAttribute('aria-invalid')).toBe('true');
        expect((box(fixture).getAttribute('aria-describedby') ?? '').split(' ')).toContain(alert(fixture)!.id);
        expect(fixture.nativeElement.textContent).not.toContain('Kod kabul edilmedi.');
      });

      it('says until when code entry is closed, on a 429 that says it, in the local time', async () => {
        vi.useFakeTimers({ toFake: ['Date'] });
        vi.setSystemTime(new Date(2026, 11, 9, 14, 10));
        try {
          const fixture = render();
          choose(fixture);

          approveWith(fixture, '482913');
          backend.expectOne(APPROVE).flush({ violation: 'CODE_LOCKED', lockedUntil: new Date(2026, 11, 9, 14, 35).toISOString() }, LOCKED);
          await settle();
          fixture.detectChanges();

          expect(alert(fixture)?.textContent?.trim()).toBe('Kod girişi kapalı. Açılış saati: 14:35.');
          expect(box(fixture).value).toBe('482913');
        } finally {
          vi.useRealTimers();
        }
      });

      it('says both in English', async () => {
        const fixture = render();
        TestBed.inject(I18n).setLang('en');
        fixture.detectChanges();
        button(fixture.nativeElement, 'Approve').click();
        fixture.detectChanges();
        enterCode(fixture, '482913');

        button(fixture.nativeElement, 'Confirm approval').click();
        backend.expectOne(APPROVE).flush(REFUSED, FORBIDDEN);
        await settle();
        fixture.detectChanges();
        expect(alert(fixture)?.textContent?.trim()).toBe('The code was not accepted.');

        enterCode(fixture, '135790');
        button(fixture.nativeElement, 'Confirm approval').click();
        backend.expectOne(APPROVE).flush({ violation: 'CODE_LOCKED' }, LOCKED);
        await settle();
        fixture.detectChanges();
        expect(alert(fixture)?.textContent?.trim()).toBe('Too many wrong codes. Try again later.');
      });

      it('clears the text when the person backs out and chooses again', async () => {
        const fixture = render();
        await refuse(fixture);

        button(fixture.nativeElement, 'Vazgeç').click();
        fixture.detectChanges();
        choose(fixture);

        expect(alert(fixture)).toBeNull();
        expect(box(fixture).getAttribute('aria-invalid')).toBe('false');
      });

      it('treats a 403 that is not about the code as any other failure, and closes the step', async () => {
        const fixture = render();
        choose(fixture);

        approveWith(fixture, '482913');
        backend.expectOne(APPROVE).flush({ violation: 'NOT_ELIGIBLE' }, FORBIDDEN);
        await settle();
        fixture.detectChanges();

        expect(fixture.nativeElement.querySelector('.confirm')).toBeNull();
        expect(alert(fixture)?.textContent?.trim()).toBe('Karar kaydedilemedi.');
      });

      it('treats a 409 as before: the step closes and the request is loaded again', async () => {
        const fixture = render();
        choose(fixture);

        approveWith(fixture, '482913');
        backend.expectOne(APPROVE).flush({ violation: 'NOT_PENDING' }, { status: 409, statusText: 'Conflict' });
        await settle();
        fixture.detectChanges();

        expect(fixture.nativeElement.querySelector('.confirm')).toBeNull();
        backend.expectOne('/api/approvals/r1');
      });
    });

    describe('in the demo', () => {
      it('shows the code to type beside the box, and asks for it only while the step is open', async () => {
        await configure(true);
        const fixture = render();
        backend.expectNone(DEMO_CODE);

        choose(fixture);
        backend.expectOne(DEMO_CODE).flush({ code: '482913', validUntil: endsIn(23) });
        fixture.detectChanges();
        expect(demoHint(fixture)).toBe('Demo kodu: 482 913');

        button(fixture.nativeElement, 'Vazgeç').click();
        fixture.detectChanges();
        // nobody watches any more: the code is forgotten, and it is not asked for again
        expect(TestBed.inject(DemoCode).code()).toBeNull();
        choose(fixture, 'Reddet');
        backend.expectNone(DEMO_CODE);
      });

      it('says the next code is coming while the server has none to give', async () => {
        await configure(true);
        const fixture = render();

        choose(fixture);
        backend.expectOne(DEMO_CODE).flush({ code: null, validUntil: endsIn(12) });
        fixture.detectChanges();

        expect(demoHint(fixture)).toBe('Sıradaki demo kodu birkaç saniye içinde görünecek.');
      });

      it('shows no code outside the demo, and asks for none', async () => {
        await configure(false);
        const fixture = render();

        choose(fixture);

        expect(field(fixture)).not.toBeNull();
        expect(demoHint(fixture)).toBeUndefined();
        backend.expectNone(DEMO_CODE);
      });

      const attempts: [string, (request: TestRequest) => void][] = [
        ['accepted', r => r.flush(null)],
        ['refused', r => r.flush(REFUSED, FORBIDDEN)],
        ['locked', r => r.flush({ violation: 'CODE_LOCKED' }, LOCKED)],
        ['too late, the request being decided meanwhile', r => r.flush({ violation: 'NOT_PENDING' }, { status: 409, statusText: 'Conflict' })],
        ['lost to a failure', r => r.flush(null, { status: 500, statusText: 'Internal Server Error' })]
      ];
      for (const [outcome, answer] of attempts) {
        it(`asks for the code again after an attempt that was ${outcome}, since the one shown was spent`, async () => {
          await configure(true);
          const fixture = render();
          choose(fixture);
          backend.expectOne(DEMO_CODE).flush({ code: '482913', validUntil: endsIn(23) });
          fixture.detectChanges();

          approveWith(fixture, '482913');
          answer(backend.expectOne(APPROVE));
          await settle();

          backend.expectOne(DEMO_CODE);
        });
      }

      it('shows the next code in the box that stays open after a refusal', async () => {
        await configure(true);
        const fixture = render();
        choose(fixture);
        backend.expectOne(DEMO_CODE).flush({ code: '482913', validUntil: endsIn(23) });

        approveWith(fixture, '999999');
        backend.expectOne(APPROVE).flush(REFUSED, FORBIDDEN);
        await settle();
        backend.expectOne(DEMO_CODE).flush({ code: '135790', validUntil: endsIn(30) });
        fixture.detectChanges();

        expect(demoHint(fixture)).toBe('Demo kodu: 135 790');
      });

      it('does not ask again after a rejection, which sent no code', async () => {
        await configure(true);
        const refresh = vi.spyOn(TestBed.inject(DemoCode), 'refresh');
        const fixture = render();
        choose(fixture, 'Reddet');

        button(fixture.nativeElement, 'Reddi tamamla').click();
        backend.expectOne('/api/approvals/r1/reject').flush(null);
        await settle();

        expect(refresh).not.toHaveBeenCalled();
      });
    });
  });
});
