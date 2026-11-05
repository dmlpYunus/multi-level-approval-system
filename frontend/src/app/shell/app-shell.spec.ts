import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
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

  /** The links of the navigation of a person with {@code role}: what they say, and where they go. */
  function navigationOf(role: Role): { text: string; href: string | null }[] {
    sessionStorage.setItem('mlas.token', JSON.stringify('t0ken'));
    sessionStorage.setItem('mlas.user', JSON.stringify({ id: 'u1', username: 'x', displayName: 'Umut Aydın', role, approvalLevel: null }));
    const fixture = TestBed.createComponent(AppShell);
    fixture.detectChanges();
    return Array.from(fixture.nativeElement.querySelectorAll('nav a') as NodeListOf<HTMLAnchorElement>)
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
});
