import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { EMPTY } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { Role } from '../api/models';
import { Live } from '../core/live.service';
import { AppShell } from './app-shell';

describe('AppShell', () => {
  beforeEach(() => {
    localStorage.setItem('mlas.lang', 'tr');
    sessionStorage.clear();
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting(),
        { provide: Live, useValue: { start: vi.fn(), stop: vi.fn(), changes: EMPTY, connected: signal(false) } }]
    });
  });

  afterEach(() => {
    TestBed.resetTestingModule();
    sessionStorage.clear();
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
});
