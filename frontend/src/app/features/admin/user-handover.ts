import { ChangeDetectionStrategy, Component, inject, input, output, signal } from '@angular/core';

import { AdminUser } from '../../api/models';
import { I18n } from '../../core/i18n/i18n.service';

/**
 * What an admin hands over to a person: who they are, and the password to start with. In the demo (no password) that is
 * the password of the demo; otherwise it is a one-time password, shown here and nowhere again, with a button to copy
 * it. The owner puts this on the screen for as long as the admin may read it, and it is gone with the panel.
 */
@Component({
  selector: 'g-user-handover',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <dl class="facts">
      <div><dt>{{ i18n.t('col.name') }}</dt><dd>{{ user().displayName }}</dd></div>
      <div><dt>{{ i18n.t('col.username') }}</dt><dd>{{ user().username }}</dd></div>
    </dl>
    <p class="secret">
      @if (password(); as once) {
        {{ i18n.t('users.passwordOnce') }}: <code>{{ once }}</code>
        <button type="button" class="g-btn-sm" (click)="copy(once)">{{ i18n.t(copied() ? 'users.copied' : 'users.copy') }}</button>
      } @else {
        {{ i18n.t('users.passwordDemo') }}
      }
    </p>
    @if (password()) {
      <p class="note">{{ i18n.t('users.passwordGone') }}</p>
      <span class="sr-only" aria-live="polite">{{ copied() ? i18n.t('users.copied') : '' }}</span>
    }
    <div class="actions"><button type="button" class="btn ghost" (click)="closed.emit()">{{ i18n.t('common.close') }}</button></div>`,
  styles: `
    :host { display: grid; gap: 12px; }
    .facts { display: flex; flex-wrap: wrap; gap: 4px 28px; margin: 0; font-size: 13px; }
    .facts div { display: flex; gap: 8px; }
    .facts dt { color: var(--g-muted); }
    .secret { display: flex; flex-wrap: wrap; align-items: center; gap: 6px 10px; padding: 9px 12px; background: var(--g-paper); border-radius: 4px; font-weight: 600; }
    .note { color: var(--g-muted); font-size: 13px; }
    code { font: inherit; font-size: 15px; font-weight: 700; letter-spacing: .04em; user-select: all; }
    .actions { display: flex; justify-content: flex-end; }
    .btn { display: inline-flex; align-items: center; justify-content: center; height: 40px; padding: 0 18px; border-radius: 6px; border: 1px solid transparent; font-weight: 600; cursor: pointer; transition: background-color .15s, color .15s; }
    .ghost { background: var(--g-leaf); color: var(--g-ink); border-color: var(--g-field); }
    .ghost:hover { background: var(--g-paper); }
  `
})
export class UserHandover {
  protected readonly i18n = inject(I18n);

  readonly user = input.required<AdminUser>();
  /** The one-time password; null with the demo data, where the new user has the password of the demo. */
  readonly password = input.required<string | null>();
  readonly closed = output<void>();

  protected readonly copied = signal(false);

  /** Copies the password. Where the browser has no clipboard to give (an address that is not secure) or refuses, it stays on the screen to be copied by hand. */
  protected async copy(value: string): Promise<void> {
    try {
      await navigator.clipboard.writeText(value);
      this.copied.set(true);
    } catch {
      // nothing to say: the password is still there
    }
  }
}
