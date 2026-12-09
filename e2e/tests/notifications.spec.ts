import { randomUUID } from 'node:crypto';

import { addAdmin, announcement, bypassAs, cleanUp, closeUser, expect, liveStreamOpen, logInAs, openMailbox, openPhone, pickRequest, ruleOf, submitLogin, test, violations, type Announcement } from './support';

// A new request is told to its eligible approvers, and a bypass, a reduced quorum or a request with no eligible approver to the
// admins, in the web app, by e-mail and by SMS.
// In the demo the e-mails and SMS messages are read in a test mailbox and phone in the bar. They are listed whatever became
// of their delivery, so these tests need no mail server and no SMS provider.

test("a level-4 announcement reaches its approvers' mailbox and phone, and the mail opens the request", async ({ page, request }) => {
  // level 4: approver4 and the three at level 5 are its eligible approvers, and the level has SMS
  const sent = await announcement(request, 4);
  try {
    await logInAs(page, 'approver4');
    await expect(page).toHaveURL(/\/approvals$/);

    // the envelope and the phone each carry the number of messages that are unread, in their names
    await expect(page.getByRole('button', { name: /^Mailbox, \d+ unread$/ })).toBeVisible();
    await expect(page.getByRole('button', { name: /^Phone, \d+ unread$/ })).toBeVisible();

    // the e-mail is in the inbox, unread, and opening it shows who wrote it, to whom, what it says and where it leads
    const mailbox = await openMailbox(page);
    const subject = `Awaiting your approval: ${sent.title}`;
    const item = mailbox.locator('.mitem').filter({ hasText: subject });
    await expect(item).toContainText('Unread');
    await item.click();
    await expect(mailbox.getByRole('heading', { level: 3 })).toHaveText(subject);
    await expect(mailbox.locator('.mail-meta dl')).toContainText('Multi-Level Approval System');
    await expect(mailbox.locator('.mail-meta dl')).toContainText('Mert Kaya <approver4@example.com>');
    await expect(mailbox.locator('.mail-body .text')).toContainText(`Request: ${sent.title}`);
    await expect(mailbox.locator('.mail-body .text')).toContainText(`/approvals/${sent.requestId}`);

    // it is read now: back in the inbox it no longer says unread
    await mailbox.getByRole('button', { name: 'Inbox' }).click();
    await expect(item).toBeVisible();
    await expect(item).not.toContainText('Unread');
    await item.click();

    // the link opens the request and the drawer is out of the way
    await mailbox.getByRole('link', { name: 'Open the request' }).click();
    await expect(page).toHaveURL(new RegExp(`/approvals/${sent.requestId}$`));
    await expect(mailbox).toBeHidden();
    await expect(page.locator('g-decision-panel')).toBeVisible();

    // the SMS is on the phone, and opening the phone reads it
    await page.goto('/approvals');
    const phone = await openPhone(page);
    const card = phone.locator('.ph-n').filter({ hasText: subject });
    await expect(card).toBeVisible();
    await expect(card).toHaveAttribute('href', `/approvals/${sent.requestId}`);
    await phone.getByRole('button', { name: 'Close', exact: true }).click();
    await expect(phone).toBeHidden();
    await expect(page.getByRole('button', { name: 'Phone', exact: true })).toBeVisible();

    // a card opens its request, too
    await (await openPhone(page)).locator('.ph-n').filter({ hasText: subject }).click();
    await expect(page).toHaveURL(new RegExp(`/approvals/${sent.requestId}$`));
    await expect(phone).toBeHidden();
  } finally {
    await sent.cancel();
  }
});

