import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import { ApprovalView, UserSummary } from '../api/models';
import { I18n } from '../core/i18n/i18n.service';
import { RequestTypes } from '../core/request-types';

/**
 * What a request that is not an order says about itself: its title and kind as the heading, the facts every request
 * has, and under Details the lines its system sent, in the order sent. The kind, the system, the title and the details
 * are the system's own words and are never translated.
 */
@Component({
  selector: 'g-request-facts',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <h2 class="title" [attr.aria-level]="phone() ? 1 : 2" [attr.role]="phone() ? 'heading' : null">{{ approval().title }} <small>{{ types.kind(approval().subject.type) }}</small></h2>
    <dl class="facts">
      <dt>{{ i18n.t('leaf.requester') }}</dt><dd>{{ requester()?.displayName }}</dd>
      @if (system(); as name) { <dt>{{ i18n.t('leaf.system') }}</dt><dd>{{ name }}</dd> }
      <dt>{{ i18n.t('leaf.submitted') }}</dt><dd>{{ i18n.time(approval().submittedAt) }}</dd>
      <dt>{{ i18n.t('leaf.rule') }}</dt><dd>{{ ruleValue() }}</dd>
      <dt>{{ i18n.t('leaf.deadline') }}</dt><dd>{{ i18n.time(approval().deadline) }}</dd>
      <dt>{{ i18n.t('leaf.verification') }}</dt><dd>{{ i18n.t(approval().otpRequired ? 'code.label' : 'leaf.otpNone') }}</dd>
    </dl>
    @if (approval().details.length) {
      <div class="details">
        <h3 [attr.aria-level]="phone() ? 2 : null">{{ i18n.t('leaf.details') }}</h3>
        <dl class="facts">
          @for (d of approval().details; track $index) { <dt>{{ d.label }}</dt><dd>{{ d.value }}</dd> }
        </dl>
      </div>
    }`,
  styles: `
    :host { display: grid; gap: 12px; min-width: 0; }
    .title { font-size: 17px; display: flex; align-items: baseline; gap: 4px 10px; flex-wrap: wrap; overflow-wrap: anywhere; }
    .title small { color: var(--g-muted); font-weight: 400; font-size: 14px; }
    .details { display: grid; gap: 6px; padding-top: 12px; border-top: 1px solid var(--g-rule); }
    .facts { display: grid; grid-template-columns: fit-content(45%) 1fr; gap: 3px 14px; font-size: 13px; }
    .facts dt { color: var(--g-muted); overflow-wrap: anywhere; }
    .facts dd { min-width: 0; overflow-wrap: anywhere; }
    .details dd { white-space: pre-line; }
  `
})
export class RequestFacts {
  protected readonly i18n = inject(I18n);
  protected readonly types = inject(RequestTypes);

  readonly approval = input.required<ApprovalView>();
  readonly requester = input.required<UserSummary | null>();
  /** On a phone the title is the heading of the whole screen. */
  readonly phone = input(false);

  /** The system that sends this kind of request; the fact is left out until the server has named it. */
  protected readonly system = computed(() => this.types.system(this.approval().subject.type));
  protected readonly ruleValue = computed(() => this.i18n.t('leaf.ruleValue', {
    required: this.approval().requiredApprovals, eligible: this.approval().eligibleApprovers
  }));
}
