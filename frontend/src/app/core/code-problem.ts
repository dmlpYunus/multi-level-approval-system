import { HttpErrorResponse } from '@angular/common/http';

import { MessageKey } from './i18n/tr';

/** Why the server turned a one-time code down: it was not accepted (wrong, or used before), or code entry is closed for a while. */
export type CodeProblem = 'refused' | 'locked';

/**
 * What a failed call says of the one-time code it carried: 403 with CODE_REFUSED for a code that is wrong or was used
 * before, 429 for code entry that is closed after too many wrong ones. A decision names CODE_REFUSED as its `violation`;
 * the confirmation of a phone's setup names it as its `reason`, and CODE_LOCKED too, which is the 429 and needs no
 * reading of its own. Null for any other failure; a 403 about something else (NOT_ELIGIBLE, OWN_REQUEST, WRONG_PASSWORD)
 * is not a problem of the code.
 */
export function codeProblemOf(error: unknown): CodeProblem | null {
  if (!(error instanceof HttpErrorResponse)) return null;
  if (error.status === 429) return 'locked';
  return error.status === 403 && (error.error?.violation === 'CODE_REFUSED' || error.error?.reason === 'CODE_REFUSED') ? 'refused' : null;
}

/** The text each problem is shown with. */
export const CODE_PROBLEM_TEXT: Record<CodeProblem, MessageKey> = { refused: 'code.refused', locked: 'code.locked' };
