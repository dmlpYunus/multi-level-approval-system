import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { InboxMessage } from '../../api/models';
import { I18n } from '../../core/i18n/i18n.service';
import { answer, buttonIn, click, el, factsIn, pressEscape, settle, show, stubDialog, text } from '../../ui/page.testing';
import { InboxStore } from './inbox.store';
import { at, email, inboxApp } from './inbox.testing';
import { Mailbox } from './mailbox';

describe('Mailbox', () => {
  const app = inboxApp();
  let backend: HttpTestingController;
  let opener: HTMLButtonElement;

  beforeEach(() => {
    stubDialog();
    localStorage.setItem('mlas.lang', 'tr');
    app.user.set({ role: 'APPROVER' });
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting(), InboxStore, ...app.providers]
    });
    backend = TestBed.inject(HttpTestingController);
    // what the store asks first, which these specs have no interest in
    TestBed.inject(InboxStore);
    opener = document.body.appendChild(document.createElement('button'));
  });

  afterEach(() => {
    opener.remove();
    TestBed.resetTestingModule();
  });

  const call = (method: string, url: string): TestRequest => backend.expectOne(r => r.method === method && r.url === url);
  const dialog = (fixture: ComponentFixture<Mailbox>) => el(fixture).querySelector('dialog')!;
  const rowsOf = (fixture: ComponentFixture<Mailbox>) => Array.from(el(fixture).querySelectorAll('.mitem'));

  /** The mailbox of a person, opened from {@code opener}, with {@code messages} answered. */
  async function openedWith(messages: InboxMessage[]): Promise<ComponentFixture<Mailbox>> {
    TestBed.tick();
    await settle();
    call('GET', '/api/inbox/unread').flush({ email: messages.filter(m => !m.read).length, sms: 0 });
    const fixture = TestBed.createComponent(Mailbox);
    fixture.detectChanges();
    opener.focus();
    fixture.componentInstance.open(opener);
    fixture.detectChanges();
    await settle();
    await answer(call('GET', '/api/inbox/email'), messages);
    await show(fixture);
    return fixture;
  }

  it('lists the newest first with the unread marked', async () => {
    const fixture = await openedWith([
      email('m3', { at: at(14, 8), subject: 'Onayınızı bekleyen talep: Alış emri, GARAN' }),
      email('m2', { at: at(13, 40), read: true, subject: 'Hatırlatma: Satış emri, ASELS' }),
      email('m1', { at: at(9, 5, 6), read: true, subject: 'Onayınızı bekleyen talep: Fiyat değişikliği' })
    ]);

    expect(dialog(fixture).open).toBe(true);
    expect(text(dialog(fixture).querySelector('h2'))).toBe('E-posta kutusu');
    expect(rowsOf(fixture).map(row => ({
      from: text(row.querySelector('.from')), subject: text(row.querySelector('.subj')),
      time: text(row.querySelector('time')), read: row.classList.contains('read')
    }))).toEqual([
      { from: 'Multi-Level Approval System', subject: 'Onayınızı bekleyen talep: Alış emri, GARAN', time: '7 Kas 14:08', read: false },
      { from: 'Multi-Level Approval System', subject: 'Hatırlatma: Satış emri, ASELS', time: '7 Kas 13:40', read: true },
      { from: 'Multi-Level Approval System', subject: 'Onayınızı bekleyen talep: Fiyat değişikliği', time: '6 Kas 09:05', read: true }
    ]);
  });

  it('tells a screen reader which of them are unread, and not which are read', async () => {
    const fixture = await openedWith([email('m2'), email('m1', { read: true })]);

    const [unread, read] = rowsOf(fixture);
    expect(text(unread.querySelector('.dot'))).toBe('Okunmamış');
    expect(unread.querySelector('.dot')!.getAttribute('aria-hidden')).toBeNull();
    expect(text(read.querySelector('.dot'))).toBe('');
  });

  it('opens a mail with its sender, recipient and text, and marks it read', async () => {
    const fixture = await openedWith([email('m1')]);

    click(fixture, rowsOf(fixture)[0] as HTMLButtonElement);

    const mail = el(fixture).querySelector('article.mail')!;
    expect(text(mail.querySelector('h3'))).toBe('Onayınızı bekleyen talep: Alış emri, GARAN');
    expect(factsIn(mail)).toEqual({
      Kimden: 'Multi-Level Approval System <no-reply@example.com>', Kime: 'Elif Demir <elif@example.com>'
    });
    expect(text(mail.querySelector('time'))).toBe('7 Kas 14:08');
    const body = mail.querySelector<HTMLElement>('.text')!;
    expect(body.textContent).toBe(email('m1').text);
    expect(getComputedStyle(body).whiteSpace).toBe('pre-line');
    expect(rowsOf(fixture)).toHaveLength(0);
    // opening it is what reads it
    await settle();
    await answer(call('POST', '/api/inbox/email/m1/read'), null);
    await settle();
    call('GET', '/api/inbox/unread').flush({ email: 0, sms: 0 });
    await show(fixture);
    expect(TestBed.inject(InboxStore).list('email')()?.[0].read).toBe(true);
    expect(TestBed.inject(InboxStore).unread().email).toBe(0);
  });

  it('goes back to the inbox', async () => {
    const fixture = await openedWith([email('m2', { read: true }), email('m1', { read: true })]);
    click(fixture, rowsOf(fixture)[1] as HTMLButtonElement);
    expect(el(fixture).querySelector('article.mail')).not.toBeNull();

    const back = buttonIn(dialog(fixture), 'Gelen kutusu');
    expect(back).toBeDefined();
    click(fixture, back);

    expect(el(fixture).querySelector('article.mail')).toBeNull();
    expect(rowsOf(fixture)).toHaveLength(2);
    expect(buttonIn(dialog(fixture), 'Gelen kutusu')).toBeUndefined();
  });

  it('moves focus to the way back when a mail opens, and to that mail when going back: never to what is gone', async () => {
    const fixture = await openedWith([email('m2', { read: true }), email('m1', { read: true })]);

    click(fixture, rowsOf(fixture)[1] as HTMLButtonElement);
    expect(document.activeElement).toBe(buttonIn(dialog(fixture), 'Gelen kutusu'));

    click(fixture, buttonIn(dialog(fixture), 'Gelen kutusu'));
    expect(document.activeElement).toBe(rowsOf(fixture)[1]);
  });

  it('opens the inbox, not the mail that was open, the next time', async () => {
    const fixture = await openedWith([email('m1', { read: true })]);
    click(fixture, rowsOf(fixture)[0] as HTMLButtonElement);
    click(fixture, buttonIn(dialog(fixture), 'Kapat'));

    fixture.componentInstance.open(opener);
    fixture.detectChanges();
    await settle();
    await answer(call('GET', '/api/inbox/email'), [email('m1', { read: true })]);
    await show(fixture);

    expect(el(fixture).querySelector('article.mail')).toBeNull();
    expect(rowsOf(fixture)).toHaveLength(1);
  });

  it('opens the request from the mail, and closes', async () => {
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
    const fixture = await openedWith([email('m1', { read: true, link: '/approvals/r9' })]);
    click(fixture, rowsOf(fixture)[0] as HTMLButtonElement);

    const link = Array.from(el(fixture).querySelectorAll('a')).find(a => text(a) === 'Talebi açın')!;
    expect(link.getAttribute('href')).toBe('/approvals/r9');
    link.click();
    fixture.detectChanges();

    expect(navigate).toHaveBeenCalledTimes(1);
    expect(TestBed.inject(Router).serializeUrl(navigate.mock.calls[0][0] as never)).toBe('/approvals/r9');
    expect(dialog(fixture).open).toBe(false);
    expect(TestBed.inject(InboxStore).isOpen('email')).toBe(false);
  });

  it.each([
    ['/approvals/r9', 'Talebi açın', 'Open the request'],
    ['/admin', 'Bekleyen talepleri açın', 'Open the pending requests'],
    ['/admin/audit', 'Denetim kaydını açın', 'Open the audit trail']
  ])('says what the link of the mail opens, by where it goes: %s is "%s"', async (link, turkish, english) => {
    const fixture = await openedWith([email('m1', { read: true, link })]);
    click(fixture, rowsOf(fixture)[0] as HTMLButtonElement);

    const mail = () => el(fixture).querySelector('article.mail')!;
    expect(Array.from(mail().querySelectorAll('a')).map(a => ({ text: text(a), href: a.getAttribute('href') })))
      .toEqual([{ text: turkish, href: link }]);

    TestBed.inject(I18n).setLang('en');
    TestBed.tick();
    await settle();
    await answer(call('GET', '/api/inbox/email'), [email('m1', { read: true, link })]);
    await show(fixture);

    expect(Array.from(mail().querySelectorAll('a')).map(a => text(a))).toEqual([english]);
  });

  it('hands focus to the main when it opens a request, as a toast does: the page that opens decides from there, and the icon is not it', async () => {
    vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
    const main = document.body.appendChild(document.createElement('main'));
    main.tabIndex = -1;
    const fixture = await openedWith([email('m1', { read: true })]);
    click(fixture, rowsOf(fixture)[0] as HTMLButtonElement);

    Array.from(el(fixture).querySelectorAll('a')).find(a => text(a) === 'Talebi açın')!.click();
    fixture.detectChanges();

    expect(document.activeElement).toBe(main);
    main.remove();
  });

  it('says when the inbox is empty', async () => {
    const fixture = await openedWith([]);

    expect(text(el(fixture).querySelector('.empty'))).toBe('Gelen kutusu boş.');
    expect(rowsOf(fixture)).toHaveLength(0);
  });

  it('says it is loading until the server answers, and when it cannot', async () => {
    TestBed.tick();
    await settle();
    call('GET', '/api/inbox/unread').flush({ email: 1, sms: 0 });
    const fixture = TestBed.createComponent(Mailbox);
    fixture.detectChanges();
    fixture.componentInstance.open(opener);
    fixture.detectChanges();
    await settle();
    expect(text(dialog(fixture).querySelector('.body'))).toBe('Yükleniyor');

    await answer(call('GET', '/api/inbox/email'), null, { status: 500, statusText: 'Internal Server Error' });
    await show(fixture);
    expect(text(el(fixture).querySelector('[role="alert"]'))).toBe('Bilgiler alınamadı.');

    click(fixture, buttonIn(dialog(fixture), 'Tekrar dene'));
    await settle();
    await answer(call('GET', '/api/inbox/email'), [email('m1')]);
    await show(fixture);
    expect(rowsOf(fixture)).toHaveLength(1);
    expect(el(fixture).querySelector('[role="alert"]')).toBeNull();
  });

  it('names itself for a screen reader by its heading', async () => {
    const fixture = await openedWith([]);

    const heading = dialog(fixture).querySelector('h2')!;
    expect(dialog(fixture).getAttribute('aria-labelledby')).toBe(heading.id);
    expect(heading.id).not.toBe('');
  });

  describe('closing', () => {
    it('Escape closes it and gives the focus back to the icon that opened it', async () => {
      const fixture = await openedWith([email('m1')]);
      expect(document.activeElement).not.toBe(opener);

      pressEscape();
      fixture.detectChanges();

      expect(dialog(fixture).open).toBe(false);
      expect(document.activeElement).toBe(opener);
      expect(TestBed.inject(InboxStore).isOpen('email')).toBe(false);
    });

    it('Kapat closes it and gives the focus back to the icon', async () => {
      const fixture = await openedWith([email('m1')]);

      click(fixture, buttonIn(dialog(fixture), 'Kapat'));

      expect(dialog(fixture).open).toBe(false);
      expect(document.activeElement).toBe(opener);
    });

    it('a press on the page behind it, outside the drawer, closes it', async () => {
      const fixture = await openedWith([email('m1')]);

      // the backdrop belongs to the dialog itself: a press on the drawer's own content is not one
      dialog(fixture).querySelector('h2')!.dispatchEvent(new MouseEvent('click', { bubbles: true }));
      expect(dialog(fixture).open).toBe(true);

      dialog(fixture).dispatchEvent(new MouseEvent('pointerdown', { bubbles: true }));
      dialog(fixture).dispatchEvent(new MouseEvent('click', { bubbles: true }));
      expect(dialog(fixture).open).toBe(false);
      expect(document.activeElement).toBe(opener);
    });

    it('a press that began in the drawer and ended on the backdrop, as a selection of text does, does not', async () => {
      const fixture = await openedWith([email('m1')]);

      dialog(fixture).querySelector('h2')!.dispatchEvent(new MouseEvent('pointerdown', { bubbles: true }));
      dialog(fixture).dispatchEvent(new MouseEvent('click', { bubbles: true }));

      expect(dialog(fixture).open).toBe(true);
    });
  });

  it('shows the messages again in the other language', async () => {
    const fixture = await openedWith([email('m1', { read: true })]);
    expect(text(dialog(fixture).querySelector('.subj'))).toBe('Onayınızı bekleyen talep: Alış emri, GARAN');

    TestBed.inject(I18n).setLang('en');
    TestBed.tick();
    await settle();
    const again = call('GET', '/api/inbox/email');
    expect(again.request.params.get('lang')).toBe('en');
    await answer(again, [email('m1', { read: true, subject: 'Awaiting your approval: Order, GARAN' })]);
    await show(fixture);

    expect(text(dialog(fixture).querySelector('h2'))).toBe('Mailbox');
    expect(text(dialog(fixture).querySelector('.subj'))).toBe('Awaiting your approval: Order, GARAN');
    expect(buttonIn(dialog(fixture), 'Close')).toBeDefined();
  });

  it('shows the mail that is open again in the other language, and says its labels in it', async () => {
    const fixture = await openedWith([email('m1', { read: true })]);
    click(fixture, rowsOf(fixture)[0] as HTMLButtonElement);

    TestBed.inject(I18n).setLang('en');
    TestBed.tick();
    await settle();
    await answer(call('GET', '/api/inbox/email'), [email('m1', { read: true, subject: 'Awaiting your approval: Order', text: 'Dear Elif Demir,' })]);
    await show(fixture);

    const mail = el(fixture).querySelector('article.mail')!;
    expect(text(mail.querySelector('h3'))).toBe('Awaiting your approval: Order');
    expect(Object.keys(factsIn(mail))).toEqual(['From', 'To']);
    expect(text(mail.querySelector('.text'))).toBe('Dear Elif Demir,');
    expect(buttonIn(dialog(fixture), 'Inbox')).toBeDefined();
    expect(Array.from(mail.querySelectorAll('a')).map(a => text(a))).toEqual(['Open the request']);
  });

  it('goes back to the list when the mail that is open is not in the list any more', async () => {
    const fixture = await openedWith([email('m1', { read: true })]);
    click(fixture, rowsOf(fixture)[0] as HTMLButtonElement);

    TestBed.inject(I18n).setLang('en');
    TestBed.tick();
    await settle();
    await answer(call('GET', '/api/inbox/email'), [email('m2', { read: true })]);
    await show(fixture);

    expect(el(fixture).querySelector('article.mail')).toBeNull();
    expect(rowsOf(fixture)).toHaveLength(1);
  });
});
