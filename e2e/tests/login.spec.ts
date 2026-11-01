import { expect, test } from '@playwright/test';

import { logIn } from './support';

test('a wrong password is refused', async ({ page }) => {
  await page.goto('/login');
  await page.getByLabel('Username', { exact: true }).fill('trader');
  await page.getByLabel('Password', { exact: true }).fill('not-the-password');
  await page.getByRole('button', { name: 'Log in', exact: true }).click();

  await expect(page.getByRole('alert')).toHaveText('Wrong username or password.');
  await expect(page).toHaveURL(/\/login$/);
});

test('each demo user lands on their own desk and can log out', async ({ page }) => {
  for (const [role, desk] of [['trader', 'My orders'], ['approver', 'Requests awaiting approval'], ['admin', 'Pending requests']] as const) {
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

test('a session the server no longer accepts ends with a notice', async ({ page }) => {
  await logIn(page, 'trader');
  await page.evaluate(() => sessionStorage.setItem('mlas.token', JSON.stringify('no.longer.valid')));
  await page.reload();

  await expect(page).toHaveURL(/\/login\?reason=expired$/);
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
