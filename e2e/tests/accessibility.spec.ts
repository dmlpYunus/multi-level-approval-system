import AxeBuilder from '@axe-core/playwright';
import type { Page } from '@playwright/test';

import { DESKS, announcement, expect, logIn, openCodeField, openDesk, openMailbox, openPhone, pendingOrder, quantity, systemRequest, test } from './support';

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

test('/my-requests with a request in it meets WCAG 2.2 AA', async ({ page, request }) => {
  const title = `Kulaklık indirimi %${quantity(100_000, 999_999)}`;
  const sent = await systemRequest(request, { level: 1, title });
  try {
    await logIn(page, 'requester');
    await expect(page.getByRole('region', { name: 'Requests awaiting approval' }).locator('tbody tr').filter({ hasText: title })).toBeVisible();
    expect(await violations(page)).toEqual([]);
  } finally {
    await sent.cancel();
  }
});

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

test('a request that is not an order, open at the approver, meets WCAG 2.2 AA', async ({ page, request }) => {
  const sent = await systemRequest(request, {
    level: 1,
    title: `Kulaklık indirimi %${quantity(100_000, 999_999)}`,
    details: { Ürün: 'Kulaklık', İndirim: '%20' }
  });
  try {
    await logIn(page, 'approver');
    await page.goto(`/approvals/${sent.requestId}`);
    await expect(page.locator('g-request-facts')).toBeVisible();
    await expect(page.locator('g-decision-panel')).toBeVisible();
    expect(await violations(page)).toEqual([]);
  } finally {
    await sent.cancel();
  }
});

test('a request open at the approver, with the one-time code field open, meets WCAG 2.2 AA', async ({ page, request }) => {
  // level 4 asks for the approver's code with an approval, and the demo shows it beside the field
  const sent = await announcement(request, 4);
  try {
    await openCodeField(page, sent.requestId);
    expect(await violations(page)).toEqual([]);
  } finally {
    await sent.cancel();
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

// the test mailbox and phone of the demo, opened on an approver's page with a message in each: a request at level 4 reaches
// the approver by e-mail and by SMS

test('the open mailbox meets WCAG 2.2 AA', async ({ page, request }) => {
  const sent = await announcement(request, 4);
  try {
    await logIn(page, 'approver');
    const mailbox = await openMailbox(page);
    await expect(mailbox.locator('.mitem').filter({ hasText: sent.title })).toBeVisible();
    expect(await violations(page)).toEqual([]);
  } finally {
    await sent.cancel();
  }
});

test('an e-mail open in the mailbox meets WCAG 2.2 AA', async ({ page, request }) => {
  const sent = await announcement(request, 4);
  try {
    await logIn(page, 'approver');
    const mailbox = await openMailbox(page);
    await mailbox.locator('.mitem').filter({ hasText: sent.title }).click();
    await expect(mailbox.getByRole('link', { name: 'Open the request' })).toBeVisible();
    expect(await violations(page)).toEqual([]);
  } finally {
    await sent.cancel();
  }
});

test('the open phone meets WCAG 2.2 AA', async ({ page, request }) => {
  const sent = await announcement(request, 4);
  try {
    await logIn(page, 'approver');
    const phone = await openPhone(page);
    await expect(phone.locator('.ph-n').filter({ hasText: sent.title })).toBeVisible();
    expect(await violations(page)).toEqual([]);
  } finally {
    await sent.cancel();
  }
});
