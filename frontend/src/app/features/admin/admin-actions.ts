import { ChangeDetectionStrategy, Component, computed, inject, input, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';

import { ApprovalView } from '../../api/models';
import { I18n } from '../../core/i18n/i18n.service';
import { AdminStore } from './admin.store';

const MIN_REASON = 3;

/** Reject alone with a reason; bypass sits behind a disclosure and stays off until the code check exists. */
@Component({
  selector: 'g-admin-actions',
  imports: [FormsModule, RouterLink],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (approval().status !== 'PENDING_APPROVAL') {
      @if (done()) { <p class="ok act" role="status">{{ i18n.t('admin.rejected') }}</p> }
    } @else {
    <div class="act">
      <label class="field"><span>{{ i18n.t('admin.rejectReason') }} <small>{{ i18n.t('admin.required') }}</small></span>
        <input class="in" [placeholder]="i18n.t('admin.rejectReason')" [ngModel]="reason()" (ngModelChange)="reason.set($event)" [ngModelOptions]="{ standalone: true }" maxlength="500" /></label>
      @if (done()) { <p class="ok" role="status">{{ i18n.t('admin.rejected') }}</p> }
      @if (failed()) { <p class="err" role="alert">{{ i18n.t('decide.failed') }}</p> }
      <button type="button" class="btn danger" [disabled]="!canReject() || busy()" (click)="reject()"><i class="pi pi-times" aria-hidden="true"></i>{{ i18n.t('admin.reject') }}</button>
    </div>
    <div class="act">
      <button type="button" class="btn ghost wide" [attr.aria-expanded]="bypassOpen()" aria-controls="bypass" (click)="bypassOpen.set(!bypassOpen())"><i class="pi pi-key" aria-hidden="true"></i>{{ i18n.t('admin.bypassOpen') }}</button>
      @if (bypassOpen()) {
        <div class="bypass" id="bypass">
          <label class="field"><span>{{ i18n.t('admin.code') }} <small>{{ i18n.t('common.planned') }}</small></span><input class="in" disabled [placeholder]="i18n.t('admin.codePlaceholder')" /></label>
          <label class="field"><span>{{ i18n.t('admin.bypassReason') }} <small>{{ i18n.t('admin.required') }}</small></span><input class="in" [placeholder]="i18n.t('admin.bypassReason')" /></label>
          <div class="foot"><span class="cap" id="bypass-why">{{ i18n.t('admin.codeNeeded') }}</span><button type="button" class="btn primary" disabled aria-describedby="bypass-why">{{ i18n.t('admin.bypass') }}</button></div>
          <p class="note"><i class="pi pi-bell" aria-hidden="true"></i>{{ i18n.t('admin.bypassNote') }}</p>
        </div>
      }
    </div>
    }
    <a class="trail" routerLink="/admin/audit" [queryParams]="{ request: approval().id }"><i class="pi pi-list" aria-hidden="true"></i>{{ i18n.t('admin.trail') }}</a>`,
  styles: `
    :host { display: grid; gap: 12px; }
    .act { display: grid; gap: 10px; padding-top: 12px; border-top: 1px solid var(--g-rule); }
    .field { display: grid; gap: 5px; }
    .field span { font-size: 12.5px; font-weight: 600; }
    .field small { color: var(--g-muted); font-weight: 400; }
    .in { height: 38px; width: 100%; border: 1px solid var(--g-field); border-radius: 6px; background: var(--g-white); padding: 0 10px; }
    .in:disabled { background: var(--g-paper); color: var(--g-muted); border-color: var(--g-rule); cursor: not-allowed; }
    .in::placeholder { color: var(--g-muted); opacity: 1; }
    .btn { justify-self: end; display: inline-flex; align-items: center; justify-content: center; gap: 8px; height: 40px; padding: 0 18px; border-radius: 6px; border: 1px solid transparent; font-weight: 600; cursor: pointer; }
    .btn .pi { font-size: 12px; }
    .btn.wide { justify-self: stretch; }
    .danger { background: var(--g-leaf); color: var(--g-no); border-color: var(--g-no); }
    .danger:hover:not(:disabled) { background: var(--g-no-tint); }
    .ghost { background: var(--g-leaf); border-color: var(--g-field); }
    .ghost:hover { background: var(--g-paper); }
    .primary { background: var(--g-acc); color: var(--g-white); }
    .btn:disabled { background: var(--g-rule-soft); color: var(--g-muted); border-color: var(--g-rule); cursor: not-allowed; }
    .bypass { display: grid; gap: 10px; }
    .foot { display: flex; align-items: center; justify-content: flex-end; gap: 10px; flex-wrap: wrap; }
    .cap { flex: 1; min-width: 140px; color: var(--g-muted); font-size: 12px; }
    .note { display: flex; gap: 8px; color: var(--g-muted); font-size: 12.5px; }
    .note .pi { margin-top: 2px; }
    .ok { color: var(--g-ok); font-weight: 600; }
    .trail { display: inline-flex; align-items: center; gap: 6px; justify-self: start; padding-top: 12px; font-size: 13px; font-weight: 600; }
    .trail .pi { font-size: 12px; }
    .err { color: var(--g-no); font-weight: 600; }
  `
})
export class AdminActions {
  protected readonly i18n = inject(I18n);
  private readonly store = inject(AdminStore);
  readonly approval = input.required<ApprovalView>();
  protected readonly reason = signal('');
  protected readonly busy = signal(false);
  protected readonly done = signal(false);
  protected readonly failed = signal(false);
  protected readonly bypassOpen = signal(false);
  protected readonly canReject = computed(() => this.reason().trim().length >= MIN_REASON);

  protected async reject(): Promise<void> {
    this.busy.set(true);
    this.failed.set(false);
    try {
      await this.store.reject(this.approval().id, this.reason().trim());
      this.done.set(true);
      this.reason.set('');
    } catch {
      this.failed.set(true);
    } finally {
      this.busy.set(false);
    }
  }
}
