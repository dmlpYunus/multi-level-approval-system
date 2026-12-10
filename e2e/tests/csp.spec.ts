import { announcement, bearer, DEMO_KEYS, DESKS, expect, logIn, openMailbox, openPhone, openDesk, pickRequest, test } from './support';
import type { Page } from '@playwright/test';

// nginx serves the app with a content security policy. A policy that the app itself breaks shows only as a message in the
// browser's console (a blocked script or style, and the screen half drawn), so these tests walk the screens and fail on
// any such message or violation event.

/** Collects what the browser says about the policy on this page: console messages that name it, and violation events. */
function watchPolicy(page: Page): string[] {
  const found: string[] = [];
  page.on('console', message => {
    if (message.text().includes('Content Security Policy')) found.push(message.text());
  });
  page.on('pageerror', error => {
    if (error.message.includes('Content Security Policy')) found.push(error.message);
  });
  void page.addInitScript(() => {
    document.addEventListener('securitypolicyviolation', event =>
      console.error(`Content Security Policy violation: ${event.violatedDirective} ${event.blockedURI}`));
  });
  return found;
}

test('the login page and the demo mailbox and phone break no part of the content security policy', async ({ page }) => {
  const found = watchPolicy(page);
  await logIn(page, 'approver');
  await (await openMailbox(page)).getByRole('button', { name: /close/i }).first().click();
  await openPhone(page);
  await page.goto('/login');
  await expect(page.getByRole('tab', { name: 'Users', exact: true })).toBeVisible();
  expect(found).toEqual([]);
});

for (const [role, path] of DESKS) {
  test(`${path} of the ${role} breaks no part of the content security policy`, async ({ page }) => {
    const found = watchPolicy(page);
    await openDesk(page, role, path);
    expect(found).toEqual([]);
  });
}

test('an approver opening a request and its code step breaks no part of the content security policy', async ({ approver, request }) => {
  const found = watchPolicy(approver);
  const sent = await announcement(request, 4);
  try {
    await approver.reload();
    const row = approver.getByRole('region', { name: 'Requests awaiting approval' }).locator('tbody tr').filter({ hasText: sent.title });
    await pickRequest(row.getByRole('button', { name: sent.title }));
    const panel = approver.locator('g-decision-panel');
    await panel.getByRole('button', { name: 'Approve', exact: true }).click();
    await expect(panel.getByLabel('One-time code')).toBeVisible();
    expect(found).toEqual([]);
  } finally {
    await sent.cancel();
  }
});

test('the page carries the policy, and nginx names no version', async ({ request }) => {
  const page = await request.get('/login');
  const policy = page.headers()['content-security-policy'] ?? '';
  expect(policy).toContain("script-src 'self'");
  expect(policy).not.toMatch(/script-src[^;]*unsafe-inline/);
  expect(policy).toContain("frame-ancestors 'none'");
  expect(page.headers()['x-content-type-options']).toBe('nosniff');
  expect(page.headers()['permissions-policy']).toContain('camera=()');
  expect(page.headers()['server'] ?? '').not.toMatch(/\d/);
});

test('a bundle file is kept for a year, and one that is not there is not kept at all', async ({ request }) => {
  const script = (await (await request.get('/login')).text()).match(/<script src="([^"]+\.js)"/)?.[1];
  expect(script).toBeTruthy();
  expect((await request.get(`/${script}`)).headers()['cache-control']).toContain('immutable');

  const missing = await request.get('/chunk-NOTTHERE.js');
  expect(missing.status()).toBe(404);
  expect(missing.headers()['cache-control'] ?? '').not.toContain('immutable');
  // the security headers go with an error page too
  expect(missing.headers()['x-content-type-options']).toBe('nosniff');
});

test('an API path that ends like a file is answered by the backend, not by nginx', async ({ request }) => {
  for (const headers of [await bearer(request, 'approver5'), { Authorization: `Bearer ${DEMO_KEYS.priceChange}` }]) {
    const answer = await request.get('/api/requests/abc.css', { headers });
    expect(answer.headers()['content-type'] ?? '').toContain('json');
    expect(await answer.text()).not.toContain('<html');
    expect(answer.headers()['server'] ?? '').not.toMatch(/\d/);
  }
});
