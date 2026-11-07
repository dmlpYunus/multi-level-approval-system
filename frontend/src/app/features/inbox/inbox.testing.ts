import { signal } from '@angular/core';
import { Subject } from 'rxjs';

import { InboxMessage, Role, SetupStep } from '../../api/models';
import { AppConfig } from '../../core/app-config';
import { Auth } from '../../core/auth/auth.service';
import { Live, LiveMessage } from '../../core/live.service';

/**
 * What the specs of the test mailbox and phone (the store, each of the two screens) do alike: the messages the server gives,
 * and the rest of the app as a person with a box finds it, whose live stream, login and configuration the spec can move.
 * A spec takes what it uses; what it renders and what it checks of it stays in the spec.
 */

/** A moment on 7 November 2026 on the clock of whoever reads it, so that the time a screen shows does not depend on where it runs. */
export const at = (hour: number, minute: number, day = 7) => new Date(2026, 10, day, hour, minute).toISOString();

/** An e-mail as the server writes it in Turkish: unread, from the installation, to the person, about a request. */
export const email = (id: string, fields: Partial<InboxMessage> = {}): InboxMessage => ({
  id, at: at(14, 8), read: false,
  from: 'Multi-Level Approval System <no-reply@example.com>', to: 'Elif Demir <elif@example.com>',
  subject: 'Onayınızı bekleyen talep: Alış emri, GARAN',
  text: ['Sayın Elif Demir,', '', 'Onayınızı bekleyen yeni bir talep var.', '', 'Tür: Emir', 'Talep: Alış emri, GARAN',
    'Son tarih: 7 Kasım 2026 14:38', '', 'Talebi açın: http://localhost:4200/approvals/r1', '', 'Bu iletiyi yanıtlamayın.'].join('\n'),
  link: '/approvals/r1',
  ...fields
});

/** An SMS as the server writes it in Turkish: unread, to the person's phone, with no sender and no subject. */
export const sms = (id: string, fields: Partial<InboxMessage> = {}): InboxMessage => ({
  id, at: at(14, 8), read: false, from: null, to: '+905551234567', subject: null,
  text: 'Onayınızı bekleyen talep: Alış emri, GARAN. Emir, son tarih 7 Kasım 2026 14:38. http://localhost:4200/approvals/r1',
  link: '/approvals/r1',
  ...fields
});

/**
 * The live stream, the login and the configuration as the box finds them: an approver with the demo data on and no step of
 * the first login left. {@code changes} is what the live stream says, and the signals are what a spec moves.
 */
export function inboxApp() {
  const changes = new Subject<LiveMessage>();
  const user = signal<{ role: Role } | null>({ role: 'APPROVER' });
  const setup = signal<SetupStep | null>(null);
  const demo = signal<boolean | null>(true);
  return {
    changes, user, setup, demo,
    providers: [
      { provide: Live, useValue: { changes, connected: signal(true) } },
      { provide: Auth, useValue: { user, setup } },
      { provide: AppConfig, useValue: { demo } }
    ]
  };
}
