import { HttpErrorResponse } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, Injector, afterNextRender, computed, inject, input, signal, viewChild } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';

import { ApprovalView } from '../../api/models';
import { Auth } from '../../core/auth/auth.service';
import { CodeRefusal, codeRefusalOf, codeRefusalText } from '../../core/code-problem';
import { DemoCode } from '../../core/demo-code';
import { I18n } from '../../core/i18n/i18n.service';
import { CODE_LENGTH, CodeField } from '../../ui/code-field';
import { AdminStore } from './admin.store';

const MIN_REASON = 3;

/**
 * Reject alone with a reason; bypass sits behind a disclosure and takes a reason and the admin's one-time code. An
 * admin's own request offers neither: the server refuses both (OWN_REQUEST), so the screen does not ask for them.
 */
@Component({
  selector: 'g-admin-actions',
  imports: [FormsModule, RouterLink, CodeField],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (approval().status !== 'PENDING_APPROVAL') {
      @if (done(); as outcome) { <p class="ok act" role="status">{{ i18n.t(outcome === 'approved' ? 'admin.approved' : 'admin.rejected') }}</p> }
    } @else if (!ownRequest()) {
    <div class="act">
      <label class="field"><span>{{ i18n.t('admin.rejectReason') }} <small>{{ i18n.t('admin.required') }}</small></span>
        <input class="in" [placeholder]="i18n.t('admin.rejectReason')" [ngModel]="reason()" (ngModelChange)="reason.set($event)" [ngModelOptions]="{ standalone: true }" maxlength="500" /></label>
      @if (done(); as outcome) { <p class="ok" role="status">{{ i18n.t(outcome === 'approved' ? 'admin.approved' : 'admin.rejected') }}</p> }
      @if (failed()) { <p class="err" role="alert">{{ i18n.t('decide.failed') }}</p> }
      <button type="button" class="btn danger" [disabled]="!canReject() || busy()" (click)="reject()"><i class="pi pi-times" aria-hidden="true"></i>{{ i18n.t('admin.reject') }}</button>
    </div>
    <div class="act">
      <button type="button" class="btn ghost wide" [attr.aria-expanded]="bypassOpen()" aria-controls="bypass" (click)="toggleBypass()"><i class="pi pi-key" aria-hidden="true"></i>{{ i18n.t('admin.bypassOpen') }}</button>
      @if (bypassOpen()) {
        <div class="bypass" id="bypass">
          <g-code-field id="bypass-code" [(value)]="code" [invalid]="codeProblem() !== null" errorId="bypass-code-error" />
          @if (problemText(); as message) { <p class="err" id="bypass-code-error" role="alert">{{ message }}</p> }
          <label class="field"><span>{{ i18n.t('admin.bypassReason') }} <small>{{ i18n.t('admin.required') }}</small></span>
            <input class="in" [placeholder]="i18n.t('admin.bypassReason')" [ngModel]="bypassReason()" (ngModelChange)="bypassReason.set($event)" [ngModelOptions]="{ standalone: true }" maxlength="500" /></label>
          @if (bypassFailed(); as why) { <p class="err" role="alert">{{ i18n.t(why === 'late' ? 'decide.late' : 'decide.failed') }}</p> }
          <button type="button" class="btn primary" [disabled]="!canBypass() || busy()" (click)="bypass()">{{ i18n.t('admin.bypass') }}</button>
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
    .ok { color: var(--g-ok); font-weight: 600; }
    .trail { display: inline-flex; align-items: center; gap: 6px; justify-self: start; padding-top: 12px; font-size: 13px; font-weight: 600; }
    .trail .pi { font-size: 12px; }
    .err { color: var(--g-no); font-weight: 600; }
  `
})
export class AdminActions {
  protected readonly i18n = inject(I18n);
  private readonly store = inject(AdminStore);
  private readonly auth = inject(Auth);
  private readonly demoCode = inject(DemoCode);
  private readonly injector = inject(Injector);
  private readonly codeField = viewChild(CodeField);
  readonly approval = input.required<ApprovalView>();
  protected readonly ownRequest = computed(() => this.approval().requesterId === this.auth.user()?.id);
  protected readonly reason = signal('');
  protected readonly bypassReason = signal('');
  protected readonly code = signal('');
  protected readonly busy = signal(false);
  protected readonly done = signal<'rejected' | 'approved' | null>(null);
  protected readonly failed = signal(false);
  protected readonly bypassFailed = signal<'late' | 'failed' | null>(null);
  /** Why the server turned the code down, and until when code entry is closed; the form stays open with the text. */
  protected readonly codeProblem = signal<CodeRefusal | null>(null);
  protected readonly problemText = computed(() => {
    const refusal = this.codeProblem();
    return refusal ? codeRefusalText(this.i18n, refusal) : null;
  });
  protected readonly bypassOpen = signal(false);
  protected readonly canReject = computed(() => this.reason().trim().length >= MIN_REASON);
  protected readonly canBypass = computed(() => this.bypassReason().trim().length >= MIN_REASON && this.code().length === CODE_LENGTH);

  /** Opens or closes the bypass form. It starts clean each time it opens: what a failed attempt left on it is of no use to the next. */
  protected toggleBypass(): void {
    const open = !this.bypassOpen();
    this.bypassOpen.set(open);
    if (open) {
      this.code.set('');
      this.codeProblem.set(null);
      this.bypassFailed.set(null);
    }
  }

  protected async reject(): Promise<void> {
    if (!this.canReject() || this.busy()) return;
    this.busy.set(true);
    this.failed.set(false);
    try {
      await this.store.reject(this.approval().id, this.reason().trim());
      this.done.set('rejected');
      this.reason.set('');
    } catch {
      this.failed.set(true);
    } finally {
      this.busy.set(false);
    }
  }

  protected async bypass(): Promise<void> {
    if (!this.canBypass() || this.busy()) return;
    this.busy.set(true);
    this.codeProblem.set(null);
    this.bypassFailed.set(null);
    try {
      await this.store.bypass(this.approval().id, this.bypassReason().trim(), this.code());
      this.done.set('approved');
      this.bypassReason.set('');
      this.code.set('');
    } catch (e) {
      const refusal = codeRefusalOf(e);
      if (refusal) {
        // the form stays open for the next code; a refused or used one is not kept, and the button that was pressed is off again
        this.codeProblem.set(refusal);
        if (refusal.problem !== 'locked') this.code.set('');
        afterNextRender(() => this.codeField()?.focus(), { injector: this.injector });
      } else {
        this.bypassFailed.set(e instanceof HttpErrorResponse && e.status === 409 && e.error?.violation === 'DEADLINE_PASSED' ? 'late' : 'failed');
      }
    } finally {
      this.busy.set(false);
      // however the attempt ended, the hint is asked again: the next code if this one was used, the current one otherwise
      this.demoCode.refresh();
    }
  }
}
