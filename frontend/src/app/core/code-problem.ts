import { HttpErrorResponse } from '@angular/common/http';

import { I18n } from './i18n/i18n.service';
import { MessageKey } from './i18n/tr';

/** Why the server turned a one-time code down: it was not accepted (wrong), it was used before, or code entry is closed for a while. */
export type CodeProblem = 'refused' | 'used' | 'locked';

/**
 * What a failed call says of the one-time code it carried: 403 with CODE_REFUSED for a code that is wrong, 403 with
 * CODE_USED for a right one that was used before (the next code is the one to give), 429 for code entry that is closed
 * after too many wrong ones. A decision names them as its `violation`; the confirmation of a phone's setup names them as
 * its `reason`, and CODE_LOCKED too, which is the 429 and needs no reading of its own. Null for any other failure; a 403
 * about something else (NOT_ELIGIBLE, OWN_REQUEST, WRONG_PASSWORD) is not a problem of the code.
 */
export function codeProblemOf(error: unknown): CodeProblem | null {
  if (!(error instanceof HttpErrorResponse)) return null;
  if (error.status === 429) return 'locked';
  if (error.status !== 403) return null;
  const named = (name: string) => error.error?.violation === name || error.error?.reason === name;
  return named('CODE_REFUSED') ? 'refused' : named('CODE_USED') ? 'used' : null;
}

/** The text each problem is shown with. */
export const CODE_PROBLEM_TEXT: Record<CodeProblem, MessageKey> = { refused: 'code.refused', used: 'code.used', locked: 'code.locked' };

/**
 * A one-time code the server turned down: why, and, for a code entry that is closed, the moment it opens again (an ISO
 * instant), where the answer says it in `lockedUntil`. A lock lasts from five minutes up to a day, so the person is told
 * when to try again.
 */
export interface CodeRefusal {
  readonly problem: CodeProblem;
  readonly until: string | null;
}

/** What a failed call says of its code, as {@link codeProblemOf} reads it, with the end of a lock; null for any other failure. */
export function codeRefusalOf(error: unknown): CodeRefusal | null {
  const problem = codeProblemOf(error);
  if (!problem) return null;
  const until: unknown = problem === 'locked' ? (error as HttpErrorResponse).error?.lockedUntil : null;
  return { problem, until: typeof until === 'string' && !Number.isNaN(Date.parse(until)) ? until : null };
}

/**
 * The words of a code that was turned down, in the language of the screen. A closed code entry whose end is known says
 * until when, in the local time, with the day when that is not {@code now}'s; without it, that code entry is closed for a
 * while.
 */
export function codeRefusalText(i18n: I18n, refusal: CodeRefusal, now: Date = new Date()): string {
  if (refusal.problem !== 'locked' || !refusal.until) return i18n.t(CODE_PROBLEM_TEXT[refusal.problem]);
  const until = new Date(refusal.until);
  const time = until.toDateString() === now.toDateString() ? i18n.time(until) : `${i18n.day(until)} ${i18n.time(until)}`;
  return i18n.t('code.lockedUntil', { time });
}
