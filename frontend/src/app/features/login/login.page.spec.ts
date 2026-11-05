import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { providePrimeNG } from 'primeng/config';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { LoginResponse } from '../../api/models';
import { LoginPage } from './login.page';

/** What the server answers the trader of the demo, with {@code fields} of its own. */
function answer(fields: Partial<LoginResponse> = {}): LoginResponse {
  return {
    accessToken: 't0ken', tokenType: 'Bearer', expiresAt: '2026-11-05T10:00:00Z',
    user: { id: 't1', username: 'trader', displayName: 'Deniz Yılmaz', role: 'TRADER', approvalLevel: null }, ...fields
  };
}

describe('LoginPage', () => {
  let backend: HttpTestingController;

  beforeEach(() => {
    sessionStorage.clear();
    TestBed.configureTestingModule({
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting(), providePrimeNG({ theme: 'none' })]
    });
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    backend.verify();
    TestBed.resetTestingModule();
    sessionStorage.clear();
  });

  /** Logs in as the first of the demo people, the server answers {@code response}; says where the page goes next. */
  async function whereToAfter(response: LoginResponse): Promise<string> {
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
    const fixture = TestBed.createComponent(LoginPage);
    fixture.detectChanges();

    fixture.nativeElement.querySelector('button.demo').click();
    backend.expectOne('/api/auth/login').flush(response);

    await vi.waitFor(() => expect(navigate).toHaveBeenCalledTimes(1));
    // nothing has told the app how the installation runs, so a login asks
    backend.expectOne('/api/config').flush({ demo: true });
    return navigate.mock.calls[0][0] as string;
  }

  it('goes to the page of the role', async () => {
    expect(await whereToAfter(answer())).toBe('/orders');
  });

  it('goes to the setup while a step of the first login is left, whatever the role', async () => {
    expect(await whereToAfter(answer({ setup: 'PASSWORD' }))).toBe('/setup');
  });
});
