import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { firstValueFrom, take, toArray } from 'rxjs';
import { afterEach, describe, expect, it, vi } from 'vitest';

import { Auth } from './auth/auth.service';
import { Live } from './live.service';

/** A response whose stream stays open after {@code text}, like the server's. */
function stream(text: string): Response {
  const body = new ReadableStream<Uint8Array>({ start: controller => controller.enqueue(new TextEncoder().encode(text)) });
  return new Response(body, { status: 200, headers: { 'Content-Type': 'text/event-stream' } });
}

describe('Live', () => {
  const logout = vi.fn();

  function live(response: Response): Live {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(response));
    TestBed.configureTestingModule({ providers: [{ provide: Auth, useValue: { token: signal('t0k3n'), logout } }] });
    return TestBed.inject(Live);
  }

  afterEach(() => {
    TestBed.inject(Live).stop();
    TestBed.resetTestingModule();
    vi.unstubAllGlobals();
    vi.useRealTimers();
    logout.mockReset();
  });

  it('sends the token and passes on what changed', async () => {
    const service = live(stream(':open\n\nevent:request\ndata:{"requestId":"r1","change":"DECIDED"}\n\nevent:order\ndata:{"orderId":"o1"}\n\n'));
    const received = firstValueFrom(service.changes.pipe(take(3), toArray()));

    service.start();

    expect(await received).toEqual([
      { kind: 'resync' },
      { kind: 'request', requestId: 'r1', change: 'DECIDED' },
      { kind: 'order', orderId: 'o1' }
    ]);
    expect(service.connected()).toBe(true);
    expect(fetch).toHaveBeenCalledWith('/api/live', expect.objectContaining({
      headers: expect.objectContaining({ Authorization: 'Bearer t0k3n' })
    }));
  });

  it('tells a requester that one of their requests opened or closed', async () => {
    const service = live(stream(':open\n\nevent:mine\ndata:{}\n\n'));
    const received = firstValueFrom(service.changes.pipe(take(2), toArray()));

    service.start();

    expect(await received).toEqual([{ kind: 'resync' }, { kind: 'mine' }]);
  });

  it('opens the stream again when it falls silent without closing', async () => {
    vi.useFakeTimers();
    const service = live(stream(':open\n\n'));
    vi.mocked(fetch).mockImplementation(() => Promise.resolve(stream(':open\n\n')));
    service.start();
    await vi.waitFor(() => expect(service.connected()).toBe(true));

    // a half-open connection: no keep-alive for longer than the server's interval
    await vi.advanceTimersByTimeAsync(45_000);
    expect(service.connected()).toBe(false);

    await vi.advanceTimersByTimeAsync(1_000);
    expect(fetch).toHaveBeenCalledTimes(2);
    await vi.waitFor(() => expect(service.connected()).toBe(true));
  });

  it('ends the session when the token is no longer accepted', async () => {
    const service = live(new Response(null, { status: 401 }));

    service.start();

    await vi.waitFor(() => expect(logout).toHaveBeenCalledWith('expired'));
    expect(service.connected()).toBe(false);
  });
});
