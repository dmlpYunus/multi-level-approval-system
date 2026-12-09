import { ChangeDetectionStrategy, Component, ElementRef, afterNextRender, computed, inject, input, linkedSignal, output, signal, viewChild } from '@angular/core';

import { AddedSystem, AdminSystem, NewSystem, SystemChange } from '../../api/models';
import { I18n } from '../../core/i18n/i18n.service';
import { MessageKey } from '../../core/i18n/tr';
import { reasonOf, refusalText } from '../../core/refusal';
import { CodeField } from '../../ui/code-field';
import { FormChecks } from '../../ui/form-checks';
import { AdminCode } from './admin-code';
import { SystemsStore } from './systems.store';

/** What the server takes of a system, so that a 400 is rare: the limits of `ConnectedSystem` in the backend. */
const TEXT_MAX = 60;
const CODE = /^[a-z][a-z0-9-]{1,39}$/;
/** The code of the trading demo, which no connected system can have. */
const RESERVED = 'trade-order';

const ESCAPE = '%[0-9A-Fa-f]{2}';
/** A character beyond ASCII that is no control and no space: the server takes it as it is. */
const OTHER = String.raw`[^\x00-\x9f\u00a0\u1680\u2000-\u200a\u2028\u2029\u202f\u205f\u3000]`;
const PATH = String.raw`(?:[A-Za-z0-9\-_.!~*'():@&=+$,;/]|${ESCAPE}|${OTHER})*`;
const QUERY = String.raw`(?:[A-Za-z0-9\-_.!~*'();/?:@&=+$,\[\]]|${ESCAPE}|${OTHER})*`;
const LABEL = String.raw`[A-Za-z0-9](?:[A-Za-z0-9-]*[A-Za-z0-9])?`;
const HOST = String.raw`(?:${LABEL}(?:\.${LABEL})*\.?|\[[0-9A-Fa-f:.]+(?:%[A-Za-z0-9_.]+)?\])`;
/**
 * An http or https address with a host and without a user name or a password, and nothing more: where the host is,
 * inside the network or outside, is for the admin to say (R19), and a user name or a password would never be sent, as
 * the gate's HTTP client takes none from an address, while the list of systems and the audit trail would show them (R38).
 * What is checked is the grammar of `java.net.URI`, which reads the address on the server, and the server's rule on the
 * user:
 * - nothing between the `//` and the host, so no `@` before the first `/`, `?` or `#` ({@link WITH_USER} tells such
 *   an address apart, for its own text);
 * - the host, which takes ASCII only: labels of letters, digits and inner hyphens between dots (an underscore, as in a
 *   service called `shop_api`, makes it no host), or an address in brackets with a zone after a `%` if it has one
 *   (letters, digits, `_` and `.`, and no hyphen); then a port of digits, if there is one;
 * - the path: letters, digits, `-_.!~*'()`, `:@&=+$,;/` and `%` with two hex digits, and no brackets;
 * - the query, and the fragment after it: letters, digits, `-_.!~*'()`, `;/?:@&=+$,`, brackets and `%` with two hex
 *   digits, and a fragment has no `#` of its own;
 * - in the path, the query and the fragment, any character beyond ASCII that is no control and no space.
 * Nothing that the server takes is turned back: a differential run against `java.net.URI` and the server's rule on the
 * user, of 400,000 generated addresses and 11,568 chosen ones, found none. It stays a little more open in three places,
 * which the server's 400 answers and the form words as a failure to save: a host of two labels or more whose last label
 * starts with a digit and that is not four numbers up to 255 (`1.2.3`, `a.1b`, `256.1.1.1`; a host of one label, such
 * as `123`, is taken by both); an address in brackets that is no IPv6 address (`[1:2:3]`); and a port above 2147483647
 * (`http://a.b:2147483648/`), which `java.net.URI` does not take for a port.
 */
const WEBHOOK = new RegExp(String.raw`^https?://${HOST}(?::[0-9]*)?(?:/${PATH})?(?:\?${QUERY})?(?:#${QUERY})?$`, 'i');
/**
 * An http or https address with an `@` before the first `/`, `?` or `#`: it has a user name or a password, or an empty
 * user.
 */
