import { describe, expect, it } from 'vitest';

import { homeOf } from './auth.service';

describe('homeOf', () => {
  it('sends each role to its own page', () => {
    expect(homeOf('TRADER')).toBe('/orders');
    expect(homeOf('REQUESTER')).toBe('/my-requests');
    expect(homeOf('APPROVER')).toBe('/approvals');
    expect(homeOf('ADMIN')).toBe('/admin');
  });
});
