import { HttpErrorResponse } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, ElementRef, Injector, afterNextRender, computed, inject, signal, viewChild } from '@angular/core';
import { firstValueFrom } from 'rxjs';

import { CodeSetup } from '../../api/models';
import { Api } from '../../core/api.service';
import { Auth } from '../../core/auth/auth.service';
import { CodeRefusal, codeRefusalOf, codeRefusalText } from '../../core/code-problem';
import { I18n } from '../../core/i18n/i18n.service';
import { MessageKey } from '../../core/i18n/tr';
import { reasonOf, refusalText } from '../../core/refusal';
import { CODE_LENGTH, CodeField } from '../../ui/code-field';
import { QUIET_ZONE, qrOf } from '../../ui/qr-path';
import { SecretOnce } from '../../ui/secret-once';

/**
 * Whether asking for the key again can end differently: the server did not answer (status 0) or failed (5xx), or the setup
 * lost a race to another that stands, and a new call replaces the setup that stands. Any other refusal is the server's answer
 * to this person, a phone that is linked already (CODE_LINKED) or a role that links none (CODE_NOT_FOR_ROLE) among them, and
 * would be the same again.
 */
function askingAgainCanHelp(error: unknown): boolean {
  return error instanceof HttpErrorResponse && (error.status === 0 || error.status >= 500 || reasonOf(error) === 'CODE_SETUP_RACE');
}

/**
 * The second step of a first login, for approvers and admins, who give a one-time code with their decisions: they link a
 * phone. The server gives a key once, as soon as this step is there, and each call makes a new one; it is shown as a QR code
 * to scan, as the link that a phone opens in its authenticator (a person who sets up on the phone itself cannot scan its own
 * screen), and as the key in groups of four to type and copy. The code that the app then shows is typed here, and the
 * answer is a login's, with the roles: taken at once, as the token of the stream and of every screen after this one.
 * The key, the link and the code live in this step and nowhere else: not in a store, not in storage, and in no message,
 * and the key and the link leave the screen as soon as the phone is linked. What the server turns down is told in the
 * words of this app (its own `detail` is English).
 */
