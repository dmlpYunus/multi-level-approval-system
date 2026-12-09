import { HttpErrorResponse } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, ElementRef, afterNextRender, computed, inject, input, linkedSignal, output, viewChild } from '@angular/core';

import { PolicyChange, PolicyView, QuorumRule } from '../../api/models';
import { I18n } from '../../core/i18n/i18n.service';
import { MessageKey } from '../../core/i18n/tr';
import { CodeField } from '../../ui/code-field';
import { FormChecks } from '../../ui/form-checks';
import { AdminCode } from './admin-code';
import { PoliciesStore, minutesOf } from './policies.store';

/** What a rule can ask for above level 0: a number of approvals, a majority or all. The rule that asks for none is level 0's, and is never offered. */
type Kind = 'COUNT' | 'MAJORITY' | 'ALL';

type Field = 'approvals' | 'minutes' | 'admin-code';

const KINDS: Kind[] = ['COUNT', 'MAJORITY', 'ALL'];
const KIND_TEXT: Record<Kind, MessageKey> = { COUNT: 'policies.count', MAJORITY: 'policies.majority', ALL: 'policies.all' };

/**
 * What the server takes of a rule, so that a 400 is rare: the limits of `PolicyChange` and `QuorumRule` in the backend.
 * A number of approvals is a whole number from 1 up to what a Java int holds; a time limit is 60 to 86,400 seconds, which is
 * 1 to 1,440 minutes, whole.
 */
const APPROVALS_MAX = 2_147_483_647;
const MINUTES_MAX = 1440;

/**
 * The whole number a box holds, in digits and nothing else (no sign, point, exponent or hexadecimal), or null for anything
 * else, a box that is empty included. The boxes are text boxes with a numeric keypad, not number inputs: what a number input
 * cannot read as a number it reports as empty, and the screen then wiped what was typed (a decimal point emptied the box).
 */
function wholeNumber(typed: string): number | null {
  const text = typed.trim();
  return /^[0-9]+$/.test(text) ? Number(text) : null;
}

function kindOf(quorum: QuorumRule): Kind {
  return quorum.type === 'MAJORITY' || quorum.type === 'ALL' ? quorum.type : 'COUNT';
}

/**
 * What a save that the server turned down is told as. The refusals of a rule name no reason, only a status: 409 for a level
 * whose rule cannot change, 404 for a level that is not there, and 400 for a value it does not take. The server's own words
 * are English and never shown, so each status has a text of this app, and any other failure the general one.
 */
function failureOf(error: unknown): MessageKey {
  const status = error instanceof HttpErrorResponse ? error.status : 0;
  return status === 409 ? 'policies.fixedLevel' : status === 404 ? 'policies.unknownLevel' : 'policies.saveFailed';
}

/**
 * The fields of the rule of a level, which are all of `PolicyChange`: how many approvals it needs (a number, a majority or
 * all), the time limit in minutes, and whether approving asks for a code and an SMS is sent. Every save takes the admin's
 * one-time code, in a field under the others ({@link AdminCode}). It is the row of the level while it is open: the page
 * puts it there. What is wrong shows from the first try on, under its field; what the server turns down shows in the
 * words of this app, under the code when the code is turned down and above the buttons otherwise.
 */
