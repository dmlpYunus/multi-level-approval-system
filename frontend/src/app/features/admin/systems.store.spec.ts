import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { RequestTypes } from '../../core/request-types';
import { SystemsStore } from './systems.store';

const SYSTEMS = '/api/admin/systems';
const FAILED = { status: 500, statusText: 'Internal Server Error' };

describe('SystemsStore', () => {
  let backend: HttpTestingController;
  let store: SystemsStore;
  let refresh: ReturnType<typeof vi.fn>;

  beforeEach(async () => {
    refresh = vi.fn(() => Promise.resolve());
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(), SystemsStore, { provide: RequestTypes, useValue: { refresh } }]
    });
    backend = TestBed.inject(HttpTestingController);
    store = TestBed.inject(SystemsStore);
    backend.expectOne(SYSTEMS).flush([]);
    await Promise.resolve();
  });

  afterEach(() => {
    backend.verify();
    TestBed.resetTestingModule();
  });

  it('reloads the request types after a system is added', async () => {
    const added = store.add({ name: 'Yeni', requestTypeTr: 'Yeni tür', requestTypeEn: null, webhookUrl: null } as never, '482913');
    backend.expectOne({ method: 'POST', url: SYSTEMS }).flush({ id: 's1' });
    await added;
    backend.expectOne(SYSTEMS).flush([]);

    expect(refresh).toHaveBeenCalledTimes(1);
  });

  it('reloads the request types after a system is changed', async () => {
    const changed = store.change('s1', { name: 'Yeni' } as never);
    backend.expectOne({ method: 'PUT', url: `${SYSTEMS}/s1` }).flush({ id: 's1' });
    await vi.waitFor(() => backend.expectOne(SYSTEMS).flush([]));
    await changed;

    expect(refresh).toHaveBeenCalledTimes(1);
  });

  it('does not reload them after an add or a change the server turns down', async () => {
    const added = store.add({ name: 'Yeni' } as never, '482913');
    backend.expectOne({ method: 'POST', url: SYSTEMS }).flush(null, FAILED);
    await expect(added).rejects.toBeTruthy();

    const changed = store.change('s1', { name: 'Yeni' } as never);
    backend.expectOne({ method: 'PUT', url: `${SYSTEMS}/s1` }).flush(null, FAILED);
    await expect(changed).rejects.toBeTruthy();

    expect(refresh).not.toHaveBeenCalled();
  });
});
