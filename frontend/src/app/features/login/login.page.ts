import { ChangeDetectionStrategy, Component, ElementRef, computed, effect, inject, input, signal, untracked } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Router } from '@angular/router';

import { DemoPerson, Role } from '../../api/models';
import { Api } from '../../core/api.service';
import { AppConfig } from '../../core/app-config';
import { Auth, homeOf } from '../../core/auth/auth.service';
import { I18n } from '../../core/i18n/i18n.service';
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

type Tab = 'users' | 'staff';
const TABS: readonly Tab[] = ['users', 'staff'];

/** The first letters of the first and the last name. */
function initialsOf(name: string): string {
  const words = name.trim().split(/\s+/);
  const letters = words.length > 1 ? words[0][0] + words[words.length - 1][0] : words[0].slice(0, 2);
  return letters.toLocaleUpperCase('tr');
}

/** With the demo data, the demo people in two tabs, one click each, for reviewers and a normal form beside it; without it, the form alone. */
@Component({
  selector: 'g-login-page',
  imports: [FormsModule, LangSwitch],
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

  private readonly api = inject(Api);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  /** The demo people are there with the demo data only. Until the server has said, they are asked for, so that a start that could not ask never hides them in the demo. */
  private readonly demoAsked = computed(() => this.config.demo() !== false);
  /** The people to log in as; null until they have arrived. */
  protected readonly people = signal<DemoPerson[] | null>(null);
  private readonly peopleFailed = signal(false);
  protected readonly demoShown = computed(() => this.demoAsked() && !this.peopleFailed());

  protected readonly tabs = TABS;
  protected readonly tab = signal<Tab>('users');
  protected readonly shown = computed(() => {
    const staff = this.tab() === 'staff';
    return (this.people() ?? []).filter(p => (p.role === 'APPROVER' || p.role === 'ADMIN') === staff);
  });

  constructor() {
    let asked = false;
    effect(() => {
      if (!this.demoAsked() || untracked(() => asked)) return;
      asked = true;
      this.api.demoPeople().subscribe({
        next: people => this.people.set(people),
        error: () => this.peopleFailed.set(true)
      });
    });
  }

  protected tabLabel(tab: Tab) { return tab === 'users' ? 'login.tabUsers' : 'login.tabStaff'; }

  protected initials(person: DemoPerson): string { return initialsOf(person.displayName); }

  /** "Approver, level 5": what the person is. */
  protected roleLine(person: DemoPerson): string {
    const role = this.i18n.t(({ TRADER: 'login.asTrader', REQUESTER: 'login.asRequester', APPROVER: 'login.asApprover', ADMIN: 'login.asAdmin' } as const)[person.role as 'TRADER']);
    return person.role === 'APPROVER' && person.level !== null ? `${role}, ${this.i18n.t('login.level', { level: String(person.level) })}` : role;
  }

  protected onTabKey(event: KeyboardEvent, from: Tab): void {
    const at = TABS.indexOf(from);
    const to = { ArrowRight: (at + 1) % TABS.length, ArrowLeft: (at + TABS.length - 1) % TABS.length, Home: 0, End: TABS.length - 1 }[event.key];
    if (to === undefined) return;
    event.preventDefault();
    this.tab.set(TABS[to]);
    this.host.nativeElement.querySelector<HTMLElement>(`#login-tab-${TABS[to]}`)?.focus();
  }

  protected username = '';
  protected password = '';
  protected readonly busy = signal<string | null>(null);
  protected readonly failed = signal(false);

  protected async demo(person: DemoPerson): Promise<void> {
    await this.logIn(person.username, 'demo');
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