test('an approver who is logged in sees a toast for a new request and opens it from there', async ({ approver, request }) => {
  // the approver's page was open before the system sent the request, and its live stream is proved open: a toast comes
  // from a live event alone. The probe's own toast is another one, so the toast is found by the title of the request
  const probe = await liveStreamOpen(request, approver.getByRole('region', { name: 'Requests awaiting approval' }));
  let sent: Announcement | undefined;
  try {
    sent = await announcement(request, 4);
    const toast = approver.locator('g-toasts .toast').filter({ hasText: `New request: ${sent.title}` });
    await expect(toast).toBeVisible();
    await expect(toast).toContainText('Deadline');
    // the page with its toasts on screen meets WCAG 2.2 AA, once the toast has come in: while it fades in, its text is
    // fainter than it stays
    await toast.evaluate(element => Promise.all(element.getAnimations().map(animation => animation.finished)));
    expect(await violations(approver)).toEqual([]);

    // on a wide screen it sits at the bottom left
    const box = (await toast.boundingBox())!;
    expect(box.x).toBeCloseTo(16, 0);
    expect(box.y).toBeGreaterThan(approver.viewportSize()!.height / 2);

    await toast.getByRole('button', { name: 'Open', exact: true }).click();
    await expect(approver).toHaveURL(new RegExp(`/approvals/${sent.requestId}$`));
    await expect(approver.locator('g-decision-panel')).toBeVisible();
    await expect(toast).toHaveCount(0);
  } finally {
    await cleanUp(() => sent?.cancel(), () => probe.cancel());
  }
});

// Adding the second admin and the bypass each ask for the admin's one-time code. A person who has used the codes of this step
// and of the next one is given none until the step turns, so each code may wait a step: two steps and some slack.
test('the other admin hears of a bypass in the web app, the mailbox and the phone', async ({ admin, page, request }) => {
  test.setTimeout(120_000);
  const username = `e2e.${randomUUID().slice(0, 8)}`;
  let probe: Announcement | undefined;
  let sent: Announcement | undefined;
  try {
    await addAdmin(request, username);
    await logInAs(page, username);
    await expect(page).toHaveURL(/\/admin$/);

    // the second admin's live stream is proved open before the bypass: their toast comes from a live event alone
    probe = await liveStreamOpen(request, page.getByRole('region', { name: 'Pending requests' }));
    sent = await announcement(request, 4);
    await bypassAs(request, 'admin', sent.requestId, 'The announcement goes out today');

    // in the web app: a toast that opens the audit trail
    const subject = `Approved by bypass: ${sent.title}`;
    const toast = page.locator('g-toasts .toast').filter({ hasText: subject });
    await expect(toast).toBeVisible();
    await toast.getByRole('button', { name: 'Open', exact: true }).click();
    await expect(page).toHaveURL(/\/admin\/audit$/);

    // in the mailbox, and on the phone
    const mailbox = await openMailbox(page);
    const item = mailbox.locator('.mitem').filter({ hasText: subject });
    await expect(item).toContainText('Unread');
    await item.click();
    await expect(mailbox.getByRole('heading', { level: 3 })).toHaveText(subject);
    await expect(mailbox.locator('.mail-meta dl')).toContainText(`Test Admin ${username} <${username}@example.com>`);
    await mailbox.getByRole('button', { name: 'Close', exact: true }).click();
    const phone = await openPhone(page);
    await expect(phone.locator('.ph-n').filter({ hasText: subject })).toBeVisible();

    // the admin who bypassed is told nothing: the messages of both admins were written together, so what the second has,
    // the first would have, and has not
    const ownMailbox = await openMailbox(admin);
    await expect(ownMailbox.locator('.mlist, .empty')).toBeVisible();
    await expect(ownMailbox.locator('.mitem').filter({ hasText: subject })).toHaveCount(0);
    await ownMailbox.getByRole('button', { name: 'Close', exact: true }).click();
    const ownPhone = await openPhone(admin);
    await expect(ownPhone.locator('.ph-list')).toBeVisible();
    await expect(ownPhone.locator('.ph-n').filter({ hasText: subject })).toHaveCount(0);
    await ownPhone.getByRole('button', { name: 'Close', exact: true }).click();
    await expect(admin.locator('g-toasts .toast').filter({ hasText: subject })).toHaveCount(0);
  } finally {
    await cleanUp(() => sent?.cancel(), () => probe?.cancel(), () => closeUser(request, username));
  }
});

