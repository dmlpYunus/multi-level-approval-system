import { expect, historyRow, pendingRow, pickRequest, placeOrder, quantity, test } from './support';

test('a request reaches the open queue, is approved, and the trader sees the order executed', async ({ trader, approver }) => {
  // level 1: one approval of any approver
  const amount = await placeOrder(trader, { symbol: 'ASELS', quantity: quantity(10, 98), price: 101.25 });
  await expect(pendingRow(trader, 'ASELS', amount)).toBeVisible();

  // the approver's queue was open before the order was sent
  const request = approver.getByRole('region', { name: 'Requests awaiting approval' }).locator('tbody tr').filter({ hasText: amount });
  await expect(request).toContainText('Deniz Yılmaz');
  await pickRequest(request.getByRole('button', { name: 'ASELS Buy' }));

  const panel = approver.locator('g-decision-panel');
  await panel.getByRole('button', { name: 'Approve', exact: true }).click();
  await expect(panel.getByText(`The request will be approved and the ASELS buy order of ${amount} will be sent.`)).toBeVisible();
  await panel.getByRole('button', { name: 'Confirm approval' }).click();
  await expect(panel.getByText('The order was sent.')).toBeVisible();

  // the trader's screen follows without a reload
  await expect(pendingRow(trader, 'ASELS', amount)).toHaveCount(0);
  await expect(historyRow(trader, 'ASELS', amount)).toContainText('Executed');
});
