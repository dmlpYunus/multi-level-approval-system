import { randomUUID } from 'node:crypto';

import { announcement, closeSystem, expect, logInAs, test, typeShownCode, violations } from './support';

// A connected system's request type has a Turkish and an English name, and each screen shows the one of its own language,
// or the other when only one was given. The switch renames the types on the screen that is open, with no reload.

test("the approver's queue names the request type in the language of the screen, and the switch renames it at once", async ({ page, request }) => {
  const sent = await announcement(request, 1);
  try {
    await logInAs(page, 'approver5');
    // a marker that a reload would wipe, to show that the switch renames the types without one
    await page.evaluate(() => { (window as any).__noReload = true; });
    const row = page.locator('main tbody tr').filter({ hasText: sent.title });
    await expect(row.getByRole('cell', { name: 'Mass announcement', exact: true })).toBeVisible();

    // the row is found by its title, as the region's own name changes with the language, and the title is content and stays as it was sent
    await page.getByRole('button', { name: 'TR', exact: true }).click();
    await expect(row.getByRole('cell', { name: 'Toplu duyuru', exact: true })).toBeVisible();
    await expect(row.getByRole('cell', { name: 'Mass announcement', exact: true })).toHaveCount(0);
    await expect(row).toContainText(sent.title);
    expect(await page.evaluate(() => (window as any).__noReload)).toBe(true);

    await page.getByRole('button', { name: 'EN', exact: true }).click();
    await expect(row.getByRole('cell', { name: 'Mass announcement', exact: true })).toBeVisible();
    expect(await page.evaluate(() => (window as any).__noReload)).toBe(true);
  } finally {
    await sent.cancel();
  }
});

test("the requester's My requests names the request type in the language of the screen, and the switch renames it at once", async ({ requester, request }) => {
  const sent = await announcement(request, 1);
  try {
    // the requester's page was open before the system sent it
    const row = requester.locator('main tbody tr').filter({ hasText: sent.title });
    await expect(row).toContainText('Mass announcement');
    // a marker that a reload would wipe, to show that the switch renames the types without one
    await requester.evaluate(() => { (window as any).__noReload = true; });

    await requester.getByRole('button', { name: 'TR', exact: true }).click();
    await expect(row).toContainText('Toplu duyuru');
    await expect(row).not.toContainText('Mass announcement');
    expect(await requester.evaluate(() => (window as any).__noReload)).toBe(true);

    await requester.getByRole('button', { name: 'EN', exact: true }).click();
    await expect(row).toContainText('Mass announcement');
    expect(await requester.evaluate(() => (window as any).__noReload)).toBe(true);
  } finally {
    await sent.cancel();
  }
});

test('a system connected with a Turkish type name only shows that name in the English list', async ({ admin, request }) => {
  // connecting a system asks for the admin's code, which may wait for the next step: see codes.spec.ts
  test.setTimeout(90_000);
  const id = randomUUID().slice(0, 8);
  const name = `Test System ${id}`;
  const code = `e2e-${id}`;
  const type = `Tür ${id}`;
  try {
    await admin.getByRole('link', { name: 'Connected systems', exact: true }).click();
    await admin.getByRole('button', { name: 'Connect system' }).click();
    await admin.getByLabel('Name', { exact: true }).fill(name);
    await admin.getByLabel('Code', { exact: true }).fill(code);
    await typeShownCode(admin.locator('g-system-form'));

    // neither name given: the message stands under the Turkish field, and the form is still accessible
    await admin.getByRole('button', { name: 'Connect', exact: true }).click();
    await expect(admin.getByText('Enter the request type in Turkish, in English or both (at most 60 characters each).')).toBeVisible();
    expect(await violations(admin)).toEqual([]);

    await admin.getByLabel('Request type (Turkish)').fill(type);
    await admin.getByRole('button', { name: 'Connect', exact: true }).click();
    await expect(admin.getByRole('region', { name: 'System connected' })).toBeVisible();

    await admin.reload();
    const row = admin.locator('tbody tr').filter({ hasText: code });
    await expect(row).toContainText(type);
  } finally {
    await closeSystem(request, code);
  }
});
