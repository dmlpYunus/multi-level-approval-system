import { ChangeDetectionStrategy, Component, ElementRef, Injector, afterNextRender, computed, inject, input, linkedSignal, output, signal, viewChild } from '@angular/core';

import { AddedSystem, AdminSystem, NewSystem, SystemChange } from '../../api/models';
import { I18n } from '../../core/i18n/i18n.service';
import { MessageKey } from '../../core/i18n/tr';
import { reasonOf, refusalText } from '../../core/refusal';
import { SystemsStore } from './systems.store';

/** What the server takes of a system, so that a 400 is rare: the limits of `ConnectedSystem` in the backend. */
const TEXT_MAX = 60;
const CODE = /^[a-z][a-z0-9-]{1,39}$/;
/** The code of the trading demo, which no connected system can have. */
const RESERVED = 'trade-order';

const LABEL = String.raw`[A-Za-z0-9](?:[A-Za-z0-9-]*[A-Za-z0-9])?`;
const HOST = String.raw`(?:${LABEL}(?:\.${LABEL})*\.?|\[[0-9A-Fa-f:.]+\])`;
const REST = String.raw`(?:[^\s<>"{}|\\^\x60%]|%[0-9A-Fa-f]{2})*`;
/**
 * An http or https address with a host, and nothing more (the policy of R19: where the host is, inside the network or
 * outside, is for the admin to say). The host is read the way `java.net.URI` reads it, whose answer decides: labels of
 * ASCII letters, digits and inner hyphens (an underscore, as in a service called `shop_api`, makes it no host), or an
 * address in brackets; then a port, a path, a query or a fragment that has no space and none of the characters the server
 * cannot read. It stays a little more open than the server, which also refuses a host such as `1.2.3` or `a.1b`: that
 * is left to the server's answer, which the form words as a failure to save, and no valid address is turned back.
 */
const WEBHOOK = new RegExp(String.raw`^https?://(?:[^\s/?#@]*@)?${HOST}(?::[0-9]*)?(?:[/?#]${REST})?$`, 'i');

type Field = 'name' | 'type' | 'code' | 'webhook';

/**
 * The fields of a connected system: all of `NewSystem` to connect one, and those of `SystemChange` for a system that is
 * there, whose code is told and cannot be typed, as it never changes. The webhook is optional: blank, it is sent as
 * null. What is wrong shows from the first try on, under its field; what the server turns down shows in the words of this
 * app (its own `detail` is English), under the code when the code is taken and above the buttons otherwise.
 */