// The no-eligible-approver alert, which the demo cannot set up, stays covered by MessagePlannerTests, MessageDeliveryTests, LiveUpdatesTests and ApprovalRequestTest,
// and its mark on the admin's desk by the web app's admin-pending.page.spec.ts and request-spread.spec.ts.
test('the admin hears of a request whose quorum was reduced, in the web app and the mailbox', async ({ admin, request }) => {
  // changing a rule asks for the admin's code, twice here, and each may wait for the next step: two steps and some slack
  test.setTimeout(120_000);
  // the admin's live stream is proved open before the request: the toast comes from a live event alone. The probe is an
  // announcement, and while one waits the announcement system sends no sample of its own, so no request at level 5 but this
  // test's comes while its rule is changed
  const probe = await liveStreamOpen(request, admin.getByRole('region', { name: 'Pending requests' }));
  let rule: Awaited<ReturnType<typeof ruleOf>> | undefined;
  let sent: Announcement | undefined;
  try {
    // level 5 asks for four approvals of its three eligible approvers, so a request there falls back to a majority of them
    rule = await ruleOf(request, 5);
    await rule.requireApprovals(4);
    sent = await announcement(request, 5);
    const subject = `Approvals needed reduced: ${sent.title}`;

    // in the web app: a toast that opens the pending requests
    const toast = admin.locator('g-toasts .toast').filter({ hasText: subject });
    await expect(toast).toBeVisible();
    await toast.getByRole('button', { name: 'Open', exact: true }).click();
    await expect(admin).toHaveURL(/\/admin$/);
    await expect(toast).toHaveCount(0);

    // on the admin's desk: the request's approval rule is marked beside its count, and so is its row
    const row = admin.getByRole('region', { name: 'Pending requests' }).locator('tbody tr').filter({ hasText: sent.title });
    await pickRequest(row.getByRole('button', { name: sent.title }));
    const facts = admin.locator('g-request-facts');
    await expect(facts.getByRole('heading', { name: sent.title })).toBeVisible();
    await expect(facts.locator('dt', { hasText: 'Approval rule' }).locator('xpath=following-sibling::dd[1]'))
      .toHaveText('2 of 3 eligible approvers Approvals needed reduced');
    await expect(row.locator('.g-mark').filter({ hasText: 'Approvals needed reduced' })).toHaveCount(1);

    // in the mailbox, with a link that says where it leads
    const mailbox = await openMailbox(admin);
    const item = mailbox.locator('.mitem').filter({ hasText: subject });
    await expect(item).toContainText('Unread');
    await item.click();
    await expect(mailbox.getByRole('heading', { level: 3 })).toHaveText(subject);
    await expect(mailbox.locator('.mail-body .text')).toContainText('The approvals the request needs were reduced to its eligible approvers.');
    await expect(mailbox.locator('.mail-body .text')).toContainText(`Request: ${sent.title}`);
    await expect(mailbox.locator('.mail-body .text')).toContainText('Open the pending requests: ');
    await expect(mailbox.getByRole('link', { name: 'Open the pending requests' })).toHaveAttribute('href', '/admin');
    await mailbox.getByRole('button', { name: 'Close', exact: true }).click();
  } finally {
    // the rule first, while the probe still holds the announcement system's samples back
    await cleanUp(() => rule?.restore(), () => sent?.cancel(), () => probe.cancel());
  }
});

test('a link from a message opens its request after the login', async ({ page, request }) => {
  const sent = await announcement(request, 4);
  try {
    // nobody is logged in: the request is asked for, and the login remembers where it was going
    await page.goto(`/approvals/${sent.requestId}`);
    await expect(page).toHaveURL(url => url.pathname === '/login' && url.searchParams.get('next') === `/approvals/${sent.requestId}`);

    await submitLogin(page, 'approver4');
    await expect(page).toHaveURL(new RegExp(`/approvals/${sent.requestId}$`));
    await expect(page.locator('g-decision-panel')).toBeVisible();
    await expect(page.locator('g-request-facts').getByRole('heading', { name: sent.title })).toBeVisible();
  } finally {
    await sent.cancel();
  }
});
