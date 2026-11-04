import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { ApprovalView, OrderView } from '../../api/models';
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

  describe('a request that is not an order', () => {
    it('says only that it will be approved, and its receipt has no word about an order', async () => {
      const fixture = render(priceChange, null);
      button(fixture.nativeElement, 'Onayla').click();
      fixture.detectChanges();

      expect(fixture.nativeElement.querySelector('.conseq').textContent).toBe('Talep onaylanacak.');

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
});
