import { execFileSync } from 'node:child_process';
import { mkdirSync, writeFileSync } from 'node:fs';
import path from 'node:path';
import { expect, test, type APIRequestContext, type Browser, type Page } from '@playwright/test';
import { typeNumber } from '../tests/support';

/**
 * The README's screenshots and the GIF at its top, in English (docs/images) and in Turkish (docs/images/tr), taken
 * from the running stack. Orders are placed and approved on the way, so take them on demo data that can be spared.
 */

const IMAGES = path.join(__dirname, '..', '..', 'docs', 'images');
const LANGUAGES = [['en', IMAGES], ['tr', path.join(IMAGES, 'tr')]] as const;
const DESKTOP = { width: 1440, height: 900 };
const PHONE = { width: 390, height: 844 };

/** The demo button of each role carries the person's name in either language. */
const PERSON = { trader: 'Deniz Yılmaz', approver: 'Elif Demir', admin: 'Umut Aydın' };
type Role = keyof typeof PERSON;

const DECISION = {
  en: { approve: 'Approve', confirm: 'Confirm approval', waiting: 'Waiting for the other approvers.' },
  tr: { approve: 'Onayla', confirm: 'Onayı tamamla', waiting: 'Diğer onaycıların kararı bekleniyor.' }
};

test('README screenshots', async ({ browser, baseURL, request }) => {
  test.setTimeout(180_000);
  const thyao = await place(request, 'trader', { symbol: 'THYAO', side: 'BUY', quantity: 1000, price: 60 });
  const sise = await place(request, 'trader', { symbol: 'SISE', side: 'BUY', quantity: 40, price: 101.25 });
  const garan = await place(request, 'trader2', { symbol: 'GARAN', side: 'SELL', quantity: 300, price: 130 });

  for (const [lang, folder] of LANGUAGES) {
    const shot = (page: Page, name: string) => save(page, path.join(folder, name));
    await shot(await open(browser, baseURL!, 'trader', lang, '/orders'), 'trader-dashboard.png');
    await shot(await open(browser, baseURL!, 'approver', lang, '/approvals'), 'approver-inbox.png');
    await shot(await open(browser, baseURL!, 'admin', lang, '/admin'), 'admin-pending.png');
    const phone = await open(browser, baseURL!, 'approver', lang, '/approvals', PHONE);
    await phone.locator('tbody tr').filter({ hasText: 'THYAO' }).first().click();
    await expect(phone.getByText('THYAO').first()).toBeVisible();
    // the first screen only: below it the phone page is empty
    await save(phone, path.join(folder, 'approver-phone.png'), false);
  }

  // A level 3 order needs two approvals. In each language the approver approves one in the web app, and the receipt
  // shows it waiting for the second.
  const asels = await place(request, 'trader', { symbol: 'ASELS', side: 'BUY', quantity: 500, price: 120 });
  for (const [[lang, folder], symbol] of [[LANGUAGES[0], 'THYAO'], [LANGUAGES[1], 'ASELS']] as const) {
    const desk = await open(browser, baseURL!, 'approver', lang, '/approvals');
    await desk.getByRole('button', { name: new RegExp(`^${symbol}`) }).first().click();
    const panel = desk.locator('g-decision-panel');
    await panel.getByRole('button', { name: DECISION[lang].approve, exact: true }).click();
    await panel.getByRole('button', { name: DECISION[lang].confirm }).click();
    await expect(panel.getByText(DECISION[lang].waiting)).toBeVisible();
    await save(desk, path.join(folder, 'approval-detail.png'));
  }

  await decide(request, 'approver4', thyao);
  await decide(request, 'approver4', asels);
  await decide(request, 'approver5', sise);
  await decide(request, 'approver5', garan);
  for (const order of [thyao, asels, sise, garan]) {
    await expect.poll(() => status(request, order), { timeout: 20_000 }).toBe('EXECUTED');
  }
  for (const [lang, folder] of LANGUAGES) {
    const trail = await open(browser, baseURL!, 'admin', lang, '/admin/audit');
    await expect(trail.getByText(lang === 'en' ? 'Verified' : 'Doğrulandı')).toBeVisible();
    await save(trail, path.join(folder, 'audit-trail.png'));
  }
});

