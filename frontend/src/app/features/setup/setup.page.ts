import { ChangeDetectionStrategy, Component, effect, inject, untracked } from '@angular/core';
import { Router } from '@angular/router';

import { Role } from '../../api/models';
import { Auth, homeOf } from '../../core/auth/auth.service';
import { CodeStep } from './code-step';
import { PasswordStep } from './password-step';

/**
 * A person's first login, in the cover of every other screen but without its navigation, which the shell leaves out while
 * a step is left: no other screen opens before the steps are taken. The step to show is the one that {@link Auth} says is
 * next, so the page goes on where a reload left it, and a step that is answered has only to hand the answer to Auth: every
 * answer of the first login is a login's. Once none is left, the person goes where their role goes. Nothing here opens the
 * live stream: the shell does, and its stream waits for the token of the roles.
 */
@Component({
  selector: 'g-setup-page',
  imports: [PasswordStep, CodeStep],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @switch (auth.setup()) {
      @case ('PASSWORD') { <g-password-step /> }
      @case ('CODE') { <g-code-step /> }
    }`,
  styles: `
    :host { display: block; width: 100%; max-width: 760px; margin-inline: auto; }
    @media (max-width: 720px) { :host { padding: 16px; } }
  `
})
export class SetupPage {
  protected readonly auth = inject(Auth);
  private readonly router = inject(Router);

  constructor() {
    effect(() => {
      const user = this.auth.user();
      if (user && !this.auth.setup()) untracked(() => void this.router.navigateByUrl(homeOf(user.role as Role)));
    });
  }
}
