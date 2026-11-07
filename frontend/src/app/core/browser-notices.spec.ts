import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { Auth } from './auth/auth.service';
import { BrowserNotices } from './browser-notices';

/** What a browser's {@code Notification} does, as far as the app uses it. jsdom has none. */
class FakeNotification {
  static permission: NotificationPermission = 'default';
  static requestPermission = vi.fn<() => Promise<NotificationPermission>>();
  static made: FakeNotification[] = [];
  onclick: (() => void) | null = null;
  close = vi.fn();

  constructor(readonly title: string, readonly options: NotificationOptions) {
    FakeNotification.made.push(this);
  }
}

/** A browser that has {@code Notification}, but lets only a service worker make one, as Chrome on Android does. */
class WorkerOnlyNotification {
  static permission: NotificationPermission = 'default';
  static requestPermission = vi.fn<() => Promise<NotificationPermission>>();
  constructor() {
    throw new TypeError("Failed to construct 'Notification': Illegal constructor. Use ServiceWorkerRegistration.showNotification() instead.");
  }
}

describe('BrowserNotices', () => {
  let visibility: DocumentVisibilityState;
  const loggedIn = signal(true);

  beforeEach(() => {
    FakeNotification.permission = 'default';
    FakeNotification.made = [];
    FakeNotification.requestPermission.mockReset();
    WorkerOnlyNotification.requestPermission.mockReset();
    loggedIn.set(true);
    visibility = 'hidden';
    Object.defineProperty(document, 'visibilityState', { configurable: true, get: () => visibility });
    TestBed.configureTestingModule({ providers: [provideRouter([]), { provide: Auth, useValue: { loggedIn } }] });
  });

  afterEach(() => {
    TestBed.resetTestingModule();
    delete (document as { visibilityState?: unknown }).visibilityState;
    vi.unstubAllGlobals();
    vi.restoreAllMocks();
  });

  /**
   * The service, in a browser that has {@code Notification} and in which the person has answered {@code permission}. The
   * notification it makes at the start to learn whether a page can make one is left out of what the specs count.
   */
  function notices(permission: NotificationPermission = 'default'): BrowserNotices {
    FakeNotification.permission = permission;
    vi.stubGlobal('Notification', FakeNotification);
    const service = TestBed.inject(BrowserNotices);
    FakeNotification.made = [];
    return service;
  }

  describe('shows', () => {
    it('only when the tab is hidden and the permission granted', () => {
      const service = notices('granted');

      visibility = 'visible';
      service.show('Yeni talep: Alış emri', 'Son tarih 14:08', '/approvals/r1');
      expect(FakeNotification.made).toHaveLength(0);

      visibility = 'hidden';
      service.show('Yeni talep: Alış emri', 'Son tarih 14:08', '/approvals/r1');
      expect(FakeNotification.made).toHaveLength(1);
      expect(FakeNotification.made[0].title).toBe('Yeni talep: Alış emri');
      expect(FakeNotification.made[0].options.body).toBe('Son tarih 14:08');
    });

    it.each(['default', 'denied'] as const)('nothing while the permission is %s, even in a hidden tab', permission => {
      notices(permission).show('Yeni talep', 'Son tarih 14:08', '/approvals/r1');

      expect(FakeNotification.made).toHaveLength(0);
    });

    it('with the id of the request as its tag, so that one request is one notification', () => {
      notices('granted').show('Yeni talep', 'Son tarih 14:08', '/approvals/3f2a-b1');

      expect(FakeNotification.made[0].options.tag).toBe('3f2a-b1');
    });

    it('nothing while nobody is logged in: what was heard for one person is not shown once they have gone', () => {
      const service = notices('granted');
      loggedIn.set(false);

      service.show('Yeni talep: Alış emri', 'Son tarih 14:08', '/approvals/r1');

      expect(FakeNotification.made).toHaveLength(0);
    });

    it('nothing, and no error, where the browser cannot make one a page can (a phone allows it only through a service worker)', () => {
      const service = notices('granted');
      vi.stubGlobal('Notification', class { static permission = 'granted'; constructor() { throw new TypeError('Illegal constructor'); } });

      expect(() => service.show('Yeni talep', 'Son tarih 14:08', '/approvals/r1')).not.toThrow();
    });
  });

  describe('a click on the notification', () => {
    it('focuses the tab and opens the request', () => {
      const navigate = vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
      const focus = vi.spyOn(window, 'focus').mockImplementation(() => undefined);
      notices('granted').show('Yeni talep', 'Son tarih 14:08', '/approvals/r1');
      const made = FakeNotification.made[0];

      made.onclick!();

      expect(focus).toHaveBeenCalled();
      expect(navigate).toHaveBeenCalledWith('/approvals/r1');
      expect(made.close).toHaveBeenCalled();
    });
  });

  describe('asks', () => {
    it('only when told to: never when the service starts, nor when a notice is shown', () => {
      const service = notices('default');
      service.show('Yeni talep', 'Son tarih 14:08', '/approvals/r1');

      expect(FakeNotification.requestPermission).not.toHaveBeenCalled();
      expect(service.permission()).toBe('default');
    });

    it('once told to, and takes in the answer', async () => {
      FakeNotification.requestPermission.mockResolvedValue('granted');
      const service = notices('default');

      await service.ask();

      expect(FakeNotification.requestPermission).toHaveBeenCalledTimes(1);
      expect(service.permission()).toBe('granted');
      service.show('Yeni talep', 'Son tarih 14:08', '/approvals/r1');
      expect(FakeNotification.made).toHaveLength(1);
    });

    it('and leaves the question open when the person closes it without an answer', async () => {
      FakeNotification.requestPermission.mockResolvedValue('default');
      const service = notices('default');

      await service.ask();

      expect(service.permission()).toBe('default');
    });

    it('and leaves it as it was when the browser fails to ask', async () => {
      FakeNotification.requestPermission.mockRejectedValue(new Error('blocked'));
      const service = notices('default');

      await expect(service.ask()).resolves.toBeUndefined();

      expect(service.permission()).toBe('default');
    });
  });

  describe('in a browser without Notification', () => {
    it('is not available, counts as refused, and neither asks nor shows', async () => {
      const service = TestBed.inject(BrowserNotices);

      expect(service.available()).toBe(false);
      expect(service.permission()).toBe('denied');
      await service.ask();
      service.show('Yeni talep', 'Son tarih 14:08', '/approvals/r1');
      expect(service.permission()).toBe('denied');
    });

    it('is available when the browser has it', () => {
      expect(notices().available()).toBe(true);
    });
  });

  describe('where a page cannot make a notification (Chrome, Edge or Samsung Internet on Android)', () => {
    it('is not available, counts as refused, and neither asks nor shows: the bell would turn on notices that never come', async () => {
      vi.stubGlobal('Notification', WorkerOnlyNotification);
      const service = TestBed.inject(BrowserNotices);

      expect(service.available()).toBe(false);
      expect(service.permission()).toBe('denied');
      await service.ask();
      expect(WorkerOnlyNotification.requestPermission).not.toHaveBeenCalled();
      expect(() => service.show('Yeni talep', 'Son tarih 14:08', '/approvals/r1')).not.toThrow();
    });

    it('is learnt once, from one silent notification made while the person has not answered, which shows nothing and is closed', () => {
      FakeNotification.permission = 'default';
      vi.stubGlobal('Notification', FakeNotification);

      const service = TestBed.inject(BrowserNotices);
      service.available();
      service.available();

      expect(service.available()).toBe(true);
      expect(service.permission()).toBe('default');
      // a page makes one without the permission, and the browser shows nothing; it is closed all the same
      expect(FakeNotification.made).toHaveLength(1);
      expect(FakeNotification.made[0].title).toBe('');
      expect(FakeNotification.made[0].options.silent).toBe(true);
      expect(FakeNotification.made[0].close).toHaveBeenCalledTimes(1);
    });

    it.each(['granted', 'denied'] as const)('is not tried once the person has answered %s: with the permission, the try would be shown', permission => {
      FakeNotification.permission = permission;
      vi.stubGlobal('Notification', FakeNotification);

      const service = TestBed.inject(BrowserNotices);

      expect(service.available()).toBe(true);
      expect(service.permission()).toBe(permission);
      expect(FakeNotification.made).toHaveLength(0);
    });
  });
});
