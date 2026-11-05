import { ChangeDetectionStrategy, Component, inject, input, output } from '@angular/core';

import { AdminSystem } from '../../api/models';
import { I18n } from '../../core/i18n/i18n.service';
import { SecretOnce } from '../../ui/secret-once';

/**
 * What an admin hands over to a system: the key it signs in with and the secret its webhooks are signed with, each shown
 * by a {@link SecretOnce} and nowhere again, after the system is connected and after its key is renewed. The owner puts
 * this on the screen for as long as the admin may read it, and it is gone with the panel.
 */
@Component({
  selector: 'g-system-handover',
  imports: [SecretOnce],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <dl class="g-facts">
      <div><dt>{{ i18n.t('col.name') }}</dt><dd>{{ system().name }}</dd></div>
      <div><dt>{{ i18n.t('col.code') }}</dt><dd>{{ system().code }}</dd></div>
    </dl>
    <g-secret-once [label]="i18n.t('systems.key')" [value]="key()" />
    <g-secret-once [label]="i18n.t('systems.secret')" [value]="webhookSecret()" />
    <p class="note">{{ i18n.t('systems.valuesGone') }}</p>
    <div class="actions"><button type="button" class="g-btn ghost" (click)="closed.emit()">{{ i18n.t('common.close') }}</button></div>`,
  styles: `
    :host { display: grid; gap: 12px; }
    .note { color: var(--g-muted); font-size: 13px; }
    .actions { display: flex; justify-content: flex-end; }
  `
})
export class SystemHandover {
  protected readonly i18n = inject(I18n);

  readonly system = input.required<AdminSystem>();
  /** The key the system sends with its calls. */
  readonly key = input.required<string>();
  /** The secret the system's webhooks are signed with. */
  readonly webhookSecret = input.required<string>();
  readonly closed = output<void>();
}
