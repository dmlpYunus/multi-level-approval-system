import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { DemoCode } from './demo-code';

const ENDPOINT = '/api/auth/code/demo';
/** When a step ends, {@code seconds} from the (faked) present. */
const endsIn = (seconds: number) => new Date(Date.now() + seconds * 1000).toISOString();
const advance = (milliseconds: number) => vi.advanceTimersByTimeAsync(milliseconds);

describe('DemoCode', () => {
  let backend: HttpTestingController;
  let demo: DemoCode;

  beforeEach(() => {
    vi.useFakeTimers();
    vi.setSystemTime(Date.parse('2026-11-05T09:00:07Z'));
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    backend = TestBed.inject(HttpTestingController);
    demo = TestBed.inject(DemoCode);
  });

  afterEach(() => {
    TestBed.resetTestingModule();
    vi.useRealTimers();
  });

  /** The server answers the question that is open. */
  const answer = (code: string | null, validUntil: string) => backend.expectOne(ENDPOINT).flush({ code, validUntil });

  it('has no code before the server has answered', () => {
    demo.watch();

    expect(demo.code()).toBeNull();
    backend.expectOne(ENDPOINT);
  });

  it('shows the code as two groups of three', () => {
    demo.watch();
    answer('482913', endsIn(23));

    expect(demo.code()).toBe('482 913');
  });

  it('asks again when the step ends', async () => {
    demo.watch();
    answer('482913', endsIn(23));

    await advance(22_999);
    backend.expectNone(ENDPOINT);
    await advance(1);
    answer('135790', endsIn(30));

    expect(demo.code()).toBe('135 790');
  });

  it('asks at least every 30 seconds, whatever the server says of the step', async () => {
    demo.watch();
    answer('482913', endsIn(300));

    await advance(29_999);
    backend.expectNone(ENDPOINT);
    await advance(1);
    backend.expectOne(ENDPOINT);
  });

  it('does not ask over and over about a step that is over here but not yet at the server', async () => {
    demo.watch();
    answer('482913', endsIn(-5));

    await advance(999);
    backend.expectNone(ENDPOINT);
    await advance(1);
    answer('482913', endsIn(-4));
    await advance(999);
    backend.expectNone(ENDPOINT);
  });

  it('shows no code while the server has none to give, and asks again when the step ends', async () => {
    demo.watch();
    answer('482913', endsIn(23));
    await advance(23_000);

    answer(null, endsIn(30));
    expect(demo.code()).toBeNull();

    await advance(30_000);
    answer('135790', endsIn(30));
    expect(demo.code()).toBe('135 790');
  });

  it('shows no code, and asks again within 30 seconds, when the server cannot be asked', async () => {
    demo.watch();
    answer('482913', endsIn(23));
    await advance(23_000);

    backend.expectOne(ENDPOINT).flush(null, { status: 500, statusText: 'Internal Server Error' });
    expect(demo.code()).toBeNull();

    await advance(30_000);
    answer('135790', endsIn(30));
    expect(demo.code()).toBe('135 790');
  });

  it('keeps asking when the server cannot be reached at all', async () => {
    demo.watch();
    backend.expectOne(ENDPOINT).error(new ProgressEvent('error'));
    expect(demo.code()).toBeNull();

    await advance(30_000);
    answer('135790', endsIn(30));
    expect(demo.code()).toBe('135 790');
  });

  it('does not ask again when the server has no code for the caller, until someone asks', async () => {
    demo.watch();
    backend.expectOne(ENDPOINT).flush(null, { status: 404, statusText: 'Not Found' });
    expect(demo.code()).toBeNull();

    await advance(120_000);
    backend.expectNone(ENDPOINT);

    demo.refresh();
    answer('482913', endsIn(23));
    expect(demo.code()).toBe('482 913');
  });

  describe('waiting for the next code, and having none to wait for', () => {
    it('is not waiting before the server has answered', () => {
      demo.watch();

      expect(demo.waiting()).toBe(false);
      backend.expectOne(ENDPOINT);
    });

    it('is not waiting while a code is shown', () => {
      demo.watch();
      answer('482913', endsIn(23));

      expect(demo.waiting()).toBe(false);
    });

    it('is waiting, with no code, while the server has none to give until the step turns, and is not once it has', async () => {
      demo.watch();
      answer('482913', endsIn(23));
      await advance(23_000);

      answer(null, endsIn(30));
      expect(demo.code()).toBeNull();
      expect(demo.waiting()).toBe(true);

      await advance(30_000);
      answer('135790', endsIn(30));
      expect(demo.code()).toBe('135 790');
      expect(demo.waiting()).toBe(false);
    });

    it('is not waiting where the server has no code for the caller at all', () => {
      demo.watch();
      answer(null, endsIn(23));
      expect(demo.waiting()).toBe(true);

      demo.refresh();
      backend.expectOne(ENDPOINT).flush(null, { status: 404, statusText: 'Not Found' });

      expect(demo.code()).toBeNull();
      expect(demo.waiting()).toBe(false);
    });

    it('is not waiting where the server cannot be asked, or reached', async () => {
      demo.watch();
      answer(null, endsIn(5));
      await advance(5_000);

      backend.expectOne(ENDPOINT).flush(null, { status: 500, statusText: 'Internal Server Error' });
      expect(demo.code()).toBeNull();
      expect(demo.waiting()).toBe(false);

      await advance(30_000);
      answer(null, endsIn(5));
      expect(demo.waiting()).toBe(true);
      await advance(5_000);

      backend.expectOne(ENDPOINT).error(new ProgressEvent('error'));
      expect(demo.waiting()).toBe(false);
    });

    it('is not waiting any more when nobody watches', () => {
      const stop = demo.watch();
      answer(null, endsIn(23));
      expect(demo.waiting()).toBe(true);

      stop();

      expect(demo.waiting()).toBe(false);
    });
  });

  it('asks again for someone who starts to watch after the server had no code, though others still watch', () => {
    demo.watch();
    backend.expectOne(ENDPOINT).flush(null, { status: 404, statusText: 'Not Found' });

    demo.watch();
    answer('482913', endsIn(23));

    expect(demo.code()).toBe('482 913');
  });

  it('asks again from the start after everyone stopped, whatever the server last said', async () => {
    const stop = demo.watch();
    backend.expectOne(ENDPOINT).flush(null, { status: 404, statusText: 'Not Found' });
    stop();

    demo.watch();
    answer('482913', endsIn(23));

    expect(demo.code()).toBe('482 913');
  });

  it('asks again at once when asked to, as when the code shown was used, and drops the older question', () => {
    demo.watch();
    const older = backend.expectOne(ENDPOINT);

    demo.refresh();
    answer('135790', endsIn(23));

    expect(older.cancelled).toBe(true);
    expect(demo.code()).toBe('135 790');
  });

  it('asks nothing when asked to refresh while nobody watches', () => {
    demo.refresh();

    backend.expectNone(ENDPOINT);
  });

  it('stops asking, and forgets the code, when nobody watches any more', async () => {
    const stop = demo.watch();
    answer('482913', endsIn(23));

    stop();

    expect(demo.code()).toBeNull();
    await advance(120_000);
    backend.expectNone(ENDPOINT);
  });

  it('drops a question that is not answered yet when nobody watches any more', () => {
    const stop = demo.watch();
    const asked = backend.expectOne(ENDPOINT);

    stop();

    expect(asked.cancelled).toBe(true);
  });

  it('asks once for everyone who watches, and goes on until the last one stops', async () => {
    const stopFirst = demo.watch();
    const stopSecond = demo.watch();
    answer('482913', endsIn(23));

    stopFirst();
    stopFirst();
    await advance(23_000);
    answer('135790', endsIn(30));
    expect(demo.code()).toBe('135 790');

    stopSecond();
    await advance(60_000);
    backend.expectNone(ENDPOINT);
  });

  it('asks afresh when someone watches again after everyone stopped', () => {
    demo.watch()();
    expect(backend.expectOne(ENDPOINT).cancelled).toBe(true);

    demo.watch();
    answer('482913', endsIn(23));

    expect(demo.code()).toBe('482 913');
  });
});
