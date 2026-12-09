import { randomUUID } from 'node:crypto';

import { addAdmin, announcement, approveAs, closeUser, expect, pendingOrder, pickRequest, shownCode, test, violations, wrongCode } from './support';

// Levels 4 and 5 ask for the approver's one-time code with every approval, and every bypass asks for the admin's, as do
// the admin's changes that matter most (adding an approver or an admin and opening the account of one again, a reset, a
// rule, a system and its key). The demo shows each person's code beside the field, and gives it to its owner alone through
// the API. A code is accepted once, and a person is shown the code of this step and of the next one, so a third within a
// step waits for the step to turn: the time a test may take allows for that.
test.describe.configure({ timeout: 90_000 });

test('a level-4 announcement is approved by three approvers, each with a code of their own, and its requester sees the outcome', async ({ requester, approver, request }) => {
  // level 4: a majority of its four eligible approvers, approver4 and the three at level 5, which is three
  const sent = await announcement(request, 4);
  try {
    // the requester's page was open before the system sent it
    const waiting = requester.getByRole('region', { name: 'Requests awaiting approval' }).locator('tbody tr').filter({ hasText: sent.title });
    await expect(waiting).toContainText('Mass announcement');

    const row = approver.getByRole('region', { name: 'Requests awaiting approval' }).locator('tbody tr').filter({ hasText: sent.title });
    await pickRequest(row.getByRole('button', { name: sent.title }));

    // the first approval, on screen: the code stands beside the field, and the approval waits for it
    const panel = approver.locator('g-decision-panel');
    await panel.getByRole('button', { name: 'Approve', exact: true }).click();
    const confirm = panel.getByRole('button', { name: 'Confirm approval' });
    await expect(confirm).toBeDisabled();
    await panel.getByLabel('One-time code').fill(await shownCode(panel));
    await confirm.click();
    await expect(panel.getByText('Waiting for the other approvers.')).toBeVisible();

    // the second and the third, through the API, each with the code of its approver: the third closes it
    await approveAs(request, 'approver4', sent.requestId);
    await approveAs(request, 'approver5b', sent.requestId);
    await expect(waiting).toHaveCount(0);
    await expect(requester.getByRole('region', { name: 'Request history' }).locator('tbody tr').filter({ hasText: sent.title })).toContainText('Approved');
  } finally {
    await sent.cancel();
  }
});

test('a code the server does not accept is told on screen, and the approval goes through with the next one', async ({ approver, request }) => {
  // level 5, which asks for the code: three approvals, of which this is the first
  const sent = await announcement(request, 5);
  try {
    await pickRequest(approver.getByRole('region', { name: 'Requests awaiting approval' }).locator('tbody tr').filter({ hasText: sent.title })
      .getByRole('button', { name: sent.title }));

    const panel = approver.locator('g-decision-panel');
    await panel.getByRole('button', { name: 'Approve', exact: true }).click();
    const code = panel.getByLabel('One-time code');
    // one wrong code only: five in a row close code entry for five minutes, and approver5 is the approver of other tests
    await code.fill(wrongCode(await shownCode(panel)));
    await panel.getByRole('button', { name: 'Confirm approval' }).click();
    await expect(panel.getByRole('alert')).toHaveText('The code was not accepted.');

    // the step stays open for the next code, and the field is empty
    await expect(code).toHaveValue('');
    await code.fill(await shownCode(panel));
    await panel.getByRole('button', { name: 'Confirm approval' }).click();
    await expect(panel.getByText(/^Your decision was recorded at/)).toBeVisible();
  } finally {
    await sent.cancel();
  }
});

test('an admin bypasses an order with a one-time code and a reason, and the audit trail flags the bypass', async ({ admin, request }) => {
  // level 1: one approval of any approver would do; the bypass is what is shown
  const why = 'The client is waiting on the line';
  const order = await pendingOrder(request);
  try {
    await pickRequest(admin.getByRole('region', { name: 'Pending requests' }).locator('tbody tr').filter({ hasText: order.amount })
      .getByRole('button', { name: 'SISE Buy' }));
    await admin.getByRole('button', { name: 'Approve with bypass…' }).click();

    // the bypass needs both, and the code stands beside its field: with neither, and with either one cleared, the button is
    // off. Each "off" follows an "on", so that it is read after the screen has drawn what was typed.
    const code = admin.getByLabel('One-time code');
    const reason = admin.getByLabel(/^Bypass reason/);
    const bypass = admin.getByRole('button', { name: 'Approve with bypass', exact: true });
    await expect(bypass).toBeDisabled();
    const digits = await shownCode(admin.locator('g-code-field'));
    await code.fill(digits);
    await reason.fill(why);
    await expect(bypass).toBeEnabled();
    await reason.fill('');
    await expect(bypass).toBeDisabled();
    await reason.fill(why);
    await expect(bypass).toBeEnabled();
    await code.fill('');
    await expect(bypass).toBeDisabled();
    await code.fill(digits);
    await bypass.click();
    await expect(admin.getByRole('status').filter({ hasText: 'The request was approved.' })).toBeVisible();

    // the trail of the request ends with the bypass, flagged, with who did it and why
    await admin.getByRole('link', { name: 'Audit trail of this request' }).click();
    await expect(admin.getByText(/^Entries of request/)).toBeVisible();
    const latest = admin.locator('tbody tr').first();
    await expect(latest).toContainText('Approved');
    await expect(latest).toContainText('Bypass');
    await expect(latest).toContainText(why);
    await expect(admin.getByRole('status')).toContainText('Verified');
  } finally {
    await order.cancelIfWaiting();
  }
});

test('an admin opens the closed account of another admin again with a code: a wrong one is told in the row, and the next one goes through', async ({ admin, request }) => {
  // two of the admin's codes, adding and opening again, and each may wait for the next step
  test.setTimeout(120_000);
  const username = `e2e.${randomUUID().slice(0, 8)}`;
  const name = `Test Admin ${username}`;
  try {
    // an admin whose account is closed: opening it again asks for the code, as it does for an approver
    await addAdmin(request, username);
    await closeUser(request, username);
    await admin.getByRole('link', { name: 'Users', exact: true }).click();
    const row = admin.locator('tbody tr').filter({ hasText: username });
    await expect(row).toContainText('Closed');
    await row.getByRole('button', { name: `Reopen ${name}` }).click();

    // the question asks for the code, which stands beside its field, and the button that finishes it waits for it
    const code = row.getByLabel('One-time code');
    const finish = row.getByRole('button', { name: `Finish reopening ${name}` });
    await expect(code).toBeFocused();
    await expect(finish).toBeDisabled();
    const digits = await shownCode(row);
    expect(await violations(admin)).toEqual([]);

    // one wrong code only: five in a row close code entry for a while, and the demo admin is the admin of other tests
    await code.fill(wrongCode(digits));
    await finish.click();
    await expect(row.getByRole('alert')).toHaveText('The code was not accepted.');
    await expect(code).toHaveValue('');
    await expect(code).toBeFocused();

    // the question stays for the next code, and the account opens with it
    await code.fill(await shownCode(row));
    await finish.click();
    await expect(row).toContainText('Active');
    await expect(row.getByRole('button', { name: `Close ${name}` })).toBeFocused();
  } finally {
    await closeUser(request, username);
  }
});
