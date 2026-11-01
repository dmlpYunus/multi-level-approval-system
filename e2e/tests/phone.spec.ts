import { DESKS, expect, openDesk, test } from './support';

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