@Component({
  selector: 'g-policy-form',
  imports: [CodeField],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <form #form class="g-form" novalidate (submit)="$event.preventDefault(); submit()">
      <div class="fields">
        <div class="field">
          <label for="pf-kind">{{ i18n.t('policies.rule') }}</label>
          <div class="pair">
            <select #first id="pf-kind" class="in" (change)="chooseKind($event)">
              @for (k of kinds; track k) { <option [value]="k" [selected]="kind() === k">{{ i18n.t(kindText[k]) }}</option> }
            </select>
            @if (kind() === 'COUNT') {
              <input id="pf-approvals" class="in" type="text" inputmode="numeric" autocomplete="off" [attr.aria-label]="i18n.t('policies.approvals')" [value]="approvals()" (input)="approvals.set(typed($event))"
                     [attr.aria-invalid]="checks.invalid('approvals')" [attr.aria-describedby]="checks.describedBy('approvals')" />
            }
          </div>
          @if (checks.shown().approvals; as message) { <small class="err" id="pf-approvals-err">{{ i18n.t(message) }}</small> }
        </div>
        <div class="field">
          <label for="pf-minutes">{{ i18n.t('col.timeout') }} <small class="hint">{{ i18n.t('policies.inMinutes') }}</small></label>
          <input id="pf-minutes" class="in" type="text" inputmode="numeric" autocomplete="off" [value]="minutes()" (input)="minutes.set(typed($event))"
                 [attr.aria-invalid]="checks.invalid('minutes')" [attr.aria-describedby]="checks.describedBy('minutes')" />
          @if (checks.shown().minutes; as message) { <small class="err" id="pf-minutes-err">{{ i18n.t(message) }}</small> }
        </div>
        <div class="field">
          <span class="lead" aria-hidden="true">&nbsp;</span>
          <div class="checks">
            <label class="check"><input id="pf-otp" type="checkbox" [checked]="otp()" (change)="otp.set(ticked($event))" />{{ i18n.t('col.code') }}</label>
            <label class="check"><input id="pf-sms" type="checkbox" [checked]="sms()" (change)="sms.set(ticked($event))" />{{ i18n.t('col.sms') }}</label>
          </div>
        </div>
      </div>
      <div class="field">
        <g-code-field [id]="code.id" [(value)]="code.value" [invalid]="code.invalid(checks.invalid('admin-code'))" errorId="pf-admin-code-err" />
        @if (code.problemText(); as message) { <small class="err" id="pf-admin-code-err" role="alert">{{ i18n.t(message) }}</small> }
        @else if (checks.shown()['admin-code']; as message) { <small class="err" id="pf-admin-code-err">{{ i18n.t(message) }}</small> }
      </div>
      @if (checks.failure(); as message) { <p class="error" role="alert">{{ i18n.t(message) }}</p> }
      <div class="actions">
        <button type="submit" class="g-btn primary" [disabled]="store.busy()" [attr.aria-busy]="store.busy()">{{ i18n.t('common.save') }}</button>
        <button type="button" class="g-btn ghost" [disabled]="store.busy()" (click)="checks.leave()">{{ i18n.t('common.back') }}</button>
      </div>
    </form>`,
  styles: `
    :host { display: block; }
    .pair { display: flex; gap: 8px; }
    .pair select { flex: 1 1 auto; min-width: 0; }
    .pair input { flex: 0 0 84px; width: 84px; }
    .lead { font-size: 12.5px; font-weight: 600; }
    /* below 720px the page lists the levels and the fields stack: the checkboxes have no row of boxes beside them to keep level with */
    @media (max-width: 720px) { .lead { display: none; } }
    .checks { display: flex; align-items: center; gap: 20px; min-height: 38px; }
    .checks .check { display: inline-flex; align-items: center; gap: 6px; font-size: 14px; font-weight: 600; cursor: pointer; }
    .check input { width: 16px; height: 16px; margin: 0; accent-color: var(--g-acc); }
  `
})
export class PolicyForm {
  protected readonly i18n = inject(I18n);
  protected readonly store = inject(PoliciesStore);
  private readonly first = viewChild<ElementRef<HTMLSelectElement>>('first');
  private readonly form = viewChild<ElementRef<HTMLFormElement>>('form');

  /** The level whose rule is changed. */
  readonly policy = input.required<PolicyView>();
  /** The rule was saved. */
  readonly saved = output<void>();
  readonly closed = output<void>();

  /** What is wrong, from the first try on, and the rest of what the forms of the admin screens do with their checks. */
  protected readonly checks = new FormChecks<Field>({ prefix: 'pf', errors: () => this.errors(), form: () => this.form()?.nativeElement, busy: this.store.busy, closed: this.closed });

  protected readonly kinds = KINDS;
  protected readonly kindText = KIND_TEXT;
  protected readonly kind = linkedSignal<Kind>(() => kindOf(this.policy().policy.quorum));
  /** What the box of the number holds. It is kept when another rule is chosen and n onay again, so that what was typed is not lost. */
  protected readonly approvals = linkedSignal(() => {
    const quorum = this.policy().policy.quorum;
    return quorum.type === 'COUNT' ? String(quorum.approvals ?? '') : '';
  });
  protected readonly minutes = linkedSignal(() => String(minutesOf(this.policy().policy.timeout)));
  protected readonly otp = linkedSignal(() => this.policy().policy.otpRequired);
  protected readonly sms = linkedSignal(() => this.policy().policy.smsEnabled);
  /** The admin's code, which every save takes. */
  protected readonly code = new AdminCode('pf-admin-code');

  protected readonly errors = computed(() => {
    const found: Partial<Record<Field, MessageKey>> = {};
    if (this.kind() === 'COUNT') {
      const approvals = wholeNumber(this.approvals());
      if (approvals === null || approvals < 1 || approvals > APPROVALS_MAX) found.approvals = 'policies.errApprovals';
    }
    const minutes = wholeNumber(this.minutes());
    if (minutes === null || minutes < 1 || minutes > MINUTES_MAX) found.minutes = 'policies.errMinutes';
    if (!this.code.complete()) found['admin-code'] = 'code.errLength';
    return found;
  });

  constructor() {
    afterNextRender(() => this.first()?.nativeElement.focus());
  }

  protected typed(event: Event): string {
    return (event.target as HTMLInputElement | HTMLSelectElement).value;
  }

  protected ticked(event: Event): boolean {
    return (event.target as HTMLInputElement).checked;
  }

  protected chooseKind(event: Event): void {
    const chosen = this.typed(event);
    this.kind.set(KINDS.find(kind => kind === chosen) ?? 'COUNT');
  }

  protected async submit(): Promise<void> {
    this.code.begin();
    if (!this.checks.begin()) return;
    try {
      await this.store.change(this.policy().level, this.change(), this.code.value());
      this.code.used();
      this.saved.emit();
    } catch (e) {
      if (!this.code.failed(e)) this.checks.failure.set(failureOf(e));
    }
  }

  /** Every part of the rule, as the server asks: the number of approvals only for n onay, and the code and the SMS either way. */
  private change(): PolicyChange {
    const kind = this.kind();
    return {
      quorum: kind === 'COUNT' ? { type: 'COUNT', approvals: wholeNumber(this.approvals())! } : { type: kind },
      timeoutSeconds: wholeNumber(this.minutes())! * 60,
      otpRequired: this.otp(),
      smsEnabled: this.sms()
    };
  }
}
