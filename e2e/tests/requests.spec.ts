import { approveAs, expect, pendingOrder, quantity, systemRequest, test } from './support';

test('a request from a connected system is approved by two approvers and its requester sees the outcome', async ({ requester, approver, request }) => {
  const title = `Kulaklık indirimi %${quantity(100_000, 999_999)}`;
  // level 3: two approvals, of approvers at level 3 or above
  const sent = await systemRequest(request, { level: 3, title, details: { Ürün: 'Kulaklık', İndirim: '%20' } });
  try {
    // the requester's page was open before the system sent it
    const waiting = requester.getByRole('region', { name: 'Requests awaiting approval' }).locator('tbody tr').filter({ hasText: title });
    await expect(waiting).toContainText('Fiyat değişikliği');
    await expect(waiting).toContainText('Awaiting approval');

    // in the approver's queue it stands beside orders, with its own type and its title
    const row = approver.getByRole('region', { name: 'Requests awaiting approval' }).locator('tbody tr').filter({ hasText: title });
    await expect(row.getByRole('cell', { name: 'Fiyat değişikliği', exact: true })).toBeVisible();
    await row.getByRole('button', { name: title }).click();

    // opened, it names its system and gives its details in the order they were sent
    const card = approver.locator('g-request-facts');
    await expect(card.getByRole('heading', { level: 2 })).toContainText(title);
    await expect(card.getByText('Online mağaza', { exact: true })).toBeVisible();
    await expect(card.locator('.details').getByRole('term')).toHaveText(['Ürün', 'İndirim']);
    await expect(card.locator('.details').getByRole('definition')).toHaveText(['Kulaklık', '%20']);

    // the first of the two approvals
    const panel = approver.locator('g-decision-panel');
    await panel.getByRole('button', { name: 'Approve', exact: true }).click();
    await expect(panel.getByText('Your approval will be recorded. Approvals still needed: 1.')).toBeVisible();
    await panel.getByRole('button', { name: 'Confirm approval' }).click();
    await expect(panel.getByText('Waiting for the other approvers.')).toBeVisible();

    // the second, from another approver, closes it, and the requester's screen follows without a reload
    await approveAs(request, 'approver4', sent.requestId);
    await expect(waiting).toHaveCount(0);
    await expect(requester.getByRole('region', { name: 'Request history' }).locator('tbody tr').filter({ hasText: title })).toContainText('Approved');
  } finally {
    await sent.cancel();
  }
});

test("an approver's queue shows orders and other requests side by side", async ({ approver, request }) => {
  const order = await pendingOrder(request);
  try {
    const title = `Fiyat güncellemesi ${quantity(100_000, 999_999)}`;
    const sent = await systemRequest(request, { level: 1, title });
    try {
      const queue = approver.getByRole('region', { name: 'Requests awaiting approval' }).locator('tbody tr');
      await expect(queue.filter({ hasText: order.amount }).getByRole('cell', { name: 'Order', exact: true })).toBeVisible();
      await expect(queue.filter({ hasText: title }).getByRole('cell', { name: 'Fiyat değişikliği', exact: true })).toBeVisible();
    } finally {
      await sent.cancel();
    }
  } finally {
    await order.cancel();
  }
});

test('an approver cannot open their own request', async ({ page, request }) => {
  const title = `Kendi talebim ${quantity(100_000, 999_999)}`;
  const sent = await systemRequest(request, { level: 1, title, requestedBy: 'approver4' });
  try {
    // approver4 has no button on the login page
    await page.goto('/login');
    await page.getByLabel('Username', { exact: true }).fill('approver4');
    await page.getByLabel('Password', { exact: true }).fill('demo');
    await page.getByRole('button', { name: 'Log in', exact: true }).click();
    await expect(page).toHaveURL(/\/approvals$/);

    await page.goto(`/approvals/${sent.requestId}`);
    await expect(page.getByText('Request not found.')).toBeVisible();
    await expect(page.getByText(title)).toHaveCount(0);
  } finally {
    await sent.cancel();
  }
});