@Component({
  selector: 'g-code-step',
  imports: [CodeField, SecretOnce],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <section class="g-panel" aria-labelledby="code-h">
      <header><h1 #title id="code-h" tabindex="-1">{{ i18n.t('setup.codeTitle') }}</h1></header>
      @if (setup(); as given) {
        <div class="spread">
          <div class="stub">
            @if (qr(); as image) {
              <svg class="qr" role="img" [attr.aria-label]="i18n.t('setup.qr')" [attr.viewBox]="image.box">
                <rect [attr.x]="image.start" [attr.y]="image.start" [attr.width]="image.whole" [attr.height]="image.whole" />
                <path [attr.d]="image.path" />
              </svg>
            }
            <a class="open" [href]="given.uri"><i class="pi pi-external-link" aria-hidden="true"></i>{{ i18n.t('setup.openInApp') }}</a>
          </div>
          <form class="g-form leaf" novalidate (submit)="$event.preventDefault(); confirm()">
            <g-secret-once [label]="i18n.t('setup.key')" [value]="given.key" />
            <div class="code">
              <g-code-field id="setup-code" [(value)]="code" [invalid]="codeProblem() !== null" errorId="setup-code-error" />
              @if (problemText(); as message) { <p class="error" id="setup-code-error" role="alert">{{ message }}</p> }
            </div>
            @if (failure(); as message) { <p class="error" role="alert">{{ i18n.t(message) }}</p> }
            <div class="actions">
              <button type="submit" class="g-btn primary" [disabled]="busy() || code().length !== codeLength" [attr.aria-busy]="busy()">{{ i18n.t('setup.codeSubmit') }}</button>
            </div>
          </form>
        </div>
      } @else if (loadFailure(); as failed) {
        <p class="problem" role="alert">{{ i18n.t(failed.text) }} @if (failed.again) { <button type="button" class="g-btn-sm" (click)="start()">{{ i18n.t('common.retry') }}</button> }</p>
      } @else {
        <p class="loading" role="status">{{ i18n.t('common.loading') }}</p>
      }
    </section>`,
  styles: `
    :host { display: block; }
    h1:focus { outline: none; }
    h1:focus-visible { outline: 2px solid var(--g-acc); outline-offset: 2px; }
    .spread { display: grid; grid-template-columns: auto minmax(0, 1fr); border-top: 1px solid var(--g-rule); }
    .stub { display: grid; align-content: start; justify-items: center; gap: 12px; padding: 16px 20px 20px; background: var(--g-stub); border-right: 1px dashed var(--g-perf); border-radius: 0 0 0 6px; }
    .qr { width: 220px; max-width: 100%; height: auto; shape-rendering: crispEdges; }
    .qr rect { fill: var(--g-white); }
    .qr path { fill: var(--g-ink); }
    .open { display: inline-flex; align-items: center; gap: 6px; font-weight: 600; }
    .open .pi { font-size: 12px; }
    .leaf { align-content: start; padding: 16px 20px 20px; }
    .code { display: grid; gap: 8px; }
    .problem, .loading { margin: 0; padding: 4px 16px 16px; }
    .problem { display: flex; flex-wrap: wrap; align-items: center; gap: 8px 12px; color: var(--g-no); font-weight: 600; }
    @media (max-width: 720px) {
      .spread { grid-template-columns: minmax(0, 1fr); }
      .stub { border-right: 0; border-bottom: 1px dashed var(--g-perf); border-radius: 0; }
    }
  `
})
export class CodeStep {
  protected readonly i18n = inject(I18n);
  private readonly api = inject(Api);
  private readonly auth = inject(Auth);
  private readonly injector = inject(Injector);
  private readonly title = viewChild<ElementRef<HTMLElement>>('title');
  private readonly codeField = viewChild(CodeField);

  /** The key and the link that the server gave, once; none until it does, and none again as soon as the phone is linked. */
  protected readonly setup = signal<CodeSetup | null>(null);
  /** Why the key could not be had, in the words of this app, and whether asking again can end differently. */
  protected readonly loadFailure = signal<{ text: MessageKey; again: boolean } | null>(null);
  /** The digits of the code that the phone shows. */
  protected readonly code = signal('');
  /** Why the server turned the code down, and until when code entry is closed; the step stays for the next one. */
  protected readonly codeProblem = signal<CodeRefusal | null>(null);
  /** What else the server turned the code down for, in the words of this app. */
  protected readonly failure = signal<MessageKey | null>(null);
  /** Whether the code is on its way: nothing is sent twice. */
  protected readonly busy = signal(false);
  protected readonly problemText = computed(() => {
    const refusal = this.codeProblem();
    return refusal ? codeRefusalText(this.i18n, refusal) : null;
  });
  protected readonly codeLength = CODE_LENGTH;

  /** The link as a QR code, with the light around it that makes it readable on any ground. */
  protected readonly qr = computed(() => {
    const given = this.setup();
    if (!given) return null;
    const { path, side } = qrOf(given.uri);
    const whole = side + 2 * QUIET_ZONE;
    return { path, start: -QUIET_ZONE, whole, box: `${-QUIET_ZONE} ${-QUIET_ZONE} ${whole} ${whole}` };
  });

  constructor() {
    // a person arriving hears what the step is; the box would bring up a keyboard that hides the QR code on a phone
    afterNextRender(() => this.title()?.nativeElement.focus());
    void this.start();
  }

  /** Asks for the key, which is made new each time. Once as the step is entered, and again when the person asks. */
  protected async start(): Promise<void> {
    this.loadFailure.set(null);
    try {
      this.setup.set(await firstValueFrom(this.api.codeSetup()));
    } catch (e) {
      this.loadFailure.set({ text: refusalText(e, 'setup.keyFailed'), again: askingAgainCanHelp(e) });
    }
  }

  protected async confirm(): Promise<void> {
    if (this.busy() || this.code().length !== CODE_LENGTH) return;
    this.busy.set(true);
    this.codeProblem.set(null);
    this.failure.set(null);
    const sentWith = this.auth.token();
    try {
      const answer = await firstValueFrom(this.api.confirmCode(this.code()));
      // a person who pressed Çıkış meanwhile has ended their session, which an answer must not bring back
      if (this.auth.token() !== sentWith) return;
      // the answer has the roles, and is taken before anything else is asked: it is the token of every screen after this
      this.auth.applyLogin(answer);
      // the key and the link are of no use now: they leave the screen at once, and the step stays busy until it is gone
      this.setup.set(null);
    } catch (e) {
      this.busy.set(false);
      const refusal = codeRefusalOf(e);
      if (refusal) {
        // the step stays for the next code; a refused or used one is not kept
        this.codeProblem.set(refusal);
        if (refusal.problem !== 'locked') this.code.set('');
        afterNextRender(() => this.codeField()?.focus(), { injector: this.injector });
      } else {
        this.failure.set(refusalText(e, 'setup.codeFailed'));
      }
    }
  }
}
