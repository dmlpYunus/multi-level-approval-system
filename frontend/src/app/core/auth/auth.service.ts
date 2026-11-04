import { HttpClient } from '@angular/common/http';
import { Injectable, computed, inject, signal } from '@angular/core';
import { Router } from '@angular/router';
import { firstValueFrom } from 'rxjs';

import { LoginResponse, Role, UserProfile } from '../../api/models';

const TOKEN_KEY = 'mlas.token';
const USER_KEY = 'mlas.user';

const HOMES: Record<Role, string> = { TRADER: '/orders', REQUESTER: '/my-requests', APPROVER: '/approvals', ADMIN: '/admin' };

/** Where each role lands after logging in. */
export function homeOf(role: Role): string {
  return HOMES[role];
}

/** Who is logged in. The token lives in sessionStorage, so it ends with the tab. */
@Injectable({ providedIn: 'root' })
export class Auth {
  private readonly http = inject(HttpClient);
  private readonly router = inject(Router);

  readonly user = signal<UserProfile | null>(Auth.read<UserProfile>(USER_KEY));
  readonly token = signal<string | null>(Auth.read<string>(TOKEN_KEY));
  readonly loggedIn = computed(() => this.user() !== null && this.token() !== null);

  async login(username: string, password: string): Promise<UserProfile> {
    const response = await firstValueFrom(this.http.post<LoginResponse>('/api/auth/login', { username, password }));
    this.token.set(response.accessToken);
    this.user.set(response.user);
    sessionStorage.setItem(TOKEN_KEY, JSON.stringify(response.accessToken));
    sessionStorage.setItem(USER_KEY, JSON.stringify(response.user));
    return response.user;
  }

  logout(reason?: 'expired'): void {
    this.token.set(null);
    this.user.set(null);
    sessionStorage.removeItem(TOKEN_KEY);
    sessionStorage.removeItem(USER_KEY);
    void this.router.navigate(['/login'], reason ? { queryParams: { reason } } : {});
  }

  private static read<T>(key: string): T | null {
    try {
      const value = sessionStorage.getItem(key);
      return value ? (JSON.parse(value) as T) : null;
    } catch {
      return null;
    }
  }
}