/** Logs in as the role with its demo button, in the given language, and opens the page once its data is on screen. */
async function open(browser: Browser, baseURL: string, role: Role, lang: string, page: string, viewport = DESKTOP): Promise<Page> {
  const context = await browser.newContext({ baseURL, viewport, deviceScaleFactor: viewport === PHONE ? 2 : 1 });
  await context.addInitScript(language => localStorage.setItem('mlas.lang', language), lang);
  const tab = await context.newPage();
  await tab.goto('/login');
  await tab.getByRole('button', { name: new RegExp(PERSON[role]) }).click();
  await tab.waitForURL(url => !url.pathname.endsWith('/login'));
  await tab.goto(page);
  await expect(tab.locator('tbody tr, .rows li, .empty').first()).toBeVisible();
  return tab;
}

async function save(page: Page, file: string, fullPage = true): Promise<void> {
  // fonts and the live stream's first reload settle within a moment
  await page.waitForTimeout(1_000);
  await page.screenshot({ path: file, fullPage, animations: 'disabled' });
  await page.context().close();
}

type Order = { id: string; trader: string };

async function place(api: APIRequestContext, trader: string, order: object): Promise<Order> {
  const response = await api.post('/api/orders', { headers: await bearer(api, trader), data: order });
  expect(response.status()).toBe(201);
  return { id: (await response.json()).id, trader };
}

async function decide(api: APIRequestContext, approver: string, order: Order): Promise<void> {
  const headers = await bearer(api, approver);
  const pending: { id: string; subject: { id: string } }[] = await (await api.get('/api/approvals/pending', { headers })).json();
  const request = pending.find(candidate => candidate.subject.id === order.id)!;
  expect((await api.post(`/api/approvals/${request.id}/approve`, { headers, data: {} })).ok()).toBe(true);
}

async function status(api: APIRequestContext, order: Order): Promise<string> {
  return (await (await api.get(`/api/orders/${order.id}`, { headers: await bearer(api, order.trader) })).json()).status;
}

async function bearer(api: APIRequestContext, username: string): Promise<Record<string, string>> {
  const login = await api.post('/api/auth/login', { data: { username, password: 'demo' } });
  return { Authorization: `Bearer ${(await login.json()).accessToken}` };
}

/**
 * The GIF: the trader's phone and the approver's side by side, as an order goes from one to the other. It is drawn at
 * twice the pixel density and shown at half that size, so it stays sharp on high-density screens.
 */
const GIF = { phone: { width: 390, height: 760 }, side: 28, top: 62, bottom: 24, gap: 40, fps: 15, scale: 2 };
const FRAME = { width: GIF.phone.width + 2, height: GIF.phone.height + 2 };
const CANVAS = { width: 2 * GIF.side + 2 * FRAME.width + GIF.gap, height: GIF.top + FRAME.height + GIF.bottom };
/** The left edge of each phone's frame. */
const FRAMES = [GIF.side, GIF.side + FRAME.width + GIF.gap];

const DEMO = {
  en: {
    order: { symbol: 'AKBNK', quantity: 150, price: 58.4 }, money: 'en-GB', labels: ['Trader', 'Approver'],
    form: 'New order', symbol: 'Symbol', quantity: 'Quantity', price: /^Price/, send: 'Send order', queue: 'Requests awaiting approval',
    pending: 'Orders awaiting approval', history: 'Order history', executed: 'Executed'
  },
  tr: {
    order: { symbol: 'AKBNK', quantity: 120, price: 58.4 }, money: 'tr-TR', labels: ['Yatırımcı', 'Onaycı'],
    form: 'Yeni emir', symbol: 'Sembol', quantity: 'Adet', price: /^Fiyat/, send: 'Emri gönder', queue: 'Onay bekleyen talepler',
    pending: 'Onay bekleyen emirler', history: 'Emir geçmişi', executed: 'Gerçekleşti'
  }
};

test('README demo GIF', async ({ browser, baseURL }) => {
  test.skip(!hasFfmpeg(), 'the GIF is made with ffmpeg');
  test.setTimeout(240_000);
  for (const [lang, folder] of LANGUAGES) {
    await recordDemo(browser, baseURL!, lang, path.join(folder, 'demo.gif'));
  }
});

