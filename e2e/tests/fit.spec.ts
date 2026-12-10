import { randomUUID } from 'node:crypto';

import type { Locator } from '@playwright/test';

import { addAdmin, addUser, announcement, approveAs, closeUser, expect, logInAs, pendingOrder, test } from './support';

/** The widths a desk is checked at: a wide window and the narrowest one the tables are made for. */
const DESK_WIDTHS = [1440, 1280];

/** Whether a cell or a button shows all it holds: nothing of it is cut off by its own box. */
const whole = (cell: Locator) => cell.evaluate(element => element.scrollWidth <= element.clientWidth);

/** How far the page reaches past the screen's width; anything above zero scrolls sideways. */
const overflow = () => document.documentElement.scrollWidth - document.documentElement.clientWidth;

for (const role of ['TRADER', 'REQUESTER'] as const) {
  test(`a name of forty characters wraps in the bar of a ${role.toLowerCase()}, and Log out stays on a phone screen`, async ({ page, request }) => {
    const username = `e2e.${randomUUID().slice(0, 8)}`;
    const name = 'Muhammed Abdurrahman Karaoglanoglu-Yavuz';
    expect(name).toHaveLength(40);
    try {
      await addUser(request, username, name, role);
      await page.setViewportSize({ width: 390, height: 844 });
      await logInAs(page, username);
      const out = page.getByRole('button', { name: 'Log out' });
      await expect(out).toBeVisible();
      expect(await page.evaluate(overflow)).toBe(0);
      const box = (await out.boundingBox())!;
      expect(box.x + box.width).toBeLessThanOrEqual(390);
    } finally {
      await closeUser(request, username);
    }
  });
}

test('the role stands under a long name in the bar of a trader on a phone screen', async ({ page, request }) => {
  const username = `e2e.${randomUUID().slice(0, 8)}`;
  try {
    await addUser(request, username, 'Muhammed Abdurrahman Karaoglanoglu-Yavuz', 'TRADER');
    await page.setViewportSize({ width: 390, height: 844 });
    await logInAs(page, username);
    const name = (await page.locator('.who b').boundingBox())!;
    const role = (await page.locator('.who small').boundingBox())!;
    expect(role.y).toBeGreaterThanOrEqual(name.y + name.height - 1);
  } finally {
    await closeUser(request, username);
  }
});

for (const lang of ['tr', 'en']) {
  test(`a question with the admin's code fits the actions column of the users table in ${lang}`, async ({ admin, request }) => {
    test.setTimeout(90_000);
    const username = `e2e.${randomUUID().slice(0, 8)}`;
    try {
      await addAdmin(request, username);
      // the demo has no Reset password or Reset code; opening a closed admin's account again asks for the code in the same place
      await closeUser(request, username);
      await admin.setViewportSize({ width: 1280, height: 900 });
      await admin.evaluate(l => localStorage.setItem('mlas.lang', l), lang);
      await admin.reload();
      await admin.getByRole('link', { name: lang === 'tr' ? 'Kullanıcılar' : 'Users', exact: true }).click();
      const row = admin.locator('tbody tr').filter({ hasText: username });
      await row.getByRole('button', { name: new RegExp('^(Reopen|Yeniden aç)') }).click();
      const cell = row.locator('td').last();
      await expect(cell.locator('g-code-field')).toBeVisible();
      expect(await whole(cell)).toBe(true);
      const host = (await cell.boundingBox())!;
      for (const part of await cell.locator('button, input').all()) {
        const box = (await part.boundingBox())!;
        expect(box.x + box.width).toBeLessThanOrEqual(host.x + host.width);
      }
    } finally {
      await closeUser(request, username);
    }
  });
}

