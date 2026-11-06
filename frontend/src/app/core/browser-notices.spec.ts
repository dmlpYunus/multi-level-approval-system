import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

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

describe('BrowserNotices', () => {
  let visibility: DocumentVisibilityState;

  beforeEach(() => {
    FakeNotification.permission = 'default';
    FakeNotification.made = [];
    FakeNotification.requestPermission.mockReset();
    visibility = 'hidden';
    Object.defineProperty(document, 'visibilityState', { configurable: true, get: () => visibility });
    TestBed.configureTestingModule({ providers: [provideRouter([])] });
  });

  afterEach(() => {
    TestBed.resetTestingModule();
    delete (document as { visibilityState?: unknown }).visibilityState;
    vi.unstubAllGlobals();
    vi.restoreAllMocks();
  });

  /** The service, in a browser that has {@code Notification} and in which the person has answered {@code permission}. */
  function notices(permission: NotificationPermission = 'default'): BrowserNotices {
    FakeNotification.permission = permission;
    vi.stubGlobal('Notification', FakeNotification);
    return TestBed.inject(BrowserNotices);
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
});