/** Films both phones at once, from just before the trader sends the order to a moment after it is executed. */
async function recordDemo(browser: Browser, baseURL: string, lang: keyof typeof DEMO, file: string): Promise<void> {
  const text = DEMO[lang];
  const amount = new Intl.NumberFormat(text.money, { style: 'currency', currency: 'TRY', currencyDisplay: 'narrowSymbol' })
    .format(text.order.quantity * text.order.price);
  const trader = await phone(browser, baseURL, 'trader', lang);
  const approver = await phone(browser, baseURL, 'approver', lang);

  const form = trader.getByRole('region', { name: text.form });
  await form.getByLabel(text.symbol).fill(text.order.symbol);
  await typeNumber(form.getByLabel(text.quantity), text.order.quantity);
  // with the decimal separator of the interface's language
  await typeNumber(form.getByLabel(text.price), text.order.price.toLocaleString(text.money));
  await expect(form.locator('g-amount-block .amt')).toHaveText(amount);
  await trader.evaluate(() => scrollTo(0, 0));
  // fonts and the first reload after the live stream opens settle
  await pause(1_500);

  // the history is a list on a phone; an earlier run may have left the same order in it
  const executed = trader.getByRole('region', { name: text.history }).locator('tbody tr, .rows li')
    .filter({ hasText: amount }).filter({ hasText: text.executed });
  const executedBefore = await executed.count();

  const films = [film(trader), film(approver)];
  const start = Date.now();
  await pause(1_500);
  await form.getByRole('button', { name: text.send }).tap();
  const request = approver.getByRole('region', { name: text.queue }).locator('tbody tr').filter({ hasText: amount });
  await expect(request).toBeVisible();
  await pause(900);
  await trader.getByRole('region', { name: text.pending })
    .evaluate(region => scrollTo({ top: region.getBoundingClientRect().top + scrollY - 12, behavior: 'smooth' }));
  await pause(900);
  await request.tap();
  // time to see who is asking
  await pause(2_000);
  await approver.getByRole('button', { name: DECISION[lang].approve, exact: true }).tap();
  await pause(900);
  await approver.getByRole('button', { name: DECISION[lang].confirm }).tap();
  await expect(executed).toHaveCount(executedBefore + 1);
  await pause(3_000);
  const end = Date.now();
  await trader.context().close();
  await approver.context().close();

  const work = test.info().outputPath(`demo-${lang}`);
  const background = path.join(work, 'background.png');
  await paintBackground(browser, baseURL, text.labels, background);
  const [left, right] = films.map((frames, i) => cut(frames, start, end, path.join(work, String(i))));
  execFileSync('ffmpeg', [
    '-y', '-loglevel', 'error',
    // the background repeats only as long as the films last; the palette is made once the whole GIF is in
    '-loop', '1', '-framerate', String(GIF.fps), '-t', ((end - start) / 1000).toFixed(2), '-i', background,
    '-f', 'concat', '-safe', '0', '-i', left,
    '-f', 'concat', '-safe', '0', '-i', right,
    '-filter_complex', [
      `[0:v][1:v]overlay=${(FRAMES[0] + 1) * GIF.scale}:${(GIF.top + 1) * GIF.scale}[left]`,
      `[left][2:v]overlay=${(FRAMES[1] + 1) * GIF.scale}:${(GIF.top + 1) * GIF.scale},split[a][b]`,
      '[a]palettegen[palette]',
      '[b][palette]paletteuse=dither=none:diff_mode=rectangle'
    ].join(';'),
    '-loop', '0', file
  ]);
}

/** A phone logged in as the role, in the language, with each touch shown. */
async function phone(browser: Browser, baseURL: string, role: Role, lang: string): Promise<Page> {
  const context = await browser.newContext({ baseURL, viewport: GIF.phone, deviceScaleFactor: GIF.scale, isMobile: true, hasTouch: true });
  await context.addInitScript(language => localStorage.setItem('mlas.lang', language), lang);
  await context.addInitScript(showTouches);
  const page = await context.newPage();
  // the order and the decision reach the other phone over the live stream, so it has to be open
  const live = page.waitForResponse(response => response.url().endsWith('/api/live'));
  await page.goto('/login');
  await page.getByRole('button', { name: new RegExp(PERSON[role]) }).tap();
  await page.waitForURL(url => !url.pathname.endsWith('/login'));
  await live;
  return page;
}

