import type { Locator } from '@playwright/test';

import { DEMO_KEYS, DESKS, LOGIN_TABS, announcement, cleanUp, expect, liveStreamOpen, logIn, loginTab, openCodeField, openDesk, openMailbox, openPhone, quantity, systemRequest, test, type Announcement } from './support';

test.use({ viewport: { width: 390, height: 844 }, isMobile: true, hasTouch: true });

/** How far the page reaches past the screen's width; anything above zero scrolls sideways. */
const overflow = () => document.documentElement.scrollWidth - document.documentElement.clientWidth;

/** How far what a drawer holds reaches past its own width; anything above zero scrolls sideways inside it. */
const drawerOverflow = (drawer: Locator) => drawer.locator('.body').evaluate(body => body.scrollWidth - body.clientWidth);

for (const tab of Object.values(LOGIN_TABS)) {
  test(`the login page with the ${tab} tab fits a phone screen`, async ({ page }) => {
    await loginTab(page, tab);
    expect(await page.evaluate(overflow)).toBe(0);
  });
}

for (const [role, path] of DESKS) {
  test(`${path} fits a phone screen`, async ({ page }) => {
    await openDesk(page, role, path);
    expect(await page.evaluate(overflow)).toBe(0);
  });
}

test('/my-requests with a request in it fits a phone screen', async ({ page, request }) => {
  // a title with a long word that has no place to break
  const title = `Kulaklık indirimi %${quantity(100_000, 999_999)} yilbasi_kampanyasi_kulaklik_ses_urunleri_toplu_fiyat_degisikligi_2026`;
  const sent = await systemRequest(request, { level: 1, title });
  try {
    await logIn(page, 'requester');
    await expect(page.getByRole('region', { name: 'Requests awaiting approval' }).getByRole('listitem').filter({ hasText: title })).toBeVisible();
    expect(await page.evaluate(overflow)).toBe(0);
  } finally {
    await sent.cancel();
  }
});

test('a request that is not an order fits a phone screen', async ({ page, request }) => {
  // a long title and a value with no place to break, which a system may send as well as a short one
  const sent = await systemRequest(request, {
    level: 1,
    title: `Kulaklık indirimi %${quantity(100_000, 999_999)}: yılbaşı kampanyası kapsamında tüm ses ve kulaklık ürünlerinde geçerli`,
    details: {
      'Ürün grubu': 'Kulaklık',
      İndirim: '%20',
      'Kampanya sayfası': 'https://magaza.example.com/kampanyalar/yilbasi/ses-ve-kulaklik?kaynak=eposta&kampanya=yilbasi-indirimi-2026&grup=kulaklik'
    }
  });
  try {
    await logIn(page, 'approver');
    await page.goto(`/approvals/${sent.requestId}`);
    await expect(page.locator('g-request-facts')).toBeVisible();
    await expect(page.locator('g-decision-panel')).toBeVisible();
    expect(await page.evaluate(overflow)).toBe(0);
  } finally {
    await sent.cancel();
  }
});

test('a request open at the approver, with the one-time code field open, fits a phone screen', async ({ page, request }) => {
  // the code field, with the demo's code beside it, must wrap where the screen is narrow
  const sent = await announcement(request, 4);
  try {
    await openCodeField(page, sent.requestId);
    expect(await page.evaluate(overflow)).toBe(0);
  } finally {
    await sent.cancel();
  }
});

test('the mailbox, an e-mail open in it and the phone fit a phone screen', async ({ page, request }) => {
  // a title with a long word that has no place to break, which shows in the inbox, in the e-mail and on the phone
  const title = `Bakım duyurusu ${quantity(100_000, 999_999)} yilbasi_kampanyasi_kulaklik_ses_urunleri_toplu_fiyat_degisikligi_2026`;
  const sent = await systemRequest(request, { level: 4, title, key: DEMO_KEYS.announcement });
  try {
    await logIn(page, 'approver');
    // the bar, with the envelope and the phone beside the name, the language and the way out
    expect(await page.evaluate(overflow)).toBe(0);

    const mailbox = await openMailbox(page);
    const item = mailbox.locator('.mitem').filter({ hasText: title });
    await expect(item).toBeVisible();
    expect(await page.evaluate(overflow)).toBe(0);
    expect(await drawerOverflow(mailbox)).toBe(0);

    await item.click();
    await expect(mailbox.getByRole('link', { name: 'Open the request' })).toBeVisible();
    expect(await page.evaluate(overflow)).toBe(0);
    expect(await drawerOverflow(mailbox)).toBe(0);
    await mailbox.getByRole('button', { name: 'Close', exact: true }).click();

    const phone = await openPhone(page);
    // an SMS holds a shortened title, so its card is found by the request it opens
    await expect(phone.locator(`.ph-n[href="/approvals/${sent.requestId}"]`)).toBeVisible();
    expect(await page.evaluate(overflow)).toBe(0);
    expect(await drawerOverflow(phone)).toBe(0);
  } finally {
    await sent.cancel();
  }
});

test('a toast leaves the decision dock free', async ({ page, request }) => {
  // the approver has a request open, with its decision stuck to the bottom of the screen, when another one arrives
  await logIn(page, 'approver');
  // the stream is proved open on the queue, with a probe: a toast comes from a live event alone. A page opened afresh would
  // open a stream of its own, so the probe is the request that is opened, from the queue, in the app: with the keyboard,
  // as its own toast may be over its row
  const open = await liveStreamOpen(request, page.getByRole('region', { name: 'Requests awaiting approval' }));
  let arrived: Announcement | undefined;
  try {
    await page.getByRole('region', { name: 'Requests awaiting approval' }).locator('tbody tr').filter({ hasText: open.title })
      .getByRole('button', { name: open.title }).press('Enter');
    await expect(page).toHaveURL(new RegExp(`/approvals/${open.requestId}$`));
    const approve = page.locator('g-decision-panel').getByRole('button', { name: 'Approve', exact: true });
    await expect(approve).toBeVisible();

    arrived = await announcement(request, 4);
    // the probe's toast is another one: the toast is found by the title of the request that arrived
    const toast = page.locator('g-toasts .toast').filter({ hasText: `New request: ${arrived.title}` });
    await expect(toast).toBeVisible();

    // on a phone it is at the top, under the bar, and the dock keeps the bottom
    const bar = (await page.locator('header.bar').boundingBox())!;
    const toastBox = (await toast.boundingBox())!;
    const buttonBox = (await approve.boundingBox())!;
    expect(toastBox.y).toBeGreaterThanOrEqual(bar.y + bar.height);
    expect(toastBox.y + toastBox.height).toBeLessThan(buttonBox.y);
    await expect(approve).toBeInViewport({ ratio: 1 });
  } finally {
    await cleanUp(() => open.cancel(), () => arrived?.cancel());
  }
});