for (const width of DESK_WIDTHS) {
  test(`the question of cancelling an order shows both its buttons whole at ${width} pixels, with no sideways scroll`, async ({ trader, request }) => {
    const order = await pendingOrder(request);
    try {
      await trader.setViewportSize({ width, height: 900 });
      const panel = trader.getByRole('region', { name: 'Orders awaiting approval' });
      await panel.getByRole('button', { name: /^Cancel/ }).first().click();
      const pair = panel.locator('.confirm').first();
      await expect(pair.getByRole('button', { name: 'Back' })).toBeVisible();
      expect(await whole(panel.locator('.p-datatable-table-container'))).toBe(true);
      for (const button of await pair.getByRole('button').all()) expect(await whole(button)).toBe(true);
      expect(await whole(pair.locator('xpath=ancestor::td'))).toBe(true);
      expect(await trader.evaluate(overflow)).toBe(0);
    } finally {
      await order.cancelIfWaiting();
    }
  });
}

test('the e-mail column of the users table has the width that is free', async ({ admin }) => {
  await admin.setViewportSize({ width: 1440, height: 900 });
  await admin.getByRole('link', { name: 'Users', exact: true }).click();
  const email = admin.getByRole('columnheader', { name: 'Email' });
  await expect(email).toBeVisible();
  expect((await email.boundingBox())!.width).toBeGreaterThan(250);
  for (const cell of await admin.locator('tbody td:nth-child(5)').all()) expect(await whole(cell)).toBe(true);
});

test('the decisions table shows the name of a type whole', async ({ approver, request }) => {
  const sent = await announcement(request, 1);
  try {
    await approveAs(request, 'approver5', sent.requestId);
    await approver.setViewportSize({ width: 1280, height: 900 });
    await approver.getByRole('link', { name: 'Decision history', exact: true }).click();
    const row = approver.locator('tbody tr').filter({ hasText: sent.title }).first();
    await expect(row).toBeVisible();
    await expect(row.locator('td').first()).toHaveText('Mass announcement');
    expect(await whole(row.locator('td').first())).toBe(true);
  } finally {
    await sent.cancel();
  }
});

test('the columns of the requester\'s desk are sized to what they hold', async ({ requester, request }) => {
  const sent = await announcement(request, 1);
  try {
    await requester.setViewportSize({ width: 1440, height: 900 });
    const panel = requester.getByRole('region', { name: 'Requests awaiting approval' });
    const row = panel.locator('tbody tr').filter({ hasText: sent.title });
    await expect(row).toBeVisible();
    const widths = await panel.locator('thead th').evaluateAll(heads => heads.map(head => head.getBoundingClientRect().width));
    // the title takes what is left; the type, the status and the time take what they need, and show whole
    expect(widths[0]).toBeGreaterThan(2 * Math.max(...widths.slice(1)));
    for (const cell of await row.locator('td').all()) expect(await whole(cell)).toBe(true);
  } finally {
    await sent.cancel();
  }
});

for (const lang of ['tr', 'en']) {
  for (const width of DESK_WIDTHS) {
    test(`the pending table shows the biggest amount and a five-letter symbol on the sell side whole at ${width} pixels in ${lang}`, async ({ trader, request }) => {
      const big = await pendingOrder(request, { symbol: 'THYAO', side: 'SELL', quantity: 100_000, price: 125 });
      try {
        await trader.setViewportSize({ width, height: 900 });
        await trader.evaluate(l => localStorage.setItem('mlas.lang', l), lang);
        await trader.reload();
        const row = trader.locator('p-table tbody tr').filter({ hasText: 'THYAO' }).first();
        // the selected row is the bold one, which is the widest
        await row.locator('.g-pick').click();
        await expect(row).toHaveClass(/is-current/);
        expect(big.amount).toBe('₺12,500,000.00');
        for (const cell of await row.locator('td').all()) expect(await whole(cell)).toBe(true);
        expect(await whole(trader.locator('.p-datatable-table-container').first())).toBe(true);
        expect(await trader.evaluate(overflow)).toBe(0);
      } finally {
        await big.cancelIfWaiting();
      }
    });
  }
}
