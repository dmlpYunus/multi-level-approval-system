import { Injectable, inject, signal } from '@angular/core';
import { Router } from '@angular/router';

/**
 * Notifications of the browser, for an approver whose tab is open but out of sight. They work only while the tab is
 * open (there is no service worker), and the permission is asked for only when {@link ask} is called, from a button.
 */
@Injectable({ providedIn: 'root' })
export class BrowserNotices {
  private readonly router = inject(Router);

  /**
   * What the person has answered the browser: {@code default} while they have not. A browser that cannot show
   * notifications counts as one that refused.
   */
  readonly permission = signal<NotificationPermission>(this.available() ? Notification.permission : 'denied');

  /** Whether this browser has notifications at all. */
  available(): boolean {
    return typeof Notification !== 'undefined';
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
   * Shows a notification, but only to a tab that is hidden and only with the permission. Clicking it brings the tab
   * forward and opens {@code path}, which ends in the id of a request; that id is the tag, so that a request is one
   * notification however often it is shown.
   */
  show(title: string, body: string, path: string): void {
    if (!this.available() || this.permission() !== 'granted' || document.visibilityState !== 'hidden') return;
    try {
      const notice = new Notification(title, { body, tag: path.slice(path.lastIndexOf('/') + 1) });
      notice.onclick = () => {
        window.focus();
        notice.close();
        void this.router.navigateByUrl(path);
      };
    } catch {
      // some browsers (a phone's) let only a service worker make one
    }
  }
}
