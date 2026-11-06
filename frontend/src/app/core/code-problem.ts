import { HttpErrorResponse } from '@angular/common/http';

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