type Frame = { at: number; png: Buffer };

/**
 * Takes the page's screen over and over until the page closes, with the moment each was taken. Chrome's screencast
 * would send more frames, but at one pixel per CSS pixel whatever the density.
 */
function film(page: Page): Frame[] {
  const frames: Frame[] = [];
  void (async () => {
    while (!page.isClosed()) {
      const asked = Date.now();
      const png = await page.screenshot().catch(() => null);
      // the screen is caught somewhere between the asking and the answer
      if (png) frames.push({ at: (asked + Date.now()) / 2, png });
    }
  })();
  return frames;
}

/** Writes the frames on screen between start and end, and a list that gives ffmpeg the time each one stays. */
function cut(frames: Frame[], start: number, end: number, dir: string): string {
  mkdirSync(dir, { recursive: true });
  const shown = frames.slice(Math.max(0, frames.filter(frame => frame.at <= start).length - 1)).filter(frame => frame.at < end);
  const list: string[] = [];
  shown.forEach((frame, i) => {
    const png = path.join(dir, `${i}.png`);
    writeFileSync(png, frame.png);
    const from = i === 0 ? start : frame.at;
    const until = i + 1 < shown.length ? shown[i + 1].at : end;
    list.push(`file '${png}'`, `duration ${((until - from) / 1000).toFixed(3)}`);
  });
  // ffmpeg holds the last frame for its duration only when it is listed once more
  list.push(list[list.length - 2]);
  const file = path.join(dir, 'frames.txt');
  writeFileSync(file, list.join('\n'));
  return file;
}

/** A film shows no finger, so each touch leaves a ring that fades. Runs in the page. */
function showTouches() {
  addEventListener('pointerdown', event => {
    const ring = document.createElement('div');
    ring.style.cssText = `position: fixed; left: ${event.clientX - 22}px; top: ${event.clientY - 22}px; width: 44px;
      height: 44px; border-radius: 50%; background: rgb(31 79 163 / .25); border: 2px solid rgb(31 79 163 / .6);
      pointer-events: none; z-index: 2147483647`;
    document.documentElement.append(ring);
    const fade = [{ transform: 'scale(.6)' }, { transform: 'scale(1)', opacity: 1, offset: .3 }, { transform: 'scale(1.2)', opacity: 0 }];
    ring.animate(fade, { duration: 700 }).finished.then(() => ring.remove());
  }, true);
}

/** The still part of the GIF: the paper, and a label and a frame for each phone, in the app's own fonts and colours. */
async function paintBackground(browser: Browser, baseURL: string, labels: string[], file: string): Promise<void> {
  const page = await browser.newPage({ baseURL, viewport: CANVAS, deviceScaleFactor: GIF.scale });
  await page.goto('/login');
  await page.evaluate(({ labels, frames, gif, frame }) => {
    const canvas = document.createElement('div');
    canvas.style.cssText = 'position: fixed; inset: 0; z-index: 2147483647; background: var(--g-paper); color: var(--g-ink); font-family: var(--g-font)';
    labels.forEach((label, i) => {
      const name = document.createElement('div');
      name.textContent = label;
      name.style.cssText = `position: absolute; left: ${frames[i]}px; top: ${gif.top - 34}px; font-size: 17px; font-weight: 600`;
      const border = document.createElement('div');
      border.style.cssText = `position: absolute; left: ${frames[i]}px; top: ${gif.top}px; width: ${frame.width}px;
        height: ${frame.height}px; box-sizing: border-box; border: 1px solid var(--g-rule)`;
      canvas.append(name, border);
    });
    document.body.append(canvas);
  }, { labels, frames: FRAMES, gif: GIF, frame: FRAME });
  await page.evaluate(() => document.fonts.ready);
  await page.screenshot({ path: file });
  await page.close();
}

function hasFfmpeg(): boolean {
  try {
    execFileSync('ffmpeg', ['-version'], { stdio: 'ignore' });
    return true;
  } catch {
    return false;
  }
}

const pause = (ms: number) => new Promise(resolve => setTimeout(resolve, ms));
