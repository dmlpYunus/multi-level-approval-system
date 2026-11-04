import { NgTemplateOutlet } from '@angular/common';
import { ChangeDetectionStrategy, Component, inject, input, output } from '@angular/core';

import { UserSummary } from '../api/models';
import { I18n } from '../core/i18n/i18n.service';
import { MessageKey } from '../core/i18n/tr';

/** The requester's name and role; with {@code controls} it opens their profile. */
@Component({
  selector: 'g-person-card',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (controls()) {
      <button type="button" class="person btn" [attr.aria-expanded]="expanded()" [attr.aria-controls]="controls()" (click)="toggled.emit()">
        <ng-container *ngTemplateOutlet="body" />
        <span class="more">{{ i18n.t('requester.profile') }}<i class="pi pi-chevron-right" aria-hidden="true"></i></span>
      </button>
    } @else {
      <div class="person"><ng-container *ngTemplateOutlet="body" /></div>
    }
    <ng-template #body>
      <span class="avatar" aria-hidden="true"><i class="pi pi-user"></i></span>
      <span class="name"><b>{{ user().displayName }}</b><span class="sr-only">, </span><span class="sub">{{ i18n.t(roleKey()) }}, {{ i18n.t('requester.since', { date: i18n.month(user().memberSince) }) }}</span></span>
    </ng-template>`,
  styles: `
    .person { display: flex; align-items: center; gap: 10px; text-align: left; }
    .btn { padding: 4px 10px 4px 4px; margin: -4px 0; background: none; border: 1px solid transparent; border-radius: 6px; cursor: pointer; }
    .btn:hover { background: var(--g-row-hover); border-color: var(--g-rule); }
    .btn:hover b { text-decoration: underline; text-underline-offset: 3px; }
    .btn[aria-expanded="true"] { background: var(--g-white); border-color: var(--g-acc); }
    .avatar { display: grid; place-items: center; width: 36px; height: 36px; border-radius: 50%; background: var(--g-avatar); color: var(--g-cover); flex: none; }
    .name { display: block; }
    .name b { display: block; font-size: 15px; font-weight: 700; line-height: 1.2; }
    .sub { color: var(--g-muted); font-size: 13px; }
    .more { display: inline-flex; align-items: center; gap: 4px; margin-left: 6px; color: var(--g-acc); font-size: 12.5px; font-weight: 600; }
    .more .pi { font-size: 10px; transition: transform .15s; }
    [aria-expanded="true"] .more .pi { transform: rotate(90deg); }
  `,
  imports: [NgTemplateOutlet]
})
export class PersonCard {
  protected readonly i18n = inject(I18n);
  readonly user = input.required<UserSummary>();
  readonly controls = input<string | null>(null);
  readonly expanded = input(false);
  readonly toggled = output<void>();
  protected roleKey(): MessageKey {
    const role = this.user().role;
    return role === 'TRADER' ? 'role.TRADER' : role === 'REQUESTER' ? 'role.REQUESTER' : role === 'ADMIN' ? 'role.ADMIN' : 'login.asApprover';
  }
}
