import { ChangeDetectionStrategy, Component, inject, input, output } from '@angular/core';

import { AdminUser } from '../../api/models';
import { I18n } from '../../core/i18n/i18n.service';
import { SecretOnce } from '../../ui/secret-once';

/**
 * What an admin hands over to a person: who they are, and the password to start with. In the demo (no password) that is
 * the password of the demo; otherwise it is a one-time password, shown by a {@link SecretOnce} (with its button to copy
 * it) and nowhere again. The owner puts this on the screen for as long as the admin may read it, and it is gone with the
 * panel.
 */
@Component({
  selector: 'g-user-handover',
  imports: [SecretOnce],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <dl class="g-facts">
      <div><dt>{{ i18n.t('col.name') }}</dt><dd>{{ user().displayName }}</dd></div>
      <div><dt>{{ i18n.t('col.username') }}</dt><dd>{{ user().username }}</dd></div>
    </dl>
    @if (password(); as once) {
      <g-secret-once [label]="i18n.t('users.passwordOnce')" [value]="once" />
      <p class="note">{{ i18n.t('users.passwordGone') }}</p>
    } @else {
      <p class="secret">{{ i18n.t('users.passwordDemo') }}</p>
    }
    <div class="actions"><button type="button" class="g-btn ghost" (click)="closed.emit()">{{ i18n.t('common.close') }}</button></div>`,
  styles: `
    :host { display: grid; gap: 12px; }
    .secret { padding: 9px 12px; background: var(--g-paper); border-radius: 4px; font-weight: 600; }
    .note { color: var(--g-muted); font-size: 13px; }
    .actions { display: flex; justify-content: flex-end; }
  `
})
export class UserHandover {
  protected readonly i18n = inject(I18n);

  readonly user = input.required<AdminUser>();
  /** The one-time password; null with the demo data, where the new user has the password of the demo. */
  readonly password = input.required<string | null>();
  readonly closed = output<void>();
}
