import { randomUUID } from 'node:crypto';

import { closeSystem, closeUser, expect, logInAs, ruleOf, test, typeShownCode } from './support';

// A user or a system that an admin adds stays in the database for good, and a rule applies to every request that comes
// after it, so each test closes what it added and puts back what it changed, whatever its assertions say.

// Adding an approver, connecting a system and changing a rule each ask for the admin's one-time code, which the demo shows
// beside the field. A person who has used the codes of this step and of the next one is given none until the step turns, so
// each code may wait a step; a test with one code allows for that, and the change of a rule, which takes two, says so itself.
test.describe.configure({ timeout: 90_000 });

test('an admin adds a level-3 approver, who logs in with the demo password and lands on the queue, and the audit trail shows it', async ({ admin, page, request }) => {
  const id = randomUUID().slice(0, 8);
  const name = `Test Approver ${id}`;
  const username = `e2e.${id}`;
  try {
    await admin.getByRole('link', { name: 'Users', exact: true }).click();
    await admin.getByRole('button', { name: 'Add user' }).click();
    await admin.getByLabel('Name', { exact: true }).fill(name);
    await admin.getByLabel('Username', { exact: true }).fill(username);
    await admin.getByLabel('Email').fill(`${username}@example.com`);
    // the bar's phone is a button and its drawer a dialog of that name, so the field is asked for as a text box
    await admin.getByRole('textbox', { name: 'Phone' }).fill('+905551234567');
    await admin.getByLabel('Role').selectOption({ label: 'Approver' });
    await admin.getByLabel('Level').selectOption({ label: '3 Medium' });
    await typeShownCode(admin.locator('g-user-form'));
    await admin.getByRole('button', { name: 'Add', exact: true }).click();

    // in the demo the new person has the password of the demo, and the admin is told so
    const handover = admin.getByRole('region', { name: 'User added' });
    await expect(handover).toContainText(name);
    await expect(handover).toContainText(username);
    await expect(handover).toContainText('Password: demo');
    await handover.getByRole('button', { name: 'Close', exact: true }).click();
    await expect(admin.locator('tbody tr').filter({ hasText: username })).toContainText('Active');

    // the new approver logs in at once, with a code ready, and lands on the queue
    await logInAs(page, username);
    await expect(page).toHaveURL(/\/approvals$/);
    await expect(page.getByRole('heading', { level: 1 })).toHaveText('Requests awaiting approval');

    await admin.getByRole('link', { name: 'Audit trail', exact: true }).click();
    const entry = admin.locator('tbody tr').filter({ hasText: `User: ${name}` });
    await expect(entry).toContainText('User added');
    await expect(entry).toContainText('Role: Approver; Level: 3');
    // admin changes are links of the same chain
    await expect(admin.getByRole('status')).toContainText('Verified');
  } finally {
    await closeUser(request, username);
  }
});

test('an admin connects a system and is shown its key once, and closes it', async ({ admin, request }) => {
  const id = randomUUID().slice(0, 8);
  const name = `Test System ${id}`;
  const code = `e2e-${id}`;
  try {
    await admin.getByRole('link', { name: 'Connected systems', exact: true }).click();
    await admin.getByRole('button', { name: 'Connect system' }).click();
    await admin.getByLabel('Name', { exact: true }).fill(name);
    await admin.getByLabel('Request type (English)').fill('Test request');
    await admin.getByLabel('Code', { exact: true }).fill(code);
    await typeShownCode(admin.locator('g-system-form'));
    await admin.getByRole('button', { name: 'Connect', exact: true }).click();

    // the key and the secret of its webhooks are on the screen this once
    const handover = admin.getByRole('region', { name: 'System connected' });
    const key = handover.getByRole('textbox', { name: 'System key' });
    const secret = handover.getByRole('textbox', { name: 'Webhook signing secret' });
    await expect(key).toHaveText(/^mlas_\S+$/);
    await expect(secret).toHaveText(/^whsec_\S+$/);
    const shownKey = await key.innerText();
    const shownSecret = await secret.innerText();

    // after a reload the system is in the list, and neither its key nor its secret is anywhere
    await admin.reload();
    const row = admin.locator('tbody tr').filter({ hasText: code });
    await expect(row).toContainText('Active');
    await expect(row).toContainText('Test request');
    await expect(admin.getByRole('textbox', { name: 'System key' })).toHaveCount(0);
    await expect(admin.getByRole('textbox', { name: 'Webhook signing secret' })).toHaveCount(0);
    await expect(admin.locator('body')).not.toContainText(shownKey);
    await expect(admin.locator('body')).not.toContainText(shownSecret);

    // closing asks once, in the row
    await row.getByRole('button', { name: `Close ${name}` }).click();
    const finish = row.getByRole('button', { name: `Finish closing ${name}` });
    await expect(finish).toHaveAttribute('data-ready', 'true');
    await finish.click();
    await expect(row).toContainText('Closed');
    await expect(row.getByRole('button', { name: `Reopen ${name}` })).toBeVisible();
  } finally {
    await closeSystem(request, code);
  }
});

test('an admin changes the time limit of level 3, and the audit trail shows the change', async ({ admin, request }) => {
  // the change and putting it back take a code each: two steps and some slack
  test.setTimeout(120_000);
  const rule = await ruleOf(request, 3);
  const minutes = rule.minutes + 5;
  try {
    await admin.getByRole('link', { name: 'Level rules', exact: true }).click();
    const edit = admin.getByRole('button', { name: 'Edit Level 3 (Medium)' });
    await edit.click();
    await admin.getByLabel('Time limit').fill(String(minutes));
    await typeShownCode(admin.locator('g-policy-form'));
    await admin.getByRole('button', { name: 'Save', exact: true }).click();
    await expect(admin.locator('tbody tr').filter({ has: edit })).toContainText(`${minutes} min`);

    // the change is the latest entry of the trail
    await admin.getByRole('link', { name: 'Audit trail', exact: true }).click();
    const latest = admin.locator('tbody tr').first();
    await expect(latest).toContainText('Rule changed');
    await expect(latest).toContainText('Level 3');
    await expect(latest).toContainText(`Time limit: ${rule.minutes} min → ${minutes} min`);
  } finally {
    await rule.restore();
  }
});
