import { ChangeDetectionStrategy, Component, DestroyRef, ElementRef, computed, inject, viewChild } from '@angular/core';
import { filter } from 'rxjs';
import { RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';

import { Alerts } from '../core/alerts';
import { Auth } from '../core/auth/auth.service';
import { BrowserNotices } from '../core/browser-notices';
import { I18n } from '../core/i18n/i18n.service';
import { MessageKey } from '../core/i18n/tr';
import { Live } from '../core/live.service';
import { QueueCount } from '../core/queue-count';
import { InboxStore } from '../features/inbox/inbox.store';
import { Mailbox } from '../features/inbox/mailbox';
import { TestPhone } from '../features/inbox/test-phone';
import { LangSwitch } from '../ui/lang-switch';
import { ToastStack, Toasts } from '../ui/toasts';

type NavItem = { label: MessageKey; link: string; exact?: boolean };

/**
 * The cheque-book cover: product name, the role's navigation, who is logged in, TR/EN and log out. Someone who still has a
 * step of the first login to take has no navigation, as no other screen opens before it is taken; the rest of the cover
 * stays. While it is on screen, the live stream is open, and the live stream waits for the first login to be through.
 * The alerts that the stream brings, and the toasts they show, live here too; an approver who has not yet been asked is
 * offered the browser's notifications in the cover, where the permission is asked for and nowhere else. In the demo, an
 * approver or an admin has two icons beside them, with the count of what they have not read: their test mailbox and phone,
 * which open as drawers from the right.
 */
@Component({
  selector: 'g-app-shell',
  imports: [RouterOutlet, RouterLink, RouterLinkActive, LangSwitch, ToastStack, Mailbox, TestPhone],
  // the box goes with the shell, and so with the person
  providers: [InboxStore],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './app-shell.html',
  styleUrl: './app-shell.css'
})
export class AppShell {
  protected readonly auth = inject(Auth);
  protected readonly i18n = inject(I18n);
  protected readonly queue = inject(QueueCount);
  protected readonly notices = inject(BrowserNotices);
  protected readonly inbox = inject(InboxStore);
  private readonly mailbox = viewChild(Mailbox);
  private readonly phone = viewChild(TestPhone);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef).nativeElement;

  protected readonly nav = computed<NavItem[]>(() => {
    if (this.auth.setup()) return [];
    switch (this.auth.user()?.role) {
      case 'TRADER': return [{ label: 'nav.orders', link: '/orders', exact: true }];
      case 'REQUESTER': return [{ label: 'nav.myRequests', link: '/my-requests', exact: true }];
      case 'APPROVER': return [{ label: 'nav.queue', link: '/approvals' }, { label: 'nav.decisions', link: '/decisions', exact: true }];
      case 'ADMIN': return [
        { label: 'nav.adminPending', link: '/admin', exact: true }, { label: 'nav.users', link: '/admin/users', exact: true },
        { label: 'nav.systems', link: '/admin/systems', exact: true }, { label: 'nav.policies', link: '/admin/policies', exact: true },
        { label: 'nav.audit', link: '/admin/audit', exact: true }
      ];
      default: return [];
    }
  });

  /** Only an approver hears a new request in the browser; and not before the first login is through, which the stream waits for. */
  protected readonly offerNotices = computed(() =>
    this.auth.user()?.role === 'APPROVER' && !this.auth.setup() && this.notices.permission() === 'default');

  constructor() {
    const live = inject(Live), alerts = inject(Alerts), toasts = inject(Toasts);
    live.start();
    alerts.start();
    // the name and level in the bar follow the account: asked for at every (re)connection, which includes the first
    const resync = live.changes.pipe(filter(message => message.kind === 'resync')).subscribe(() => void this.auth.refresh());
    const visible = () => { if (!document.hidden) void this.auth.refresh(); };
    document.addEventListener('visibilitychange', visible);
    inject(DestroyRef).onDestroy(() => {
      resync.unsubscribe();
      document.removeEventListener('visibilitychange', visible);
      alerts.stop();
      live.stop();
      // what one person was shown is not for the next
      toasts.clear();
    });
  }

  /**
   * Asks the browser for the permission. The button goes once the browser has answered, and if it had focus, focus goes
   * on to the next control of the bar, the language switch, instead of being left on a button that is gone.
   */
  protected async askForNotices(): Promise<void> {
    const hadFocus = document.activeElement?.classList.contains('bell') ?? false;
    await this.notices.ask();
    const focus = document.activeElement;
    if (hadFocus && this.notices.permission() !== 'default' && (!focus || focus === document.body || focus.classList.contains('bell'))) {
      this.host.querySelector<HTMLElement>('g-lang-switch button')?.focus();
    }
  }

  /** The name of an icon of the box for a screen reader: what it is, and how many are unread, if any. */
  protected boxName(box: 'email' | 'sms'): string {
    const name = this.i18n.t(box === 'email' ? 'inbox.mailbox' : 'inbox.phone');
    const unread = this.inbox.unread()[box];
    return unread > 0 ? `${name}, ${this.i18n.t('inbox.unread', { n: unread })}` : name;
  }

  protected openMailbox(event: Event): void {
    this.mailbox()?.open(event.currentTarget as HTMLElement);
  }

  protected openPhone(event: Event): void {
    this.phone()?.open(event.currentTarget as HTMLElement);
  }

  protected readonly roleLine = computed(() => {
    const user = this.auth.user();
    if (!user) return '';
    return this.i18n.t(`role.${user.role}` as MessageKey, { level: user.approvalLevel ?? '' });
  });
}
