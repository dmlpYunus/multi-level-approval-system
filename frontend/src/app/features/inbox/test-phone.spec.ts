import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { InboxMessage } from '../../api/models';
import { Clock } from '../../core/clock.service';
import { I18n } from '../../core/i18n/i18n.service';
import { answer, buttonIn, click, el, pressEscape, settle, show, stubDialog, text } from '../../ui/page.testing';
import { InboxStore } from './inbox.store';
import { at, inboxApp, sms } from './inbox.testing';
import { TestPhone } from './test-phone';

describe('TestPhone', () => {
  const app = inboxApp();
  let backend: HttpTestingController;
  let opener: HTMLButtonElement;

  beforeEach(() => {
    stubDialog();
    localStorage.setItem('mlas.lang', 'tr');
    app.user.set({ role: 'APPROVER' });
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting(), InboxStore, ...app.providers,
        { provide: Clock, useValue: { now: signal(new Date(2026, 10, 7, 14, 8, 30).getTime()) } }]
    });
    backend = TestBed.inject(HttpTestingController);
    TestBed.inject(InboxStore);
    opener = document.body.appendChild(document.createElement('button'));
  });

  afterEach(() => {
    opener.remove();
    TestBed.resetTestingModule();
  });

  const call = (method: string, url: string): TestRequest => backend.expectOne(r => r.method === method && r.url === url);
  const dialog = (fixture: ComponentFixture<TestPhone>) => el(fixture).querySelector('dialog')!;
  const cardsOf = (fixture: ComponentFixture<TestPhone>) => Array.from(el(fixture).querySelectorAll('a.ph-n')) as HTMLAnchorElement[];

  /**
   * The phone of a person, opened from {@code opener}, with {@code messages} answered. The server marks the messages that are
   * not read as read when asked to, so a phone with some of those asks, and is answered, and counts again.
   */
  async function openedWith(messages: InboxMessage[]): Promise<ComponentFixture<TestPhone>> {
    TestBed.tick();
    await settle();
    const unread = messages.filter(m => !m.read).length;
    call('GET', '/api/inbox/unread').flush({ email: 0, sms: unread });
    const fixture = TestBed.createComponent(TestPhone);
    fixture.detectChanges();
    opener.focus();
    fixture.componentInstance.open(opener);
    fixture.detectChanges();
    await settle();
    await answer(call('GET', '/api/inbox/sms'), messages);
    if (unread) {
      await answer(call('POST', '/api/inbox/sms/read'), null);
      await answer(call('GET', '/api/inbox/unread'), { email: 0, sms: 0 });
    }
    await show(fixture);
    return fixture;
  }

  it('shows the SMS as cards, newest first, and marks them read', async () => {
    const fixture = await openedWith([
      sms('s2', { at: at(14, 8), text: 'Hatırlatma: Satış emri, ASELS. Emir, son tarih 7 Kasım 2026 14:38.' }),
      sms('s1', { at: at(9, 5, 6), text: 'Onayınızı bekleyen talep: Fiyat değişikliği.' })
    ]);

    expect(dialog(fixture).open).toBe(true);
    expect(text(dialog(fixture).querySelector('h2'))).toBe('Telefon');
    expect(cardsOf(fixture).map(card => ({ label: text(card.querySelector('.ph-top > :first-child')), time: text(card.querySelector('time')), text: text(card.querySelector('.ph-text')) })))
      .toEqual([
        { label: 'Mesajlar', time: '7 Kas 14:08', text: 'Hatırlatma: Satış emri, ASELS. Emir, son tarih 7 Kasım 2026 14:38.' },
        { label: 'Mesajlar', time: '6 Kas 09:05', text: 'Onayınızı bekleyen talep: Fiyat değişikliği.' }
      ]);
    // opening the phone is what reads them
    expect(TestBed.inject(InboxStore).list('sms')()?.map(m => m.read)).toEqual([true, true]);
    expect(TestBed.inject(InboxStore).unread().sms).toBe(0);
  });

  it('shows the time and the date on the phone, as a phone does', async () => {
    const fixture = await openedWith([sms('s1', { read: true })]);

    expect(text(el(fixture).querySelector('.ph-time'))).toBe('14:08');
    expect(text(el(fixture).querySelector('.ph-date'))).toBe('7 Kasım Cumartesi');
  });

  it('says the date in the other language', async () => {
    const fixture = await openedWith([sms('s1', { read: true })]);

    TestBed.inject(I18n).setLang('en');
    TestBed.tick();
    await settle();
    await answer(call('GET', '/api/inbox/sms'), [sms('s1', { read: true, text: 'Awaiting your approval: Order, GARAN.' })]);
    await show(fixture);

    expect(text(dialog(fixture).querySelector('h2'))).toBe('Phone');
    expect(text(el(fixture).querySelector('.ph-date'))).toBe('Saturday 7 November');
    expect(text(cardsOf(fixture)[0].querySelector('.ph-top > :first-child'))).toBe('Messages');
    expect(text(cardsOf(fixture)[0].querySelector('.ph-text'))).toBe('Awaiting your approval: Order, GARAN.');
    expect(buttonIn(dialog(fixture), 'Close')).toBeDefined();
  });

  it('opens the request of a card, and closes', async () => {
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
    const fixture = await openedWith([sms('s2', { link: '/approvals/r2' }), sms('s1', { link: '/admin' })]);

    expect(cardsOf(fixture).map(card => card.getAttribute('href'))).toEqual(['/approvals/r2', '/admin']);
    cardsOf(fixture)[1].click();
    fixture.detectChanges();

    expect(navigate).toHaveBeenCalledTimes(1);
    expect(TestBed.inject(Router).serializeUrl(navigate.mock.calls[0][0] as never)).toBe('/admin');
    expect(dialog(fixture).open).toBe(false);
    expect(TestBed.inject(InboxStore).isOpen('sms')).toBe(false);
  });

  it('hands focus to the main when a card opens its request, as a toast does, and not back to the icon', async () => {
    vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
    const main = document.body.appendChild(document.createElement('main'));
    main.tabIndex = -1;
    const fixture = await openedWith([sms('s1')]);

    cardsOf(fixture)[0].click();
    fixture.detectChanges();

    expect(document.activeElement).toBe(main);
    main.remove();
  });

  it('says when there are none', async () => {
    const fixture = await openedWith([]);

    expect(text(el(fixture).querySelector('.ph-empty'))).toBe('Mesaj yok.');
    expect(cardsOf(fixture)).toHaveLength(0);
    // a phone with nothing on it is still a phone
    expect(el(fixture).querySelector('.ph-time')).not.toBeNull();
  });

  it('says it is loading until the server answers, and when it cannot', async () => {
    TestBed.tick();
    await settle();
    call('GET', '/api/inbox/unread').flush({ email: 0, sms: 1 });
    const fixture = TestBed.createComponent(TestPhone);
    fixture.detectChanges();
    fixture.componentInstance.open(opener);
    fixture.detectChanges();
    await settle();
    expect(text(dialog(fixture).querySelector('.body'))).toBe('Yükleniyor');

    await answer(call('GET', '/api/inbox/sms'), null, { status: 500, statusText: 'Internal Server Error' });
    await show(fixture);
    expect(text(el(fixture).querySelector('[role="alert"]'))).toBe('Bilgiler alınamadı.');
    expect(cardsOf(fixture)).toHaveLength(0);

    click(fixture, buttonIn(dialog(fixture), 'Tekrar dene'));
    await settle();
    await answer(call('GET', '/api/inbox/sms'), [sms('s1', { read: true })]);
    await show(fixture);
    expect(cardsOf(fixture)).toHaveLength(1);
  });

  describe('closing', () => {
    it('Escape closes it and gives the focus back to the icon that opened it', async () => {
      const fixture = await openedWith([sms('s1', { read: true })]);
      expect(document.activeElement).not.toBe(opener);

      pressEscape();
      fixture.detectChanges();

      expect(dialog(fixture).open).toBe(false);
      expect(document.activeElement).toBe(opener);
      expect(TestBed.inject(InboxStore).isOpen('sms')).toBe(false);
    });

    it('Kapat closes it and gives the focus back to the icon', async () => {
      const fixture = await openedWith([sms('s1', { read: true })]);

      click(fixture, buttonIn(dialog(fixture), 'Kapat'));

      expect(dialog(fixture).open).toBe(false);
      expect(document.activeElement).toBe(opener);
    });

    it('a press on the page behind it, outside the drawer, closes it', async () => {
      const fixture = await openedWith([sms('s1', { read: true })]);

      dialog(fixture).querySelector('.phone')!.dispatchEvent(new MouseEvent('click', { bubbles: true }));
      expect(dialog(fixture).open).toBe(true);

      dialog(fixture).dispatchEvent(new MouseEvent('pointerdown', { bubbles: true }));
      dialog(fixture).dispatchEvent(new MouseEvent('click', { bubbles: true }));
      expect(dialog(fixture).open).toBe(false);
      expect(document.activeElement).toBe(opener);
    });
  });
});
