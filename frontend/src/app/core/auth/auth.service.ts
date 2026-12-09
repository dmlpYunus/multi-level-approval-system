import { HttpClient } from '@angular/common/http';
import { Injectable, computed, inject, signal } from '@angular/core';
import { Router } from '@angular/router';
import { firstValueFrom } from 'rxjs';

import { LoginResponse, Role, SetupStep, UserProfile } from '../../api/models';
import { AppConfig } from '../app-config';
import { QueueCount } from '../queue-count';

const TOKEN_KEY = 'mlas.token';
const USER_KEY = 'mlas.user';
const SETUP_KEY = 'mlas.setup';

const HOMES: Record<Role, string> = { TRADER: '/orders', REQUESTER: '/my-requests', APPROVER: '/approvals', ADMIN: '/admin' };

/** Where each role lands after logging in, or the steps of the first login for someone who still has one to take. */
export function homeOf(role: Role, setup: SetupStep | null = null): string {
  return setup ? '/setup' : HOMES[role];
}

/**
 * Who is logged in, and the step of the first login they still have to take, if any: with one, the token opens only
 * those steps. All of it lives in sessionStorage, so it ends with the tab.
 */
@Injectable({ providedIn: 'root' })
export class Auth {
  private readonly http = inject(HttpClient);
  private readonly router = inject(Router);
  private readonly config = inject(AppConfig);
  private readonly queueCount = inject(QueueCount);

  readonly user = signal<UserProfile | null>(Auth.read<UserProfile>(USER_KEY));
  readonly token = signal<string | null>(Auth.read<string>(TOKEN_KEY));
  readonly setup = signal<SetupStep | null>(Auth.read<SetupStep>(SETUP_KEY));
  readonly loggedIn = computed(() => this.user() !== null && this.token() !== null);

  /**
   * Logs in. If the app's start could not find out how the installation runs, this asks once more, so that one failed
   * start does not hide the demo's hints for the whole session; the answer is not waited for.
   */
  async login(username: string, password: string): Promise<UserProfile> {
    const response = await firstValueFrom(this.http.post<LoginResponse>('/api/auth/login', { username, password }));
    this.applyLogin(response);
    if (this.config.demo() === null) void this.config.load();
    return response.user;
  }

  /** Takes in what a login, and each step of the first login, answers: a token, the person and the step that is next. */
  applyLogin(response: LoginResponse): void {
    const setup = response.setup ?? null;
    this.token.set(response.accessToken);
    this.user.set(response.user);
    this.setup.set(setup);
    sessionStorage.setItem(TOKEN_KEY, JSON.stringify(response.accessToken));
    sessionStorage.setItem(USER_KEY, JSON.stringify(response.user));
    if (setup) sessionStorage.setItem(SETUP_KEY, JSON.stringify(setup));
    else sessionStorage.removeItem(SETUP_KEY);
  }

  logout(reason?: 'expired'): void {
    this.token.set(null);
    this.user.set(null);
    this.setup.set(null);
    this.queueCount.count.set(null);
    sessionStorage.removeItem(TOKEN_KEY);
    sessionStorage.removeItem(USER_KEY);
    sessionStorage.removeItem(SETUP_KEY);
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
