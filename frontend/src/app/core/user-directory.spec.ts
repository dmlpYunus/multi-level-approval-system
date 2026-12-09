import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { UserSummary } from '../api/models';
import { Api } from './api.service';
import { UserDirectory } from './user-directory';

const person = (id: string, displayName: string): UserSummary =>
  ({ id, displayName, username: id, role: 'APPROVER', approvalLevel: 1 }) as UserSummary;

describe('UserDirectory', () => {
  let backend: HttpTestingController;
  let clock: number;
  let directory: UserDirectory;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    backend = TestBed.inject(HttpTestingController);
    clock = 1_000_000;
    directory = new UserDirectory(TestBed.inject(Api), () => clock);
  });

  afterEach(() => TestBed.resetTestingModule());

  const settle = () => new Promise(resolve => setTimeout(resolve));

  async function answer(users: UserSummary[]): Promise<void> {
    await settle();
    backend.expectOne('/api/users').flush(users);
    await settle();
  }

  it('fetches the list at the first lookup and not again for ids it has', async () => {
    const first = directory.know(['a']);
    await answer([person('a', 'Ayşe')]);
    await first;
    await directory.know(['a', null, undefined]);

    backend.expectNone('/api/users');
    expect(directory.users()['a']?.displayName).toBe('Ayşe');
  });

  it('fetches again for an unknown id, then shows the name', async () => {
    const first = directory.know(['a']);
    await answer([person('a', 'Ayşe')]);
    await first;

    const second = directory.know(['a', 'b']);
    await answer([person('a', 'Ayşe'), person('b', 'Burak')]);
    await second;

    expect(directory.users()['b']?.displayName).toBe('Burak');
  });

  it('asks for an id that is still unknown at most once a minute', async () => {
    const first = directory.know(['x']);
    await answer([]);
    await first;

    await directory.know(['x']);
    backend.expectNone('/api/users');

    clock += 61_000;
    const later = directory.know(['x']);
    await answer([person('x', 'Xenia')]);
    await later;
    expect(directory.users()['x']?.displayName).toBe('Xenia');
  });

  it('has one fetch in flight however many lookups meet unknown ids', async () => {
    const lookups = Promise.all([directory.know(['a']), directory.know(['b']), directory.know(['c'])]);
    await answer([person('a', 'Ayşe')]);
    await lookups;

    backend.expectNone('/api/users');
  });

  it('keeps the list when a later fetch fails, and fails the first', async () => {
    const first = directory.know(['a']);
    await settle();
    backend.expectOne('/api/users').flush(null, { status: 500, statusText: 'x' });
    await expect(first).rejects.toBeTruthy();

    const second = directory.know(['a']);
    await answer([person('a', 'Ayşe')]);
    await second;
    clock += 61_000;
    const third = directory.know(['zz']);
    await settle();
    backend.expectOne('/api/users').flush(null, { status: 500, statusText: 'x' });
    await third;

    expect(directory.users()['a']?.displayName).toBe('Ayşe');
  });
});
