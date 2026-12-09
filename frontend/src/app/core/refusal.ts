import { HttpErrorResponse } from '@angular/common/http';

import { MessageKey } from './i18n/tr';

/**
 * Why the server turned a change down, as the problem it answers names it in `reason` (the refusals of users, of the
 * steps of the first login and of systems carry one, as the approval engine's carry a `violation`). A 400 names none,
 * but for a private webhook address (WEBHOOK_PRIVATE), which the form of a system words at the field of the address. Only the reasons
 * a screen has a text for are here; a screen that adds one adds its text to {@link REFUSAL_TEXT}. Of the first login's,
 * CODE_REFUSED, CODE_USED and CODE_LOCKED are not: `code-problem.ts` words them beside the field that holds the code. Nor is
 * NO_ACCOUNT, a 401, which ends the session (the interceptor) before a screen could word it.
 */
export type Reason =
  | 'USERNAME_TAKEN' | 'OWN_ACCOUNT' | 'LAST_ADMIN' | 'NO_PHONE_FOR_ROLE' | 'CODE_TAKEN' | 'DEMO_DATA'
  | 'WRONG_PASSWORD' | 'CODE_LINKED' | 'CODE_NOT_FOR_ROLE' | 'CODE_SETUP_RACE' | 'WEBHOOK_PRIVATE';

/** The app's own words for each reason, in the language of the screen: the `detail` of the server is English and never shown. */
export const REFUSAL_TEXT: Record<Reason, MessageKey> = {
  USERNAME_TAKEN: 'refusal.USERNAME_TAKEN',
  OWN_ACCOUNT: 'refusal.OWN_ACCOUNT',
  LAST_ADMIN: 'refusal.LAST_ADMIN',
  NO_PHONE_FOR_ROLE: 'refusal.NO_PHONE_FOR_ROLE',
  CODE_TAKEN: 'refusal.CODE_TAKEN',
  DEMO_DATA: 'refusal.DEMO_DATA',
  WRONG_PASSWORD: 'refusal.WRONG_PASSWORD',
  CODE_LINKED: 'refusal.CODE_LINKED',
  CODE_NOT_FOR_ROLE: 'refusal.CODE_NOT_FOR_ROLE',
  CODE_SETUP_RACE: 'refusal.CODE_SETUP_RACE',
  WEBHOOK_PRIVATE: 'refusal.WEBHOOK_PRIVATE'
};

/** The reason a failed call names, if the app has a text for it; null for any other failure, a 400 that names none among them. */
export function reasonOf(error: unknown): Reason | null {
  if (!(error instanceof HttpErrorResponse)) return null;
  const reason: unknown = error.error?.reason;
  return typeof reason === 'string' && Object.hasOwn(REFUSAL_TEXT, reason) ? (reason as Reason) : null;
}

/**
 * The text for a failed call: the one of the reason it names, or {@code general} for a 400 that names none, for a reason
 * the app has no text for, and for any other failure.
 */
export function refusalText(error: unknown, general: MessageKey): MessageKey {
  const reason = reasonOf(error);
  return reason ? REFUSAL_TEXT[reason] : general;
}