@Component({
  selector: 'g-system-form',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <form #form class="g-form" novalidate (submit)="$event.preventDefault(); submit()">
      @if (system(); as connected) {
        <dl class="g-facts">
          <div><dt>{{ i18n.t('col.code') }}</dt><dd>{{ connected.code }}</dd></div>
        </dl>
      }
      <div class="fields">
        <div class="field">
          <label for="sf-name">{{ i18n.t('col.name') }}</label>
          <input #first id="sf-name" class="in" type="text" autocomplete="off" maxlength="60" [value]="name()" (input)="name.set(typed($event))"
                 [attr.aria-invalid]="invalid('name')" [attr.aria-describedby]="describedBy('name')" />
          @if (shown().name; as message) { <small class="err" id="sf-name-err">{{ i18n.t(message) }}</small> }
        </div>
        <div class="field">
          <label for="sf-type">{{ i18n.t('col.requestType') }}</label>
          <input id="sf-type" class="in" type="text" autocomplete="off" maxlength="60" [value]="requestType()" (input)="requestType.set(typed($event))"
                 [attr.aria-invalid]="invalid('type')" [attr.aria-describedby]="describedBy('type')" />
          @if (shown().type; as message) { <small class="err" id="sf-type-err">{{ i18n.t(message) }}</small> }
        </div>
        @if (!system()) {
          <div class="field">
            <label for="sf-code">{{ i18n.t('col.code') }}</label>
            <input id="sf-code" class="in" type="text" autocomplete="off" autocapitalize="none" spellcheck="false" maxlength="40" [value]="code()" (input)="code.set(typed($event))"
                   [attr.aria-invalid]="invalid('code')" [attr.aria-describedby]="describedBy('code')" />
            @if (shown().code; as message) { <small class="err" id="sf-code-err">{{ i18n.t(message) }}</small> }
          </div>
        }
        <div class="field">
          <label for="sf-webhook">{{ i18n.t('systems.webhookUrl') }} <small class="hint">{{ i18n.t('systems.optional') }}</small></label>
          <input id="sf-webhook" class="in" type="url" autocomplete="off" autocapitalize="none" spellcheck="false" [value]="webhook()" (input)="webhook.set(typed($event))"
                 [attr.aria-invalid]="invalid('webhook')" [attr.aria-describedby]="describedBy('webhook')" />
          @if (shown().webhook; as message) { <small class="err" id="sf-webhook-err">{{ i18n.t(message) }}</small> }
        </div>
      </div>
      @if (failure(); as message) { <p class="error" role="alert">{{ i18n.t(message) }}</p> }
      <div class="actions">
        <button type="submit" class="g-btn primary" [disabled]="store.busy()" [attr.aria-busy]="store.busy()">{{ i18n.t(system() ? 'common.save' : 'systems.addSubmit') }}</button>
        <button type="button" class="g-btn ghost" [disabled]="store.busy()" (click)="leave()">{{ i18n.t('common.back') }}</button>
      </div>
    </form>`,
  styles: `:host { display: block; }`
})
export class SystemForm {
  protected readonly i18n = inject(I18n);
  protected readonly store = inject(SystemsStore);
  private readonly injector = inject(Injector);
  private readonly first = viewChild<ElementRef<HTMLInputElement>>('first');
  private readonly form = viewChild<ElementRef<HTMLFormElement>>('form');

  /** The system to change; none to connect a new one. */
  readonly system = input<AdminSystem | null>(null);
  /** A system was connected: it is in it, with the key and the webhook secret to hand over. */
  readonly added = output<AddedSystem>();
  /** The changes were saved. */
  readonly saved = output<void>();
  readonly closed = output<void>();

  protected readonly name = linkedSignal(() => this.system()?.name ?? '');
  protected readonly requestType = linkedSignal(() => this.system()?.requestType ?? '');
  protected readonly code = signal('');
  protected readonly webhook = linkedSignal(() => this.system()?.webhookUrl ?? '');
  protected readonly attempted = signal(false);
  /** What the server turned the save down for, when it was no field of the form's. */
  protected readonly failure = signal<MessageKey | null>(null);
  /** The code that the server said is taken: it stays wrong until another is typed. */
  private readonly taken = signal<string | null>(null);

  protected readonly errors = computed(() => {
    const found: Partial<Record<Field, MessageKey>> = {};
    const name = this.name().trim();
    if (!name || name.length > TEXT_MAX) found.name = 'systems.errName';
    const requestType = this.requestType().trim();
    if (!requestType || requestType.length > TEXT_MAX) found.type = 'systems.errRequestType';
    if (!this.system()) {
      const code = this.code().trim();
      if (!CODE.test(code)) found.code = 'systems.errCode';
      else if (code === RESERVED) found.code = 'systems.errCodeReserved';
      else if (code === this.taken()) found.code = 'refusal.CODE_TAKEN';
    }
    const webhook = this.webhook().trim();
    if (webhook && !WEBHOOK.test(webhook)) found.webhook = 'systems.errWebhook';
    return found;
  });
  /** What is wrong, from the first try on. */
  protected readonly shown = computed<Partial<Record<Field, MessageKey>>>(() => (this.attempted() ? this.errors() : {}));

  constructor() {
    afterNextRender(() => this.first()?.nativeElement.focus());
  }

  protected typed(event: Event): string {
    return (event.target as HTMLInputElement).value;
  }

  protected invalid(field: Field): true | null {
    return this.shown()[field] ? true : null;
  }

  protected describedBy(field: Field): string | null {
    return this.shown()[field] ? `sf-${field}-err` : null;
  }

  /**
   * Gives the form up. Not while the store is changing something: an add that is on its way has an answer, a key and a
   * webhook secret, that need this form to be there to be shown, and the owner makes the screen over when it has the answer.
   */
  protected leave(): void {
    if (!this.store.busy()) this.closed.emit();
  }

  protected async submit(): Promise<void> {
    if (this.store.busy()) return;
    this.attempted.set(true);
    this.failure.set(null);
    if (Object.keys(this.errors()).length) {
      this.focusFirstError();
      return;
    }
    try {
      const connected = this.system();
      if (connected) {
        await this.store.change(connected.id, this.change());
        this.saved.emit();
      } else {
        this.added.emit(await this.store.add(this.newSystem()));
      }
    } catch (e) {
      if (reasonOf(e) === 'CODE_TAKEN') {
        this.taken.set(this.code().trim());
        this.focusFirstError();
      } else {
        this.failure.set(refusalText(e, 'systems.saveFailed'));
      }
    }
  }

  /** A blank webhook is sent as null: `Api` makes it so, as the server refuses an empty one. */
  private newSystem(): NewSystem {
    return { name: this.name().trim(), requestType: this.requestType().trim(), code: this.code().trim(), webhookUrl: this.webhook().trim() };
  }

  private change(): SystemChange {
    return { name: this.name().trim(), requestType: this.requestType().trim(), webhookUrl: this.webhook().trim() };
  }

  /** Puts the cursor in the first field that is wrong, once its message is on the screen. */
  private focusFirstError(): void {
    afterNextRender(() => this.form()?.nativeElement.querySelector<HTMLElement>('[aria-invalid="true"]')?.focus(), { injector: this.injector });
  }
}
