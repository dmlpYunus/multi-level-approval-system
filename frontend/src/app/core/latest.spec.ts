import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { afterEach, describe, expect, it } from 'vitest';

import { Latest } from './latest';

@Component({ template: '' })
class Host {
  readonly latest = new Latest();
}

describe('Latest', () => {
  afterEach(() => TestBed.resetTestingModule());

  it('discards an older load that answers after a newer one applied', () => {
    const latest = TestBed.runInInjectionContext(() => new Latest());
    const first = latest.begin();
    const second = latest.begin();

    expect(second.apply()).toBe(true);
    expect(first.apply()).toBe(false);
    expect(first.live()).toBe(false);
  });

  it('applies each load that answers in order, even when the next began before it answered', () => {
    const latest = TestBed.runInInjectionContext(() => new Latest());
    const first = latest.begin();
    const second = latest.begin();

    expect(first.apply()).toBe(true);
    expect(second.apply()).toBe(true);
  });

  it('applies nothing once its owner is destroyed', () => {
    const fixture = TestBed.createComponent(Host);
    const load = fixture.componentInstance.latest.begin();
    expect(load.live()).toBe(true);

    fixture.destroy();

    expect(load.live()).toBe(false);
    expect(fixture.componentInstance.latest.begin().apply()).toBe(false);
  });

  it('does not count a load as applied until it writes, so a later failure leaves an older answer to apply', () => {
    const latest = TestBed.runInInjectionContext(() => new Latest());
    const first = latest.begin();
    const second = latest.begin();

    expect(second.live()).toBe(true);

    expect(first.apply()).toBe(true);
  });
});
