import { Injectable, inject, signal } from '@angular/core';
import { Router } from '@angular/router';

import { Auth } from './auth/auth.service';

/**
 * Notifications of the browser, for an approver whose tab is open but out of sight. They work only while the tab is
 * open (there is no service worker), and the permission is asked for only when {@link ask} is called, from a button.
 */
@Injectable({ providedIn: 'root' })
export class BrowserNotices {
  private readonly router = inject(Router);
  private readonly auth = inject(Auth);

  /** Whether a page can make a notification here, learnt once, when the service starts. */
  private readonly makeable = BrowserNotices.pageCanMakeOne();

  /**
   * What the person has answered the browser: {@code default} while they have not. A browser where a page cannot show
   * notifications counts as one that refused.
   */
  readonly permission = signal<NotificationPermission>(this.available() ? Notification.permission : 'denied');

  /**
   * Whether a page can show notifications in this browser. Some have {@code Notification} and ask for the permission,
   * but let only a service worker make one, as Chrome, Edge and Samsung Internet on Android do: there, none would come.
   */
  available(): boolean {
    return this.makeable;
  }

  /** Asks the browser for the permission, which shows the person its own question, and takes in the answer. */
  async ask(): Promise<void> {
    if (!this.available()) return;
    try {
      this.permission.set(await Notification.requestPermission());
    } catch {
      // the browser could not ask: the question stays open
    }
  }

  /**
   * Shows a notification, but only to a tab that is hidden, only with the permission, and only while someone is logged
   * in: what was heard for one person is never shown once they have gone. Clicking it brings the tab forward and opens
   * {@code path}, which ends in the id of a request; that id is the tag, so that a request is one notification however
   * often it is shown.
   */
  show(title: string, body: string, path: string): void {
    if (!this.available() || this.permission() !== 'granted' || document.visibilityState !== 'hidden' || !this.auth.loggedIn()) return;
    try {
      const notice = new Notification(title, { body, tag: path.slice(path.lastIndexOf('/') + 1) });
      notice.onclick = () => {
        window.focus();
        notice.close();
        void this.router.navigateByUrl(path);
      };
    } catch {
      // a browser whose permission was given in its settings may still let only a service worker make one
    }
  }

  /**
   * Whether a page can make a notification. While the person has not answered, one silent notification is made and
   * closed: a browser that lets a page make one shows nothing without the permission, and one that does not throws. Once
   * they have answered, it is not tried, as with the permission it would be shown.
   */
  private static pageCanMakeOne(): boolean {
    if (typeof Notification === 'undefined') return false;
    if (Notification.permission !== 'default') return true;
    let probe: Notification;
    try {
      probe = new Notification('', { silent: true });
    } catch {
      return false;
    }
    try {
      probe.close();
    } catch {
      // made, and so a page can: there is nothing on screen to close
    }
    return true;
  }
}
