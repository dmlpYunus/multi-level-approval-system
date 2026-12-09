import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { Subject } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { Role } from '../api/models';
import { Alerts } from '../core/alerts';
import { AppConfig } from '../core/app-config';
import { Auth } from '../core/auth/auth.service';
import { Live, LiveMessage } from '../core/live.service';
import { email, sms } from '../features/inbox/inbox.testing';
import { settle, stubDialog } from '../ui/page.testing';
import { Toasts } from '../ui/toasts';
import { AppShell } from './app-shell';

/** What a browser's {@code Notification} does, as far as the shell asks for it. jsdom has none. */
class FakeNotification {
  static permission: NotificationPermission = 'default';
  static requestPermission = vi.fn<() => Promise<NotificationPermission>>();
}

describe('AppShell', () => {
  const changes = new Subject<LiveMessage>();
  const live = { start: vi.fn(), stop: vi.fn(), changes, connected: signal(false) };
  const alerts = { start: vi.fn(), stop: vi.fn() };
  /** Whether the installation has the demo data on: not known, until a spec says so. */
  const demo = signal<boolean | null>(null);

  beforeEach(() => {
    localStorage.setItem('mlas.lang', 'tr');
    sessionStorage.clear();
    live.start.mockReset();
    live.stop.mockReset();
    alerts.start.mockReset();
    alerts.stop.mockReset();
    demo.set(null);
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting(),
        { provide: Live, useValue: live }, { provide: Alerts, useValue: alerts }, { provide: AppConfig, useValue: { demo } }]
    });
  });

  afterEach(() => {
    TestBed.resetTestingModule();
    sessionStorage.clear();
    vi.unstubAllGlobals();
    vi.useRealTimers();
  });

  /** The shell of a person with {@code role}, who has the step {@code setup} of the first login to take, if any. */
  function shellOf(role: Role, setup?: 'PASSWORD' | 'CODE'): ComponentFixture<AppShell> {
    sessionStorage.setItem('mlas.token', JSON.stringify('t0ken'));
    sessionStorage.setItem('mlas.user', JSON.stringify({ id: 'u1', username: 'x', displayName: 'Umut Aydın', role, approvalLevel: null }));
    if (setup) sessionStorage.setItem('mlas.setup', JSON.stringify(setup));
    const fixture = TestBed.createComponent(AppShell);
    fixture.detectChanges();
    return fixture;
  }

  /** The links of the navigation of a person with {@code role}: what they say, and where they go. */
  function navigationOf(role: Role): { text: string; href: string | null }[] {
    return Array.from(shellOf(role).nativeElement.querySelectorAll('nav a') as NodeListOf<HTMLAnchorElement>)
      .map(a => ({ text: a.textContent?.trim() ?? '', href: a.getAttribute('href') }));
  }

  it('gives an admin the pending requests, the users, the connected systems, the level rules and the audit trail, in that order', () => {
    expect(navigationOf('ADMIN')).toEqual([
      { text: 'Bekleyen talepler', href: '/admin' },
      { text: 'Kullanıcılar', href: '/admin/users' },
      { text: 'Bağlı sistemler', href: '/admin/systems' },
      { text: 'Seviye kuralları', href: '/admin/policies' },
      { text: 'Denetim kaydı', href: '/admin/audit' }
    ]);
  });

  it.each(['TRADER', 'REQUESTER', 'APPROVER', 'ADMIN'] as const)('has no planned item in the navigation of %s', role => {
    expect(shellOf(role).nativeElement.querySelector('.planned')).toBeNull();
  });

  it('speaks English when the interface does', () => {
    localStorage.setItem('mlas.lang', 'en');

    expect(navigationOf('ADMIN').map(link => link.text))
      .toEqual(['Pending requests', 'Users', 'Connected systems', 'Level rules', 'Audit trail']);
  });

  it('leaves the other roles their own pages', () => {
    expect(navigationOf('TRADER').map(link => link.href)).toEqual(['/orders']);
  });

  it.each(['TRADER', 'APPROVER', 'ADMIN'] as const)('has no navigation for %s while a step of the first login is left: no other screen opens before it is taken', role => {
    const shell = shellOf(role, 'PASSWORD').nativeElement as HTMLElement;

    expect(shell.querySelector('nav')).toBeNull();
    // the name of the product still leads home, which is the step while one is left
    expect(Array.from(shell.querySelectorAll('a[href]')).map(a => a.getAttribute('href'))).toEqual(['/']);
  });

  it('keeps the name, the role, the language and the way out while a step of the first login is left', () => {
    const shell = shellOf('ADMIN', 'CODE').nativeElement as HTMLElement;

    expect(shell.querySelector('.who b')?.textContent).toBe('Umut Aydın');
    expect(shell.querySelector('.who small')?.textContent).toBe('Yönetici');
    expect(shell.querySelector('g-lang-switch')).not.toBeNull();
    expect(Array.from(shell.querySelectorAll('button')).map(b => b.textContent?.trim())).toContain('Çıkış');
  });

  it('shows the name and level the server says, each time the stream (re)connects', async () => {
    const fixture = shellOf('APPROVER');
    const shell = fixture.nativeElement as HTMLElement;
    const backend = TestBed.inject(HttpTestingController);

    changes.next({ kind: 'resync' });
    backend.expectOne('/api/auth/me').flush({ id: 'u1', username: 'x', displayName: 'Umut Aydınoğlu', role: 'APPROVER', approvalLevel: 4 });
    await settle();
    fixture.detectChanges();

    expect(shell.querySelector('.who b')?.textContent).toBe('Umut Aydınoğlu');
    expect(shell.querySelector('.who small')?.textContent).toContain('4');
  });

  it('starts the alerts with the live stream and stops them when the shell goes', () => {
    const fixture = shellOf('APPROVER');

    expect(live.start).toHaveBeenCalledTimes(1);
    expect(alerts.start).toHaveBeenCalledTimes(1);
    expect(alerts.stop).not.toHaveBeenCalled();

    fixture.destroy();
    expect(live.stop).toHaveBeenCalledTimes(1);
    expect(alerts.stop).toHaveBeenCalledTimes(1);
  });

  it('holds the toasts in a live region of its own, under the bar', () => {
    const shell = shellOf('ADMIN').nativeElement as HTMLElement;

    const toasts = shell.querySelector('g-toasts')!;
    expect(toasts.querySelector('[aria-live="polite"]')).not.toBeNull();
    expect(shell.querySelector('header.bar')!.nextElementSibling).toBe(toasts);
  });

  describe('the toasts', () => {
    it('go with the shell: it clears them, and the timers that count them, when it is destroyed', () => {
      vi.useFakeTimers();
      const fixture = shellOf('APPROVER');
      const toasts = TestBed.inject(Toasts);
      toasts.show({ title: 'Yeni talep: Alış emri', open: '/approvals/r1' });

      fixture.destroy();

      expect(toasts.list()).toEqual([]);
    });

    it('are gone for the next person to log in: what one was shown, with the title and the link of a request, is not shown to the next', () => {
      vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
      const first = shellOf('APPROVER');
      const auth = TestBed.inject(Auth);
      TestBed.inject(Toasts).show({ title: 'Yeni talep: Alış emri', detail: 'Son tarih 14:08', open: '/approvals/r1' });
      first.detectChanges();
      expect((first.nativeElement as HTMLElement).querySelectorAll('.toast')).toHaveLength(1);

      // the logout takes the person to the login page, which is outside the shell
      auth.logout();
      TestBed.tick();
      first.destroy();
      auth.applyLogin({
        accessToken: 'next-token', tokenType: 'Bearer', expiresAt: '2026-11-08T10:00:00Z',
        user: { id: 'u2', username: 'other', displayName: 'Ayşe Şahin', role: 'ADMIN', approvalLevel: null }
      });
      const second = TestBed.createComponent(AppShell);
      second.detectChanges();

      expect((second.nativeElement as HTMLElement).querySelectorAll('.toast')).toHaveLength(0);
      expect((second.nativeElement as HTMLElement).textContent).not.toContain('Alış emri');
    });

    it('move focus to the main, which takes it, when the last one is closed from the keyboard', () => {
      const fixture = shellOf('ADMIN');
      const shell = fixture.nativeElement as HTMLElement;
      TestBed.inject(Toasts).show({ title: 'Kopyalandı' });
      fixture.detectChanges();
      const close = shell.querySelector<HTMLButtonElement>('.toast button.close')!;
      close.focus();

      close.click();
      fixture.detectChanges();

      expect(shell.querySelector('main')!.getAttribute('tabindex')).toBe('-1');
      expect(document.activeElement).toBe(shell.querySelector('main'));
    });
  });

  describe('the browser notifications', () => {
    /** A browser with {@code Notification}, in which the person has answered {@code permission}, and answers the question with {@code answers}. */
    function browser(permission: NotificationPermission, answers: NotificationPermission = 'granted'): void {
      FakeNotification.permission = permission;
      FakeNotification.requestPermission.mockReset();
      FakeNotification.requestPermission.mockResolvedValue(answers);
      vi.stubGlobal('Notification', FakeNotification);
    }

    const offer = (fixture: ComponentFixture<AppShell>) =>
      (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>('.user button.bell');

    it('are offered to an approver who has not been asked', () => {
      browser('default');

      const approver = offer(shellOf('APPROVER'))!;
      expect(approver.textContent?.trim()).toBe('Tarayıcı bildirimlerini açın');
      expect(approver.querySelector('i.pi-bell')).not.toBeNull();
    });

    it.each(['TRADER', 'REQUESTER', 'ADMIN'] as const)('are offered to nobody else: not to a %s', role => {
      browser('default');

      expect(offer(shellOf(role))).toBeNull();
    });

    it('are offered in English when the interface speaks it', () => {
      localStorage.setItem('mlas.lang', 'en');
      browser('default');

      expect(offer(shellOf('APPROVER'))!.textContent?.trim()).toBe('Turn on browser notifications');
    });

    it.each(['granted', 'denied'] as const)('are not offered to an approver who has answered %s before', permission => {
      browser(permission);

      expect(offer(shellOf('APPROVER'))).toBeNull();
    });

    it('are not offered where the browser has no Notification', () => {
      expect(offer(shellOf('APPROVER'))).toBeNull();
    });

    it('are not offered where a page cannot make a notification, as on Android, where the bell would turn on notices that never come', () => {
      vi.stubGlobal('Notification', class {
        static permission = 'default';
        static requestPermission = vi.fn();
        constructor() { throw new TypeError('Illegal constructor'); }
      });

      expect(offer(shellOf('APPROVER'))).toBeNull();
    });

    it('keep the name of the bell for a screen reader, and give it as a title, for the bar that shows it as an icon alone', () => {
      browser('default');

      const bell = offer(shellOf('APPROVER'))!;
      expect(bell.getAttribute('title')).toBe('Tarayıcı bildirimlerini açın');
      expect(bell.querySelector('span')?.textContent).toBe('Tarayıcı bildirimlerini açın');
    });

    it('are not offered while a step of the first login is left: no notice reaches the person before it is taken', () => {
      browser('default');

      expect(offer(shellOf('APPROVER', 'PASSWORD'))).toBeNull();
    });

    it('ask the browser when the button is pressed, never before, and the offer goes once the browser has answered', async () => {
      browser('default', 'granted');
      const fixture = shellOf('APPROVER');
      expect(FakeNotification.requestPermission).not.toHaveBeenCalled();

      offer(fixture)!.click();
      await settle();
      fixture.detectChanges();

      expect(FakeNotification.requestPermission).toHaveBeenCalledTimes(1);
      expect(offer(fixture)).toBeNull();
    });

    it('go too when the browser answers no', async () => {
      browser('default', 'denied');
      const fixture = shellOf('APPROVER');

      offer(fixture)!.click();
      await settle();
      fixture.detectChanges();

      expect(offer(fixture)).toBeNull();
    });

    it('hand focus on to the language switch when the bell had it and goes', async () => {
      browser('default', 'granted');
      const fixture = shellOf('APPROVER');
      const bell = offer(fixture)!;
      bell.focus();

      bell.click();
      await settle();
      fixture.detectChanges();

      expect(offer(fixture)).toBeNull();
      expect(document.activeElement).toBe((fixture.nativeElement as HTMLElement).querySelector('g-lang-switch button'));
    });

    it('leave focus where it is when the bell did not have it', async () => {
      browser('default', 'granted');
      const fixture = shellOf('APPROVER');
      const elsewhere = document.createElement('input');
      document.body.appendChild(elsewhere);
      elsewhere.focus();

      offer(fixture)!.click();
      await settle();
      fixture.detectChanges();

      expect(document.activeElement).toBe(elsewhere);
      elsewhere.remove();
    });

    it('keep focus on the bell when the person closes the question of the browser without an answer', async () => {
      browser('default', 'default');
      const fixture = shellOf('APPROVER');
      const bell = offer(fixture)!;
      bell.focus();

      bell.click();
      await settle();
      fixture.detectChanges();

      expect(document.activeElement).toBe(offer(fixture));
    });

    it('stay on offer when the person closes the question of the browser without an answer', async () => {
      browser('default', 'default');
      const fixture = shellOf('APPROVER');

      offer(fixture)!.click();
      await settle();
      fixture.detectChanges();

      expect(offer(fixture)).not.toBeNull();
    });
  });

  describe('the test mailbox and phone', () => {
    const boxes = (fixture: ComponentFixture<AppShell>) =>
      Array.from((fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>('.user button.box'));
    const box = (fixture: ComponentFixture<AppShell>, icon: 'envelope' | 'mobile') =>
      boxes(fixture).find(b => b.querySelector(`i.pi-${icon}`) !== null);
    const call = (method: string, url: string): TestRequest =>
      TestBed.inject(HttpTestingController).expectOne(r => r.method === method && r.url === url);
    const nothingAsked = () => expect(TestBed.inject(HttpTestingController).match(r => r.url.startsWith('/api/inbox'))).toHaveLength(0);

    /** The shell of a person with {@code role} in the demo, whose box has {@code unread} messages the server counted. */
    async function shellWith(role: Role, unread = { email: 3, sms: 1 }): Promise<ComponentFixture<AppShell>> {
      demo.set(true);
      const fixture = shellOf(role);
      TestBed.tick();
      await settle();
      call('GET', '/api/inbox/unread').flush(unread);
      await settle();
      fixture.detectChanges();
      return fixture;
    }

    beforeEach(() => stubDialog());

    it.each(['APPROVER', 'ADMIN'] as const)('shows the mailbox and phone with their unread counts to an %s in the demo', async role => {
      const fixture = await shellWith(role);

      expect(boxes(fixture).map(b => ({
        name: b.getAttribute('aria-label'), icon: b.querySelector('i')!.className, count: b.querySelector('.n')?.textContent?.trim()
      }))).toEqual([
        { name: 'E-posta kutusu, 3 okunmamış', icon: 'pi pi-envelope', count: '3' },
        { name: 'Telefon, 1 okunmamış', icon: 'pi pi-mobile', count: '1' }
      ]);
    });

    it('puts them after the browser notifications and before the language switch', async () => {
      FakeNotification.permission = 'default';
      vi.stubGlobal('Notification', FakeNotification);
      const fixture = await shellWith('APPROVER');
      const shell = fixture.nativeElement as HTMLElement;

      const order = Array.from(shell.querySelectorAll('.user > button, .user > g-lang-switch'))
        .map(node => node.matches('g-lang-switch') ? 'lang' : node.matches('.bell') ? 'bell' : node.matches('.box') ? 'box' : 'other');

      expect(order).toEqual(['bell', 'box', 'box', 'lang', 'other']);
    });

    const bar = (fixture: ComponentFixture<AppShell>) => (fixture.nativeElement as HTMLElement).querySelector('header.bar')!;

    it('lets the bar of those who have them wrap its navigation sooner, as it has less room', async () => {
      expect(bar(await shellWith('APPROVER')).classList).toContain('boxed');
    });

    it.each<[string, () => ComponentFixture<AppShell>]>([
      ['a trader', () => shellOf('TRADER')],
      ['a requester', () => shellOf('REQUESTER')],
      ['an approver with a step of the first login left', () => shellOf('APPROVER', 'PASSWORD')],
      ['an approver outside the demo', () => { demo.set(false); return shellOf('APPROVER'); }]
    ])('leaves the bar of %s as it was', (_, shell) => {
      demo.set(true);

      expect(bar(shell()).classList).not.toContain('boxed');
    });

    /** The rules that a stylesheet gives to screens narrower than {@code width} pixels, by their selectors. */
    function selectorsBelow(width: number): string[] {
      return Array.from(document.styleSheets)
        .flatMap(sheet => Array.from(sheet.cssRules))
        .filter(rule => rule.constructor.name === 'CSSMediaRule' && (rule as CSSMediaRule).media.mediaText.includes(`max-width: ${width}px`))
        .flatMap(media => Array.from((media as CSSMediaRule).cssRules))
        .map(rule => (rule as CSSStyleRule).selectorText);
    }

    it.each([520, 1279, 1440])('gives the layout it makes room with, below %s pixels, to the bar that has the icons and to no other', width => {
      shellOf('TRADER');

      const selectors = selectorsBelow(width);

      expect(selectors.length).toBeGreaterThan(0);
      expect(selectors.filter(selector => !selector.includes('.boxed'))).toEqual([]);
    });

    /**
     * The declarations of the rule for {@code selector} in the media rule whose condition holds {@code condition}, read
     * without the attributes that scope the component's styles to it.
     */
    function ruleIn(condition: string, selector: string): CSSStyleDeclaration | undefined {
      const unscoped = (text: string) => text.replace(/\[_ngcontent-[^\]]*\]/g, '').split(',').map(part => part.trim().replace(/\s+/g, ' '));
      return Array.from(document.styleSheets)
        .flatMap(sheet => Array.from(sheet.cssRules))
        .filter(rule => rule.constructor.name === 'CSSMediaRule' && (rule as CSSMediaRule).media.mediaText.includes(condition))
        .flatMap(media => Array.from((media as CSSMediaRule).cssRules) as CSSStyleRule[])
        .find(rule => unscoped(rule.selectorText).includes(selector))?.style;
    }

    it('shows the bell of that bar as an icon alone up to 1440 pixels, where its name would not fit beside the icons', () => {
      shellOf('TRADER');

      const label = ruleIn('max-width: 1440px', '.boxed .bell span');
      expect(label?.getPropertyValue('position')).toBe('absolute');
      expect(label?.getPropertyValue('width')).toBe('1px');
    });

    it('keeps each label of that bar on one line, above the width of a phone', () => {
      shellOf('TRADER');

      for (const selector of ['.boxed .out', '.boxed .who small']) {
        expect(ruleIn('min-width: 721px', selector)?.getPropertyValue('white-space'), selector).toBe('nowrap');
      }
    });

    it('shows the count only while it is above 0, and says no more than the name then', async () => {
      const fixture = await shellWith('APPROVER', { email: 0, sms: 2 });

      expect(box(fixture, 'envelope')!.querySelector('.n')).toBeNull();
      expect(box(fixture, 'envelope')!.getAttribute('aria-label')).toBe('E-posta kutusu');
      expect(box(fixture, 'mobile')!.getAttribute('aria-label')).toBe('Telefon, 2 okunmamış');
    });

    it('names them in English when the interface speaks it', async () => {
      localStorage.setItem('mlas.lang', 'en');
      const fixture = await shellWith('ADMIN');

      expect(boxes(fixture).map(b => b.getAttribute('aria-label'))).toEqual(['Mailbox, 3 unread', 'Phone, 1 unread']);
    });

    it.each(['TRADER', 'REQUESTER'] as const)('shows them to no %s, and asks for nothing', async role => {
      demo.set(true);
      const fixture = shellOf(role);
      TestBed.tick();
      await settle();

      expect(boxes(fixture)).toHaveLength(0);
      expect((fixture.nativeElement as HTMLElement).querySelector('g-mailbox, g-test-phone')).toBeNull();
      nothingAsked();
    });

    it.each([false, null])('shows them to nobody outside the demo (the installation says %s), and asks for nothing', async says => {
      demo.set(says);
      const fixture = shellOf('APPROVER');
      TestBed.tick();
      await settle();

      expect(boxes(fixture)).toHaveLength(0);
      nothingAsked();
    });

    it.each(['PASSWORD', 'CODE'] as const)('shows them to nobody who has the step %s of the first login left, and asks for nothing', async step => {
      demo.set(true);
      const fixture = shellOf('APPROVER', step);
      TestBed.tick();
      await settle();

      expect(boxes(fixture)).toHaveLength(0);
      nothingAsked();
    });

    it('shows them once the demo is known to be on', async () => {
      const fixture = shellOf('ADMIN');
      TestBed.tick();
      expect(boxes(fixture)).toHaveLength(0);

      demo.set(true);
      TestBed.tick();
      await settle();
      call('GET', '/api/inbox/unread').flush({ email: 1, sms: 0 });
      await settle();
      fixture.detectChanges();

      expect(boxes(fixture)).toHaveLength(2);
    });

    it('a new message raises the count', async () => {
      vi.useFakeTimers();
      demo.set(true);
      const fixture = shellOf('APPROVER');
      TestBed.tick();
      await vi.advanceTimersByTimeAsync(0);
      call('GET', '/api/inbox/unread').flush({ email: 3, sms: 1 });
      await vi.advanceTimersByTimeAsync(0);
      fixture.detectChanges();
      expect(box(fixture, 'envelope')!.querySelector('.n')!.textContent?.trim()).toBe('3');

      changes.next({ kind: 'inbox' });
      await vi.advanceTimersByTimeAsync(150);
      call('GET', '/api/inbox/unread').flush({ email: 4, sms: 2 });
      await vi.advanceTimersByTimeAsync(0);
      fixture.detectChanges();

      expect(box(fixture, 'envelope')!.querySelector('.n')!.textContent?.trim()).toBe('4');
      expect(box(fixture, 'envelope')!.getAttribute('aria-label')).toBe('E-posta kutusu, 4 okunmamış');
      expect(box(fixture, 'mobile')!.querySelector('.n')!.textContent?.trim()).toBe('2');
    });

    it('opens the mailbox from its icon, and Kapat gives the focus back to the icon', async () => {
      const fixture = await shellWith('APPROVER');
      const icon = box(fixture, 'envelope')!;
      icon.focus();

      icon.click();
      fixture.detectChanges();
      await settle();
      call('GET', '/api/inbox/email').flush([email('m1')]);
      await settle();
      fixture.detectChanges();

      const mailbox = (fixture.nativeElement as HTMLElement).querySelector('g-mailbox dialog') as HTMLDialogElement;
      expect(mailbox.open).toBe(true);
      expect(mailbox.querySelector('h2')!.textContent).toBe('E-posta kutusu');
      expect(mailbox.querySelectorAll('.mitem')).toHaveLength(1);

      Array.from(mailbox.querySelectorAll('button')).find(b => b.textContent?.trim() === 'Kapat')!.click();
      fixture.detectChanges();

      expect(mailbox.open).toBe(false);
      expect(document.activeElement).toBe(icon);
    });

    it('opens the phone from its icon, which reads the messages and takes the count off the icon', async () => {
      const fixture = await shellWith('ADMIN', { email: 0, sms: 2 });
      const icon = box(fixture, 'mobile')!;
      icon.focus();

      icon.click();
      fixture.detectChanges();
      await settle();
      call('GET', '/api/inbox/sms').flush([sms('s2'), sms('s1')]);
      await settle();
      call('POST', '/api/inbox/sms/read').flush(null);
      await settle();
      call('GET', '/api/inbox/unread').flush({ email: 0, sms: 0 });
      await settle();
      fixture.detectChanges();

      const phone = (fixture.nativeElement as HTMLElement).querySelector('g-test-phone dialog') as HTMLDialogElement;
      expect(phone.open).toBe(true);
      expect(phone.querySelectorAll('.ph-n')).toHaveLength(2);
      expect(icon.querySelector('.n')).toBeNull();
      expect(icon.getAttribute('aria-label')).toBe('Telefon');
    });
  });
});
