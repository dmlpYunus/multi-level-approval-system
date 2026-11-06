import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { EMPTY } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { Role } from '../api/models';
import { Alerts } from '../core/alerts';
import { Live } from '../core/live.service';
import { settle } from '../ui/page.testing';
import { AppShell } from './app-shell';

/** What a browser's {@code Notification} does, as far as the shell asks for it. jsdom has none. */
class FakeNotification {
  static permission: NotificationPermission = 'default';
  static requestPermission = vi.fn<() => Promise<NotificationPermission>>();
}

describe('AppShell', () => {
  const live = { start: vi.fn(), stop: vi.fn(), changes: EMPTY, connected: signal(false) };
  const alerts = { start: vi.fn(), stop: vi.fn() };

  beforeEach(() => {
    localStorage.setItem('mlas.lang', 'tr');
    sessionStorage.clear();
    live.start.mockReset();
    live.stop.mockReset();
    alerts.start.mockReset();
    alerts.stop.mockReset();
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting(),
        { provide: Live, useValue: live }, { provide: Alerts, useValue: alerts }]
    });
  });

  afterEach(() => {
    TestBed.resetTestingModule();
    sessionStorage.clear();
    vi.unstubAllGlobals();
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

    it('stay on offer when the person closes the question of the browser without an answer', async () => {
      browser('default', 'default');
      const fixture = shellOf('APPROVER');

      offer(fixture)!.click();
      await settle();
      fixture.detectChanges();

      expect(offer(fixture)).not.toBeNull();
    });
  });
});
