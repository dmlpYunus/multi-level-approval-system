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

  function render() {
    const fixture = TestBed.createComponent(DecisionPanel);
    fixture.componentRef.setInput('approval', approval);
    fixture.componentRef.setInput('order', order);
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
});
