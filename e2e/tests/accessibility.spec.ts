import { DESKS, LOGIN_TABS, announcement, cleanUp, demoSystems, expect, logIn, loginTab, openCodeField, openDesk, openMailbox, openPhone, pendingOrder, pickRequest, quantity, systemRequest, test, violations } from './support';

for (const tab of Object.values(LOGIN_TABS)) {
  test(`the login page with the ${tab} tab meets WCAG 2.2 AA`, async ({ page }) => {
    await loginTab(page, tab);
    expect(await violations(page)).toEqual([]);
  });
}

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

test("the admin's desk, once its button has sent a sample request, meets WCAG 2.2 AA", async ({ page, request }) => {
  const systems = await demoSystems(request);
  let sent: { title: string; requestId: string } | undefined;
  try {
    await openDesk(page, 'admin', '/admin');
    const answer = page.waitForResponse(response => response.url().endsWith('/api/admin/sample-requests') && response.request().method() === 'POST');
    await page.getByRole('button', { name: 'Send a sample request', exact: true }).click();
    sent = await (await answer).json();
    await expect(page.getByRole('status').filter({ hasText: 'Sample request sent' })).toHaveText(`Sample request sent: ${sent!.title}`);
    await expect(page.getByRole('button', { name: 'Send a sample request', exact: true })).toBeEnabled();
    expect(await violations(page)).toEqual([]);
  } finally {
    await cleanUp(() => sent && systems.cancel(sent.requestId));
  }
});

test('a request open at the admin meets WCAG 2.2 AA', async ({ page, request }) => {
  const order = await pendingOrder(request);
  try {
    await logIn(page, 'admin');
    await pickRequest(page.getByRole('region', { name: 'Pending requests' }).locator('tbody tr').filter({ hasText: order.amount })
      .getByRole('button', { name: 'SISE Buy' }));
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
