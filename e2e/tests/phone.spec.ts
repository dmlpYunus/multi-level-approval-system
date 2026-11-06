import { DESKS, announcement, expect, logIn, openDesk, quantity, systemRequest, test } from './support';

test.use({ viewport: { width: 390, height: 844 }, isMobile: true, hasTouch: true });

/** How far the page reaches past the screen's width; anything above zero scrolls sideways. */
const overflow = () => document.documentElement.scrollWidth - document.documentElement.clientWidth;

test('the login page fits a phone screen', async ({ page }) => {
  await page.goto('/login');
  expect(await page.evaluate(overflow)).toBe(0);
});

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
    await logIn(page, 'approver');
    await page.goto(`/approvals/${sent.requestId}`);
    const panel = page.locator('g-decision-panel');
    await panel.getByRole('button', { name: 'Approve', exact: true }).click();
    await expect(panel.getByLabel('One-time code')).toBeVisible();
    await expect(panel.locator('g-code-field .demo')).toBeVisible();
    expect(await page.evaluate(overflow)).toBe(0);
  } finally {
    await sent.cancel();
  }
});
