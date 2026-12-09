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

    expect(second()).toBe(true);
    expect(first()).toBe(false);
  });

  it('applies each load that answers in order, even when the next began before it answered', () => {
    const latest = TestBed.runInInjectionContext(() => new Latest());
    const first = latest.begin();
    const second = latest.begin();

    expect(first()).toBe(true);
    expect(second()).toBe(true);
  });

  it('applies nothing once its owner is destroyed', () => {
    const fixture = TestBed.createComponent(Host);
    const load = fixture.componentInstance.latest.begin();
    expect(load()).toBe(true);

    fixture.destroy();

    expect(load()).toBe(false);
    expect(fixture.componentInstance.latest.begin()()).toBe(false);
  });
});
