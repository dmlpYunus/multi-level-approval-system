import AxeBuilder from '@axe-core/playwright';
import type { Page } from '@playwright/test';

import { DESKS, expect, logIn, openDesk, pendingOrder, test } from './support';

/** WCAG 2.2 level A and AA rules that axe can check, one line per failing rule. */
async function violations(page: Page): Promise<string[]> {
  const result = await new AxeBuilder({ page }).withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa', 'wcag22aa']).analyze();
  return result.violations.map(v => `${v.id} (${v.impact}): ${v.nodes.map(n => n.target.join(' ')).join(', ')}`);
}

test('the login page meets WCAG 2.2 AA', async ({ page }) => {
  await page.goto('/login');
  expect(await violations(page)).toEqual([]);
});

for (const [role, path] of DESKS) {
  test(`${path} meets WCAG 2.2 AA`, async ({ page }) => {
    await openDesk(page, role, path);
    expect(await violations(page)).toEqual([]);
  });
}

test('a request open at the approver meets WCAG 2.2 AA', async ({ page, request }) => {
  const order = await pendingOrder(request);
  try {
    await logIn(page, 'approver');
    await page.goto(`/approvals/${order.approvalRequestId}`);
    await expect(page.locator('g-decision-panel')).toBeVisible();
    expect(await violations(page)).toEqual([]);
  } finally {
    await order.cancel();
  }
});

test('a request open at the admin meets WCAG 2.2 AA', async ({ page, request }) => {
  const order = await pendingOrder(request);
  try {
    await logIn(page, 'admin');
    await page.getByRole('region', { name: 'Pending requests' }).locator('tbody tr').filter({ hasText: order.amount })
      .getByRole('button', { name: 'SISE Buy' }).click();
    await expect(page.getByRole('button', { name: 'Reject request' })).toBeVisible();
    expect(await violations(page)).toEqual([]);
  } finally {
    await order.cancel();
  }
});
