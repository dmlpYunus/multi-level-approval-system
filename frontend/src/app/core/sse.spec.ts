import { describe, expect, it } from 'vitest';

import { SseParser } from './sse';

describe('SseParser', () => {
  it('reads named events and drops comments', () => {
    const parser = new SseParser();

    expect(parser.push(':open\n\nevent:request\ndata:{"requestId":"r1","change":"SUBMITTED"}\n\n')).toEqual([
      { event: 'request', data: '{"requestId":"r1","change":"SUBMITTED"}' }
    ]);
  });

  it('keeps a half-arrived event until the rest comes', () => {
    const parser = new SseParser();

    expect(parser.push('event: order\ndata: {"orderId"')).toEqual([]);
    expect(parser.push(':"o1"}\n')).toEqual([]);
    expect(parser.push('\nevent:order\n')).toEqual([{ event: 'order', data: '{"orderId":"o1"}' }]);
  });

  it('accepts CRLF line ends and joins multi-line data', () => {
    const parser = new SseParser();

    expect(parser.push('data: first\r\ndata: second\r\n\r\n')).toEqual([{ event: 'message', data: 'first\nsecond' }]);
  });
});
