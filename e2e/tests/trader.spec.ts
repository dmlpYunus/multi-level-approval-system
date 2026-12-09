import { expect, historyRow, pendingRow, placeOrder, quantity, test, typeNumber } from './support';

// Below 1,000 an order needs no approval; from 1,000 to 10,000 it needs one approver (level 1).

test('a small order is approved automatically and executed by the exchange', async ({ trader }) => {
  const amount = await placeOrder(trader, { symbol: 'THYAO', quantity: quantity(2, 99), price: 9.75 });

  await expect(historyRow(trader, 'THYAO', amount)).toContainText('Executed');
});

test('an order for a symbol the exchange does not list is not executed, and can be sent again', async ({ trader }) => {
  const amount = await placeOrder(trader, { symbol: 'ZZTOP', quantity: quantity(2, 99), price: 9.75 });
  await expect(historyRow(trader, 'ZZTOP', amount)).toContainText('Not executed');

  await historyRow(trader, 'ZZTOP', amount).getByRole('button', { name: 'Send again ZZTOP' }).click();

  await expect(historyRow(trader, 'ZZTOP', amount).filter({ hasText: 'Not executed' })).toHaveCount(2);
});

test('an order awaiting approval can be cancelled', async ({ trader }) => {
  const amount = await placeOrder(trader, { symbol: 'GARAN', quantity: quantity(10, 98), price: 101.25 });

  await pendingRow(trader, 'GARAN', amount).getByRole('button', { name: 'Cancel GARAN' }).click();
  // like a person, it waits for the button to answer: a click within 400 ms of the question is a double click
  const confirm = trader.getByRole('button', { name: 'Confirm cancellation' });
  await expect(confirm).toHaveAttribute('data-ready', 'true');
  await confirm.click();

  await expect(pendingRow(trader, 'GARAN', amount)).toHaveCount(0);
  await expect(historyRow(trader, 'GARAN', amount)).toContainText('Cancelled');
});

test('the form says what to fix and sends nothing', async ({ trader }) => {
  const sent: string[] = [];
  trader.on('request', request => { if (request.method() === 'POST' && request.url().endsWith('/api/orders')) sent.push(request.url()); });
  const form = trader.getByRole('region', { name: 'New order' });

  await form.getByLabel('Symbol').fill('TH');
  await typeNumber(form.getByLabel('Quantity'), null);
  await form.getByRole('button', { name: 'Send order' }).click();

  await expect(form.getByText('Use 3 to 6 capital letters, such as THYAO.')).toBeVisible();
  await expect(form.getByText('Quantity must be a whole number from 1 to 1,000,000,000.')).toBeVisible();
  await expect(form.getByLabel('Symbol')).toHaveAttribute('aria-invalid', 'true');
  expect(sent).toEqual([]);
});
