import { ChangeDetectionStrategy, Component, computed, inject, input, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Router } from '@angular/router';
import { ButtonModule } from 'primeng/button';
import { InputTextModule } from 'primeng/inputtext';

import { Role } from '../../api/models';
import { AppConfig } from '../../core/app-config';
import { Auth, homeOf } from '../../core/auth/auth.service';
import { I18n } from '../../core/i18n/i18n.service';
import { MessageKey } from '../../core/i18n/tr';
import { LangSwitch } from '../../ui/lang-switch';

/**
 * The page that {@code next} names, if it is one of this app: it starts with a single slash, and is not the login page
 * itself. A {@code next} that is not a string is none: an address that repeats it (?next=a&next=b) arrives as an array.
 */
function pageOfApp(next: unknown): string | null {
  if (typeof next !== 'string' || !next.startsWith('/') || next.startsWith('//') || next.startsWith('/\\')) return null;
  const path = next.split(/[?#]/)[0].replace(/\/+$/, '');
  return path === '/login' ? null : next;
}

type Demo = { username: string; role: MessageKey; name: string; detail?: string };

/** With the demo data, one click per role for reviewers and a normal form beside it; without it, the form alone. */
@Component({
  selector: 'g-login-page',
  imports: [FormsModule, ButtonModule, InputTextModule, LangSwitch],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './login.page.html',
  styleUrl: './login.page.css'
})
export class LoginPage {
  protected readonly i18n = inject(I18n);
  private readonly auth = inject(Auth);
  private readonly router = inject(Router);
  private readonly config = inject(AppConfig);

  /** ?reason=expired after a 401 */
  readonly reason = input<string>();
  /** ?next=/approvals/… when a page was asked for while nobody was logged in: the login goes on to it. */
  readonly next = input<string | string[]>();

  /** The demo people are there with the demo data only. Until the server has said, they are shown, so that a start that could not ask never hides them in the demo. */
  protected readonly demoShown = computed(() => this.config.demo() !== false);

  protected readonly demos: Demo[] = [
    { username: 'trader', role: 'login.asTrader', name: 'Deniz Yılmaz' },
    { username: 'requester', role: 'login.asRequester', name: 'Ayşe Şahin' },
    { username: 'approver5', role: 'login.asApprover', name: 'Elif Demir', detail: '5' },
    { username: 'admin', role: 'login.asAdmin', name: 'Umut Aydın' }
  ];

  protected username = '';
  protected password = '';
  protected readonly busy = signal<string | null>(null);
  protected readonly failed = signal(false);

  protected async demo(username: string): Promise<void> {
    await this.logIn(username, 'demo');
  }

  protected async submit(): Promise<void> {
    if (!this.username || !this.password) return;
    await this.logIn(this.username.trim(), this.password);
  }

  private async logIn(username: string, password: string): Promise<void> {
    this.busy.set(username);
    this.failed.set(false);
    try {
      const user = await this.auth.login(username, password);
      const setup = this.auth.setup();
      // the steps of the first login come first, whatever page was asked for; the role guard of the page decides the rest
      await this.router.navigateByUrl((!setup && pageOfApp(this.next())) || homeOf(user.role as Role, setup));
    } catch {
      this.failed.set(true);
    } finally {
      this.busy.set(null);
    }
  }
}
