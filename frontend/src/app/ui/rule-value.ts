import { ChangeDetectionStrategy, Component, computed, inject, input } from '@angular/core';

import { ApprovalView } from '../api/models';
import { I18n } from '../core/i18n/i18n.service';

/**
 * The value of a request's approval rule, "2 / 3 yetkili onaycı", with a mark beside the count when the approvals needed
 * were reduced to a majority of the eligible approvers. The mark is part of the same value, so it is read with the count.
 * Staff only.
 */
@Component({
  selector: 'g-rule-value',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `{{ value() }} @if (approval().quorumReduced) {<span class="g-flag"><i class="pi pi-arrow-down" aria-hidden="true"></i>{{ i18n.t('leaf.reduced') }}</span>}`,
  styles: `:host { display: flex; flex-wrap: wrap; align-items: baseline; gap: 2px 8px; min-width: 0; }`
})
export class RuleValue {
  protected readonly i18n = inject(I18n);
  readonly approval = input.required<ApprovalView>();
  protected readonly value = computed(() => this.i18n.t('leaf.ruleValue', {
    required: this.approval().requiredApprovals, eligible: this.approval().eligibleApprovers
  }));
}