const WITH_USER = /^https?:\/\/[^/?#]*@/i;

type Field = 'name' | 'type-tr' | 'type-en' | 'code' | 'webhook' | 'admin-code';

/**
 * The fields of a connected system: all of `NewSystem` to connect one, and those of `SystemChange` for a system that is
 * there, whose code is told and cannot be typed, as it never changes. The webhook is optional: blank, it is sent as
 * null. Connecting a system takes the admin's one-time code, in a field under the others ({@link AdminCode}); a change
 * does not. What is wrong shows from the first try on, under its field; what the server turns down shows in the words of
 * this app (its own `detail` is English), under the system's code when that code is taken, under the webhook when the
 * server does not call a private address, under the admin's code when it is turned down, and above the buttons otherwise.
 */
@Component({
  selector: 'g-system-form',
  imports: [CodeField],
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
                 [attr.aria-invalid]="checks.invalid('name')" [attr.aria-describedby]="checks.describedBy('name')" />
          @if (checks.shown().name; as message) { <small class="err" id="sf-name-err">{{ i18n.t(message) }}</small> }
        </div>
        <div class="field">
          <label for="sf-type-tr">{{ i18n.t('col.requestTypeTr') }}</label>
          <input id="sf-type-tr" class="in" type="text" autocomplete="off" maxlength="60" [value]="requestTypeTr()" (input)="requestTypeTr.set(typed($event))"
                 [attr.aria-invalid]="checks.invalid('type-tr')" [attr.aria-describedby]="checks.describedBy('type-tr')" />
          @if (checks.shown()['type-tr']; as message) { <small class="err" id="sf-type-tr-err">{{ i18n.t(message) }}</small> }
        </div>
        <div class="field">
          <label for="sf-type-en">{{ i18n.t('col.requestTypeEn') }}</label>
          <input id="sf-type-en" class="in" type="text" autocomplete="off" maxlength="60" [value]="requestTypeEn()" (input)="requestTypeEn.set(typed($event))"
                 [attr.aria-invalid]="checks.invalid('type-en')" [attr.aria-describedby]="checks.describedBy('type-en')" />
          @if (checks.shown()['type-en']; as message) { <small class="err" id="sf-type-en-err">{{ i18n.t(message) }}</small> }
        </div>
        @if (!system()) {
          <div class="field">
            <label for="sf-code">{{ i18n.t('col.code') }}</label>
            <input id="sf-code" class="in" type="text" autocomplete="off" autocapitalize="none" spellcheck="false" maxlength="40" [value]="code()" (input)="code.set(typed($event))"
                   [attr.aria-invalid]="checks.invalid('code')" [attr.aria-describedby]="checks.describedBy('code')" />
            @if (checks.shown().code; as message) { <small class="err" id="sf-code-err">{{ i18n.t(message) }}</small> }
          </div>
        }
        <div class="field">
          <label for="sf-webhook">{{ i18n.t('systems.webhookUrl') }} <small class="hint">{{ i18n.t('systems.optional') }}</small></label>
          <input id="sf-webhook" class="in" type="url" autocomplete="off" autocapitalize="none" spellcheck="false" [value]="webhook()" (input)="webhook.set(typed($event))"
                 [attr.aria-invalid]="checks.invalid('webhook')" [attr.aria-describedby]="checks.describedBy('webhook')" />
          @if (checks.shown().webhook; as message) { <small class="err" id="sf-webhook-err">{{ i18n.t(message) }}</small> }
        </div>
      </div>
      @if (!system()) {
        <div class="field">
          <g-code-field [id]="adminCode.id" [(value)]="adminCode.value" [invalid]="adminCode.invalid(checks.invalid('admin-code'))" errorId="sf-admin-code-err" />
          @if (adminCode.problemText(); as message) { <small class="err" id="sf-admin-code-err" role="alert">{{ i18n.t(message) }}</small> }
          @else if (checks.shown()['admin-code']; as message) { <small class="err" id="sf-admin-code-err">{{ i18n.t(message) }}</small> }
        </div>
      }
      @if (checks.failure(); as message) { <p class="error" role="alert">{{ i18n.t(message) }}</p> }
      <div class="actions">
        <button type="submit" class="g-btn primary" [disabled]="store.busy()" [attr.aria-busy]="store.busy()">{{ i18n.t(system() ? 'common.save' : 'systems.addSubmit') }}</button>
        <button type="button" class="g-btn ghost" [disabled]="store.busy()" (click)="checks.leave()">{{ i18n.t('common.back') }}</button>
      </div>
    </form>`,
  styles: `:host { display: block; }`
})
export class SystemForm {
  protected readonly i18n = inject(I18n);
  protected readonly store = inject(SystemsStore);
  private readonly first = viewChild<ElementRef<HTMLInputElement>>('first');
  private readonly form = viewChild<ElementRef<HTMLFormElement>>('form');

  /** The system to change; none to connect a new one. */
  readonly system = input<AdminSystem | null>(null);
  /** A system was connected: it is in it, with the key and the webhook secret to hand over. */
  readonly added = output<AddedSystem>();
  /** The changes were saved. */
  readonly saved = output<void>();
  readonly closed = output<void>();

  /** What is wrong, from the first try on, and the rest of what the forms of the admin screens do with their checks. */
  protected readonly checks = new FormChecks<Field>({ prefix: 'sf', errors: () => this.errors(), form: () => this.form()?.nativeElement, busy: this.store.busy, closed: this.closed });

  protected readonly name = linkedSignal(() => this.system()?.name ?? '');
  protected readonly requestTypeTr = linkedSignal(() => this.system()?.requestTypeTr ?? '');
  protected readonly requestTypeEn = linkedSignal(() => this.system()?.requestTypeEn ?? '');
  protected readonly code = signal('');
  protected readonly webhook = linkedSignal(() => this.system()?.webhookUrl ?? '');
  /** A webhook address that the server turned down as a private one: it stays wrong until another is typed. */
  private readonly privateWebhook = signal<string | null>(null);
  /** The admin's one-time code, which connecting a system takes (the system's own code is {@link code}). */
  protected readonly adminCode = new AdminCode('sf-admin-code');

  protected readonly errors = computed(() => {
    const found: Partial<Record<Field, MessageKey>> = {};
    const name = this.name().trim();
    if (!name || name.length > TEXT_MAX) found.name = 'systems.errName';
    const tr = this.requestTypeTr().trim();
    const en = this.requestTypeEn().trim();
    // at least one is given; when both are empty the message is under the Turkish field only
    if (tr.length > TEXT_MAX || (!tr && !en)) found['type-tr'] = 'systems.errRequestType';
    if (en.length > TEXT_MAX) found['type-en'] = 'systems.errRequestType';
    if (!this.system()) {
      const code = this.code().trim();
      if (!CODE.test(code)) found.code = 'systems.errCode';
      else if (code === RESERVED) found.code = 'systems.errCodeReserved';
      else if (code === this.checks.taken()) found.code = 'refusal.CODE_TAKEN';
    }
    const webhook = this.webhook().trim();
    if (webhook && WITH_USER.test(webhook)) found.webhook = 'systems.errWebhookUser';
    else if (webhook && !WEBHOOK.test(webhook)) found.webhook = 'systems.errWebhook';
    else if (webhook && webhook === this.privateWebhook()) found.webhook = 'refusal.WEBHOOK_PRIVATE';
    if (!this.system() && !this.adminCode.complete()) found['admin-code'] = 'code.errLength';
    return found;
  });

  constructor() {
    afterNextRender(() => this.first()?.nativeElement.focus());
  }

  protected typed(event: Event): string {
    return (event.target as HTMLInputElement).value;
  }

  protected async submit(): Promise<void> {
    this.adminCode.begin();
    if (!this.checks.begin()) return;
    const connected = this.system();
    try {
      if (connected) {
        await this.store.change(connected.id, this.change());
        this.saved.emit();
      } else {
        const added = await this.store.add(this.newSystem(), this.adminCode.value());
        this.adminCode.used();
        this.added.emit(added);
      }
    } catch (e) {
      if (!connected && this.adminCode.failed(e)) return;
      const reason = reasonOf(e);
      if (reason === 'CODE_TAKEN') {
        this.checks.taken.set(this.code().trim());
        this.checks.focusFirstError();
      } else if (reason === 'WEBHOOK_PRIVATE') {
        this.privateWebhook.set(this.webhook().trim());
        this.checks.focusFirstError();
      } else {
        this.checks.failure.set(refusalText(e, 'systems.saveFailed'));
      }
    }
  }

  /** A blank webhook is sent as null: `Api` makes it so, as the server refuses an empty one. */
  private newSystem(): NewSystem {
    return { name: this.name().trim(), ...this.requestTypes(), code: this.code().trim(), webhookUrl: this.webhook().trim() };
  }

  private change(): SystemChange {
    return { name: this.name().trim(), ...this.requestTypes(), webhookUrl: this.webhook().trim() };
  }

  /** The request type in each language, null for one left empty. */
  private requestTypes(): { requestTypeTr: string | null; requestTypeEn: string | null } {
    return { requestTypeTr: this.requestTypeTr().trim() || null, requestTypeEn: this.requestTypeEn().trim() || null };
  }
}
