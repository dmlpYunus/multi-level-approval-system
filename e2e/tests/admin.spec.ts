import { expect, historyRow, pickRequest, placeOrder, quantity, test } from './support';

test('an admin rejects a request with a reason, and the audit trail records it intact', async ({ trader, admin }) => {
  // level 2
  const amount = await placeOrder(trader, { symbol: 'KCHOL', quantity: quantity(10, 49), price: 1012.5 });

  const request = admin.getByRole('region', { name: 'Pending requests' }).locator('tbody tr').filter({ hasText: amount });
  await pickRequest(request.getByRole('button', { name: 'KCHOL Buy' }));
  await admin.getByLabel(/^Rejection reason/).fill('Above the daily limit agreed with the client');
  await admin.getByRole('button', { name: 'Reject request' }).click();

  await expect(admin.getByRole('status').filter({ hasText: 'The request was rejected.' })).toBeVisible();
  await expect(historyRow(trader, 'KCHOL', amount)).toContainText('Rejected');

  await admin.getByRole('link', { name: 'Audit trail of this request' }).click();
  await expect(admin.getByText(/^Entries of request/)).toBeVisible();
  const entries = admin.locator('tbody tr');
  await expect(entries.first()).toContainText('Rejected');
  await expect(entries.first()).toContainText('Above the daily limit agreed with the client');
  await expect(entries.last()).toContainText('Request submitted');
  await expect(entries.last()).toContainText(amount);
  await expect(admin.getByRole('status')).toContainText('Verified');
});
