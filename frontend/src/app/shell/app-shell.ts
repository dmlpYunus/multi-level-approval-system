import { ChangeDetectionStrategy, Component, DestroyRef, computed, inject } from '@angular/core';
import { RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';

import { Auth } from '../core/auth/auth.service';
import { I18n } from '../core/i18n/i18n.service';
import { MessageKey } from '../core/i18n/tr';
import { Live } from '../core/live.service';
import { QueueCount } from '../core/queue-count';
import { LangSwitch } from '../ui/lang-switch';

type NavItem = { label: MessageKey; link?: string; exact?: boolean };

/**
 * The cheque-book cover: product name, the role's navigation, who is logged in, TR/EN and log out. Someone who still has a
 * step of the first login to take has no navigation, as no other screen opens before it is taken; the rest of the cover
 * stays. While it is on screen, the live stream is open, and the live stream waits for the first login to be through.
 */
@Component({
  selector: 'g-app-shell',
  imports: [RouterOutlet, RouterLink, RouterLinkActive, LangSwitch],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './app-shell.html',
  styleUrl: './app-shell.css'
})
export class AppShell {
  protected readonly auth = inject(Auth);
  protected readonly i18n = inject(I18n);
  protected readonly queue = inject(QueueCount);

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

  constructor() {
    const live = inject(Live);
    live.start();
    inject(DestroyRef).onDestroy(() => live.stop());
  }

  protected readonly roleLine = computed(() => {
    const user = this.auth.user();
    if (!user) return '';
    return this.i18n.t(`role.${user.role}` as MessageKey, { level: user.approvalLevel ?? '' });
  });
}
