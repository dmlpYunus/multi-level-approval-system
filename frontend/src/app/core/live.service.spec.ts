import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { firstValueFrom, take, toArray } from 'rxjs';
import { afterEach, describe, expect, it, vi } from 'vitest';

import { SetupStep } from '../api/models';
import { Auth } from './auth/auth.service';
import { Live, pause } from './live.service';

/** A response whose stream stays open after {@code text}, like the server's. */
function stream(text: string): Response {
  const body = new ReadableStream<Uint8Array>({ start: controller => controller.enqueue(new TextEncoder().encode(text)) });
  return new Response(body, { status: 200, headers: { 'Content-Type': 'text/event-stream' } });
}

describe('Live', () => {
  const logout = vi.fn();
  const token = signal<string | null>('t0k3n');
  const setup = signal<SetupStep | null>(null);

  function live(response: Response): Live {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(response));
    TestBed.configureTestingModule({ providers: [{ provide: Auth, useValue: { token, setup, logout } }] });
    return TestBed.inject(Live);
  }

  afterEach(() => {
    TestBed.inject(Live).stop();
    TestBed.resetTestingModule();
    vi.unstubAllGlobals();
    vi.useRealTimers();
    logout.mockReset();
    token.set('t0k3n');
    setup.set(null);
  });

  it('leaves no abort listener behind however often it pauses and resumes', async () => {
    vi.useFakeTimers();
    const controller = new AbortController();
    const add = vi.spyOn(controller.signal, 'addEventListener');
    const remove = vi.spyOn(controller.signal, 'removeEventListener');

    for (let i = 0; i < 50; i++) {
      const waiting = pause(1_000, controller.signal);
      await vi.advanceTimersByTimeAsync(1_000);
      await waiting;
    }

    expect(add).toHaveBeenCalledTimes(50);
    expect(remove).toHaveBeenCalledTimes(50);
    const waiting = pause(1_000, controller.signal);
    controller.abort();
    await waiting;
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

  it('tells an admin that users, systems or level rules changed, and every screen that request type names may have', async () => {
    const service = live(stream(':open\n\nevent:users\ndata:{}\n\nevent:systems\ndata:{}\n\nevent:types\ndata:{}\n\nevent:policies\ndata:{}\n\n'));
    const received = firstValueFrom(service.changes.pipe(take(5), toArray()));

    service.start();

    expect(await received).toEqual([{ kind: 'resync' }, { kind: 'users' }, { kind: 'systems' }, { kind: 'types' }, { kind: 'policies' }]);
  });

  it('tells an admin of an alert on a request, and a person that their test mailbox or phone changed', async () => {
    const service = live(stream(':open\n\nevent:alert\ndata:{"requestId":"r1","alert":"BYPASS"}\n\nevent:inbox\ndata:{}\n\n'));
    const received = firstValueFrom(service.changes.pipe(take(3), toArray()));

    service.start();

    expect(await received).toEqual([
      { kind: 'resync' },
      { kind: 'alert', requestId: 'r1', alert: 'BYPASS' },
      { kind: 'inbox' }
    ]);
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

  it('stays closed while a step of the first login is left, and opens once the last is taken', async () => {
    vi.useFakeTimers();
    setup.set('PASSWORD');
    const service = live(stream(':open\n\n'));

    service.start();
    // the token of a first login is refused the stream (403), so none is asked for
    await vi.advanceTimersByTimeAsync(10_000);
    expect(fetch).not.toHaveBeenCalled();
    expect(service.connected()).toBe(false);

    // the last step is taken: the person has their roles, and the stream opens
    setup.set(null);
    await vi.advanceTimersByTimeAsync(1_000);
    expect(fetch).toHaveBeenCalledTimes(1);
    await vi.waitFor(() => expect(service.connected()).toBe(true));
  });

  it('opens with the token of the person once the last step is taken, and never with the one of a step: each answer of the first login brings a new one', async () => {
    vi.useFakeTimers();
    token.set('token-of-the-password-step');
    setup.set('PASSWORD');
    const service = live(stream(':open\n\n'));
    service.start();
    await vi.advanceTimersByTimeAsync(2_000);

    // the password step answered, with the token of the phone step; the code is confirmed, and the answer has the roles
    token.set('token-of-the-code-step');
    setup.set('CODE');
    await vi.advanceTimersByTimeAsync(2_000);
    expect(fetch).not.toHaveBeenCalled();
    token.set('token-with-the-roles');
    setup.set(null);
    await vi.advanceTimersByTimeAsync(1_000);

    expect(fetch).toHaveBeenCalledTimes(1);
    expect(fetch).toHaveBeenCalledWith('/api/live', expect.objectContaining({
      headers: expect.objectContaining({ Authorization: 'Bearer token-with-the-roles' })
    }));
  });

  it('ends the session when the token is no longer accepted', async () => {
    const service = live(new Response(null, { status: 401 }));

    service.start();

    await vi.waitFor(() => expect(logout).toHaveBeenCalledWith('expired'));
    expect(service.connected()).toBe(false);
  });

  it('ends the session when the stream is ended by the server and the token is refused at the reconnect, as after an admin closed the account', async () => {
    vi.useFakeTimers();
    const ended = new ReadableStream<Uint8Array>({ start: controller => { controller.enqueue(new TextEncoder().encode(':open\n\n')); controller.close(); } });
    const service = live(new Response(null, { status: 401 }));
    vi.mocked(fetch).mockResolvedValueOnce(new Response(ended, { status: 200, headers: { 'Content-Type': 'text/event-stream' } }))
      .mockResolvedValue(new Response(null, { status: 401 }));

    service.start();
    await vi.advanceTimersByTimeAsync(0);
    expect(fetch).toHaveBeenCalledTimes(1);
    expect(logout).not.toHaveBeenCalled();

    // the first retry, a second later: the token is refused
    await vi.advanceTimersByTimeAsync(1_000);

    expect(fetch).toHaveBeenCalledTimes(2);
    expect(logout).toHaveBeenCalledWith('expired');
    expect(service.connected()).toBe(false);
  });

  it('ends no session on a 401 that answered a token the person no longer has, as when they signed out meanwhile', async () => {
    let answer!: (response: Response) => void;
    const service = live(new Response(null, { status: 401 }));
    vi.mocked(fetch).mockImplementation(() => new Promise<Response>(resolve => (answer = resolve)));
    service.start();
    await vi.waitFor(() => expect(fetch).toHaveBeenCalledTimes(1));

    // the person signed out while the stream was asked for, with the token that their own reset ended
    token.set(null);
    answer(new Response(null, { status: 401 }));
    await new Promise(resolve => setTimeout(resolve, 10));

    expect(logout).not.toHaveBeenCalled();
    expect(fetch).toHaveBeenCalledTimes(1);
    expect(service.connected()).toBe(false);
  });
});
