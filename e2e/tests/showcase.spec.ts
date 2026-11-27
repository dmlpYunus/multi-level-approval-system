import { SAMPLES, announcement, approveAs, cleanUp, demoSystems, expect, logIn, pickRequest, shownCode, test } from './support';

// What the demo has for a reviewer: each demo system sends a sample request when it has nothing pending and an approver or
// an admin logs in, the admin sends one more from the desk, and a request at level 5 needs every one of its three approvers.

/** Finds a text that has any one of the titles in it. */
const anyOf = (titles: string[]) => new RegExp(titles.join('|'));

test("an approver's login finds a sample from each system in the queue", async ({ page, request }) => {
  // nothing waits under the two systems, so the next login of an approver has each send its next sample. The admin's own
  // login here may have them send theirs first, while what waits is being cancelled: either way each has one, and one only,
  // as a system sends a sample only while it has nothing pending
  const systems = await demoSystems(request);
  try {
    await systems.cancelPending();

    await logIn(page, 'approver');
    const queue = page.getByRole('region', { name: 'Requests awaiting approval' }).locator('tbody tr');
    // the announcement it sends next for the demo requester, which is Planlı bakım duyurusu or one of the two after it
    const notice = queue.filter({ hasText: anyOf(SAMPLES.announcement) });
    await expect(notice).toHaveCount(1);
    await expect(notice.getByRole('cell', { name: 'Mass announcement', exact: true })).toBeVisible();
    await expect(notice).toContainText('Ayşe Şahin');
    // and the online shop's next price change, for requester2
    const price = queue.filter({ hasText: anyOf(SAMPLES.priceChange) });
    await expect(price).toHaveCount(1);
    await expect(price.getByRole('cell', { name: 'Price change', exact: true })).toBeVisible();
    await expect(price).toContainText('Burak Aksoy');
  } finally {
    await systems.cancelPending();
  }
});

test('the admin sends a sample request from the desk', async ({ admin, request }) => {
  const systems = await demoSystems(request);
  let sent: { system: string; title: string; requestId: string } | undefined;
  try {
    const desk = admin.getByRole('region', { name: 'Pending requests' });
    const rows = desk.locator('tbody tr');
    // the list as it was loaded, before the button; a mark on the page, which a reload would take away
    await expect(desk.locator('tbody tr, .empty').first()).toBeVisible();
    const before = await rows.allInnerTexts();
    await admin.evaluate(() => { (window as { notReloaded?: boolean }).notReloaded = true; });

    const answer = admin.waitForResponse(response => response.url().endsWith('/api/admin/sample-requests') && response.request().method() === 'POST');
    await desk.getByRole('button', { name: 'Send a sample request', exact: true }).click();
    const response = await answer;
    expect(response.status()).toBe(201);
    sent = await response.json();
    const title = sent!.title;
    expect([...SAMPLES.announcement, ...SAMPLES.priceChange]).toContain(title);

    // a screen reader is told what was sent, and the row comes without a reload. A sample of the same title may wait
    // already, so the rows of that title are one more than before: the samples of a system follow one another, and a
    // login's own sample of the same system and the same moment is this request, which the gate opens once
    await expect(admin.getByRole('status').filter({ hasText: 'Sample request sent' })).toHaveText(`Sample request sent: ${title}`);
    await expect(rows.filter({ hasText: title })).toHaveCount(before.filter(text => text.includes(title)).length + 1);
    expect(await admin.evaluate(() => (window as { notReloaded?: boolean }).notReloaded)).toBe(true);
  } finally {
    await cleanUp(() => sent && systems.cancel(sent.requestId));
  }
});

// Level 5 asks for each approver's one-time code. A person is shown the code of this step and of the next one, so a third
// within a step waits for the step to turn: the time a test may take allows for that, as codes.spec.ts does.
test('a level-5 announcement passes three approvers with their demo codes', async ({ approver, request }) => {
  test.setTimeout(90_000);
  // level 5: every one of its three eligible approvers, approver5, approver5b and approver5c
  const sent = await announcement(request, 5);
  try {
    // the approver's queue was open before the system sent it
    await pickRequest(approver.getByRole('region', { name: 'Requests awaiting approval' }).locator('tbody tr').filter({ hasText: sent.title })
      .getByRole('button', { name: sent.title }));

    // the first approval, on screen, with the code that stands beside the field
    const panel = approver.locator('g-decision-panel');
    await panel.getByRole('button', { name: 'Approve', exact: true }).click();
    await expect(panel.getByText('Your approval will be recorded. Approvals still needed: 2.')).toBeVisible();
    await panel.getByLabel('One-time code').fill(await shownCode(panel));
    await panel.getByRole('button', { name: 'Confirm approval' }).click();
    await expect(panel.getByText('Waiting for the other approvers.')).toBeVisible();

    // the other two, through the API, each with a code of their own; the screen follows without a reload
    await approveAs(request, 'approver5b', sent.requestId);
    await approveAs(request, 'approver5c', sent.requestId);
    await expect(panel.locator('.r-status')).toHaveText('Status: Approved');
  } finally {
    await sent.cancel();
  }
});
