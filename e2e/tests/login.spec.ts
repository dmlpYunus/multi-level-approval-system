import { randomUUID } from 'node:crypto';

import { expect, test } from '@playwright/test';

import { LOGIN_TABS, closeUser, logIn, loginTab, personRow, typeShownCode } from './support';

test('the login lists the people in two tabs and logs in with one click', async ({ page }) => {
  // the traders and the requesters first
  const users = await loginTab(page, LOGIN_TABS.users);
  await expect(page.getByRole('tab', { name: LOGIN_TABS.users, exact: true })).toHaveAttribute('aria-selected', 'true');
  await expect(users.getByRole('button', { name: personRow('Deniz Yılmaz', 'Trader') })).toBeVisible();
  await expect(users.getByRole('button', { name: personRow('Ayşe Şahin', 'Requester') })).toBeVisible();
  await expect(users.getByRole('button', { name: personRow('Elif Demir') })).toHaveCount(0);

  // the approvers, with their level, and the admins
  const staffTab = page.getByRole('tab', { name: LOGIN_TABS.staff, exact: true });
  await staffTab.click();
  await expect(staffTab).toHaveAttribute('aria-selected', 'true');
  const staff = page.getByRole('tabpanel', { name: LOGIN_TABS.staff, exact: true });
  for (const [name, what] of [['Elif Demir', 'Approver, level 5'], ['Murat Şen', 'Approver, level 5'], ['Leyla Koç', 'Approver, level 5'], ['Umut Aydın', 'Admin']]) {
    await expect(staff.getByRole('button', { name: personRow(name, what) })).toBeVisible();
  }
  await expect(staff.getByRole('button', { name: personRow('Deniz Yılmaz') })).toHaveCount(0);

  // a click on a row logs that person in, with nothing to type
  await staff.getByRole('button', { name: personRow('Leyla Koç', 'Approver, level 5') }).click();
  await expect(page).toHaveURL(/\/approvals$/);
  await expect(page.getByRole('heading', { level: 1 })).toHaveText('Requests awaiting approval');
  await expect(page.locator('header.bar')).toContainText('Leyla Koç');
});

test('a person the admin adds can log in from the list at once', async ({ page, request }) => {
  // adding an approver asks for the admin's code, which may wait for the next step: see codes.spec.ts
  test.setTimeout(90_000);
  // a level-2 approver: none of the requests the demo systems send waits for them while they are there
  const id = randomUUID().slice(0, 8);
  const name = `Test Approver ${id}`;
  const username = `e2e.${id}`;
  try {
    await logIn(page, 'admin');
    await page.getByRole('link', { name: 'Users', exact: true }).click();
    await page.getByRole('button', { name: 'Add user' }).click();
    await page.getByLabel('Name', { exact: true }).fill(name);
    await page.getByLabel('Username', { exact: true }).fill(username);
    await page.getByLabel('Email').fill(`${username}@example.com`);
    // the bar's phone is a button and its drawer a dialog of that name, so the field is asked for as a text box
    await page.getByRole('textbox', { name: 'Phone' }).fill('+905551234567');
    await page.getByLabel('Role').selectOption({ label: 'Approver' });
    await page.getByLabel('Level').selectOption({ label: '2 Moderate' });
    await typeShownCode(page.locator('g-user-form'));
    await page.getByRole('button', { name: 'Add', exact: true }).click();
    await expect(page.getByRole('region', { name: 'User added' })).toContainText(username);

    await page.getByRole('button', { name: 'Log out' }).click();
    await expect(page).toHaveURL(/\/login$/);

    // the login page that follows lists them, among the approvers, and one click logs them in
    await page.getByRole('tab', { name: LOGIN_TABS.staff, exact: true }).click();
    await page.getByRole('tabpanel', { name: LOGIN_TABS.staff, exact: true }).getByRole('button', { name: personRow(name, 'Approver, level 2') }).click();
    await expect(page).toHaveURL(/\/approvals$/);
    await expect(page.locator('header.bar')).toContainText(name);
  } finally {
    await closeUser(request, username);
  }
});

test('a wrong password is refused', async ({ page }) => {
  await page.goto('/login');
  await page.getByLabel('Username', { exact: true }).fill('trader');
  await page.getByLabel('Password', { exact: true }).fill('not-the-password');
  await page.getByRole('button', { name: 'Log in', exact: true }).click();

  await expect(page.getByRole('alert')).toHaveText('Wrong username or password.');
  await expect(page).toHaveURL(/\/login$/);
});

test('each demo user lands on their own desk and can log out', async ({ page }) => {
  for (const [role, desk] of [['trader', 'My orders'], ['requester', 'My requests'], ['approver', 'Requests awaiting approval'], ['admin', 'Pending requests']] as const) {
    await logIn(page, role);
    await expect(page.getByRole('heading', { level: 1 })).toHaveText(desk);

    await page.getByRole('button', { name: 'Log out' }).click();
    await expect(page).toHaveURL(/\/login$/);
  }
});

test("another role's desk sends you back to your own", async ({ page }) => {
  await logIn(page, 'trader');
  await page.goto('/admin/audit');

  await expect(page).toHaveURL(/\/orders$/);
});

test("a requester who opens the trader's desk is sent back to their own", async ({ page }) => {
  await logIn(page, 'requester');
  await page.goto('/orders');

  await expect(page).toHaveURL(/\/my-requests$/);
});

test("a trader who opens the requester's desk is sent back to their own", async ({ page }) => {
  await logIn(page, 'trader');
  await page.goto('/my-requests');

  await expect(page).toHaveURL(/\/orders$/);
});

test('a session the server no longer accepts ends with a notice, and keeps the page it ended on', async ({ page }) => {
  await logIn(page, 'trader');
  await page.evaluate(() => sessionStorage.setItem('mlas.token', JSON.stringify('no.longer.valid')));
  await page.reload();

  // the login goes back to the page the session ended on
  await expect(page).toHaveURL(/\/login\?reason=expired&next=%2Forders$/);
  await expect(page.getByRole('alert')).toHaveText('Your session has ended. Log in again.');
});

test('the language choice changes the labels and is remembered', async ({ page }) => {
  await logIn(page, 'trader');
  await page.getByRole('button', { name: 'TR', exact: true }).click();
  await expect(page.getByRole('heading', { level: 1 })).toHaveText('Emirlerim');
  await expect(page.getByRole('button', { name: 'Emri gönder' })).toBeVisible();

  await page.reload();
  await expect(page.getByRole('heading', { level: 1 })).toHaveText('Emirlerim');
  await expect(page.locator('html')).toHaveAttribute('lang', 'tr');
});
