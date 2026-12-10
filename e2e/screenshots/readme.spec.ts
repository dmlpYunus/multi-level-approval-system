import { execFileSync } from 'node:child_process';
import { mkdirSync, statSync, writeFileSync } from 'node:fs';
import path from 'node:path';
import { expect, test, type APIRequestContext, type Browser, type Locator, type Page } from '@playwright/test';
import { SAMPLES, bearer, loginTab, personRow, pickRequest, typeNumber } from '../tests/support';

/**
 * The README's screenshots and the GIF at its top, in English (docs/images) and in Turkish (docs/images/tr), taken
 * from the running stack. Orders are placed and approved on the way, so take them on demo data that can be spared.
 *
 * Take them on a fresh stack, within ten minutes of its start: the request card is the announcement system's first
 * sample, which the stack sends at its start and which waits ten minutes for its approvers, as level 5 does.
 */

const IMAGES = path.join(__dirname, '..', '..', 'docs', 'images');
const LANGUAGES = [['en', IMAGES], ['tr', path.join(IMAGES, 'tr')]] as const;
type Lang = (typeof LANGUAGES)[number][0];
const DESKTOP = { width: 1440, height: 900 };
const PHONE = { width: 390, height: 844 };
/** Every image is taken at twice the pixel density, so that it stays sharp on high-density screens and opened on its own. */
const SCALE = 2;

/** The demo people the images are taken as: the tab of the login page each one is on, and their name, which their row starts with. */
const PERSON = {
  trader: { tab: 'users', name: 'Deniz Yılmaz' },
  trader2: { tab: 'users', name: 'Selin Arslan' },
  approver3: { tab: 'staff', name: 'Zeynep Çelik' },
  approver4: { tab: 'staff', name: 'Mert Kaya' },
  approver5: { tab: 'staff', name: 'Elif Demir' },
  approver5b: { tab: 'staff', name: 'Murat Şen' },
  approver5c: { tab: 'staff', name: 'Leyla Koç' },
  admin: { tab: 'staff', name: 'Umut Aydın' }
} as const;
type Person = keyof typeof PERSON;

/** What the screens say in each language, where a step looks for it. */
const TEXT = {
  en: {
    tabs: { users: 'Users', staff: 'Approvers and admins' },
    queue: 'Requests awaiting approval', adminPending: 'Pending requests', mailbox: 'Mailbox', phone: 'Phone',
    approve: 'Approve', confirm: 'Confirm approval', waiting: 'Waiting for the other approvers.', code: 'One-time code',
    verified: 'Verified', open: 'Open'
  },
  tr: {
    tabs: { users: 'Kullanıcı', staff: 'Onaycı / yönetici' },
    queue: 'Onay bekleyen talepler', adminPending: 'Bekleyen talepler', mailbox: 'E-posta kutusu', phone: 'Telefon',
    approve: 'Onayla', confirm: 'Onayı tamamla', waiting: 'Diğer onaycıların kararı bekleniyor.', code: 'Doğrulama kodu',
    verified: 'Doğrulandı', open: 'Aç'
  }
};

test('README screenshots', async ({ browser, baseURL, request }) => {
  test.setTimeout(300_000);
  const base = baseURL!;
  // the announcement system's first sample, for the request card, the code field, the mail and the SMS
  const notice = await waitingSample(request, SAMPLES.announcement[0]);
  // the one order of approver5's queue, beside the two samples
  const asels = await place(request, 'trader', { symbol: 'ASELS', side: 'BUY', quantity: 500, price: 120 });

  for (const [lang, folder] of LANGUAGES) {
    const text = TEXT[lang];
    const file = (name: string) => path.join(folder, name);

    const login = await visit(browser, base, lang);
    await loginTab(login, text.tabs.staff);
    await save(login, file('login.png'));

    // the queue holds an order, an announcement and a price change; the order is the one open below it, with the trader's past orders
    const queue = await open(browser, base, 'approver5', lang, '/approvals');
    await pickRequest(queueRow(queue, lang, 'ASELS').getByRole('button'));
    await save(queue, file('approver-queue.png'));

    // the announcement's card, and the step its approval asks for, with the code field and the demo's code beside it, both
    // cropped from the desk
    const desk = await open(browser, base, 'approver5', lang, '/approvals');
    await pickRequest(queueRow(desk, lang, SAMPLES.announcement[0]).getByRole('button'));
    await expect(desk.locator('g-request-facts').getByRole('heading', { name: SAMPLES.announcement[0] })).toBeVisible();
    const card = desk.locator('g-request-spread .spread > .leaf');
    await settle(desk);
    // a non-order's card is one column that runs the width of the desk; its content ends well before, so the picture stops there
    await card.scrollIntoViewIfNeeded();
    const cardBox = (await card.boundingBox())!;
    const scrolled = await desk.evaluate(() => ({ x: scrollX, y: scrollY }));
    await desk.screenshot({
      path: file('request-card.png'), fullPage: true, animations: 'disabled',
      clip: { x: cardBox.x + scrolled.x, y: cardBox.y + scrolled.y, width: Math.min(cardBox.width, 800), height: cardBox.height }
    });
    const panel = desk.locator('g-decision-panel');
    await panel.getByRole('button', { name: text.approve, exact: true }).click();
    await expect(panel.getByLabel(text.code)).toBeVisible();
    await expect(panel.locator('g-code-field .demo')).toHaveText(/\d{3} \d{3}/);
    // the step fades in
    await expect(panel.getByRole('group')).toHaveCSS('opacity', '1');
    await saveAround(panel, file('code-field.png'));

    // the test mailbox with the announcement's e-mail open, and the test phone with its SMS
    const mail = await open(browser, base, 'approver5', lang, '/approvals');
    const mailbox = await drawer(mail, text.mailbox);
    await mailbox.locator('.mitem').filter({ hasText: SAMPLES.announcement[0] }).click();
    await expect(mailbox.getByRole('heading', { level: 3 })).toContainText(SAMPLES.announcement[0]);
    await save(mail, file('mailbox.png'), false);
    const sms = await open(browser, base, 'approver5', lang, '/approvals');
    await expect((await drawer(sms, text.phone)).locator(`.ph-n[href="/approvals/${notice}"]`)).toBeVisible();
    await save(sms, file('phone-sms.png'), false);
  }

  const sise = await place(request, 'trader', { symbol: 'SISE', side: 'BUY', quantity: 40, price: 101.25 });
  const garan = await place(request, 'trader2', { symbol: 'GARAN', side: 'SELL', quantity: 300, price: 130 });
  const aselsRequest = await requestOf(request, asels);
  for (const [lang, folder] of LANGUAGES) {
    const file = (name: string) => path.join(folder, name);
    await save(await open(browser, base, 'trader', lang, '/orders'), file('trader-dashboard.png'));

    // the admin has the order open, with its eligible approvers and their votes
    const pending = await open(browser, base, 'admin', lang, '/admin');
    await pickRequest(pending.getByRole('region', { name: TEXT[lang].adminPending }).locator('tbody tr').filter({ hasText: 'ASELS' }).getByRole('button'));
    await save(pending, file('admin-pending.png'));

    const phone = await open(browser, base, 'approver5', lang, `/approvals/${aselsRequest}`, { viewport: PHONE });
    await expect(phone.locator('g-decision-panel')).toBeVisible();
    await expect(phone.getByText('ASELS').first()).toBeVisible();
    // the first screen only: below it the phone page is empty
    await save(phone, file('approver-phone.png'), false);

    for (const page of ['users', 'systems', 'policies']) {
      await save(await open(browser, base, 'admin', lang, `/admin/${page}`), file(`admin-${page}.png`));
    }
  }

  // A level 3 order needs two approvals. In each language the approver approves one in the web app, and the receipt
  // shows it waiting for the second.
  const eregl = await place(request, 'trader', { symbol: 'EREGL', side: 'BUY', quantity: 1200, price: 50 });
  for (const [[lang, folder], symbol] of [[LANGUAGES[0], 'ASELS'], [LANGUAGES[1], 'EREGL']] as const) {
    const desk = await open(browser, base, 'approver5', lang, '/approvals');
    await pickRequest(queueRow(desk, lang, symbol).getByRole('button'));
    const panel = desk.locator('g-decision-panel');
    await panel.getByRole('button', { name: TEXT[lang].approve, exact: true }).click();
    await panel.getByRole('button', { name: TEXT[lang].confirm }).click();
    await expect(panel.getByText(TEXT[lang].waiting)).toBeVisible();
    await save(desk, path.join(folder, 'approval-detail.png'));
  }

  await decide(request, 'approver4', asels);
  await decide(request, 'approver4', eregl);
  await decide(request, 'approver5', sise);
  await decide(request, 'approver5', garan);
  for (const order of [asels, eregl, sise, garan]) {
    await expect.poll(() => status(request, order), { timeout: 20_000 }).toBe('EXECUTED');
  }
  for (const [lang, folder] of LANGUAGES) {
    const trail = await open(browser, base, 'admin', lang, '/admin/audit');
    await expect(trail.getByText(TEXT[lang].verified)).toBeVisible();
    await save(trail, path.join(folder, 'audit-trail.png'));
  }
});

/** A page of the login, in the given language, with nobody logged in. */
async function visit(browser: Browser, baseURL: string, lang: Lang): Promise<Page> {
  const context = await browser.newContext({ baseURL, viewport: DESKTOP, deviceScaleFactor: SCALE });
  await context.addInitScript(language => localStorage.setItem('mlas.lang', language), lang);
  return context.newPage();
}

/**
 * Logs in as the person, from their tab of the login page and their row, in the given language, and opens the page once
 * its data is on screen.
 */
async function open(browser: Browser, baseURL: string, who: Person, lang: Lang, address: string,
  { viewport = DESKTOP } = {}): Promise<Page> {
  const context = await browser.newContext({ baseURL, viewport, deviceScaleFactor: SCALE });
  await context.addInitScript(language => localStorage.setItem('mlas.lang', language), lang);
  const page = await context.newPage();
  await logIn(page, who, lang);
  await page.goto(address);
  await expect(page.locator('tbody tr, .rows li, .empty, g-decision-panel').first()).toBeVisible();
  return page;
}

async function logIn(page: Page, who: Person, lang: Lang): Promise<void> {
  const list = await loginTab(page, TEXT[lang].tabs[PERSON[who].tab]);
  await list.getByRole('button', { name: personRow(PERSON[who].name) }).click();
  await page.waitForURL(url => !url.pathname.endsWith('/login'));
}

/** The row of the approver's queue whose request has the text in it: an order's symbol, or a request's title. */
function queueRow(page: Page, lang: Lang, text: string): Locator {
  return page.getByRole('region', { name: TEXT[lang].queue }).locator('tbody tr').filter({ hasText: text });
}

/** Opens the test mailbox or the test phone from the bar, by the start of its name, and returns its drawer once it has slid in. */
async function drawer(page: Page, name: string): Promise<Locator> {
  await page.getByRole('button', { name: new RegExp(`^${name}`) }).click();
  const opened = page.getByRole('dialog', { name });
  await expect(opened).toBeVisible();
  await expect(opened).toHaveCSS('opacity', '1');
  return opened;
}

/**
 * Fonts and the live stream's first reload settle within a moment. The pointer goes to the paper at the right edge, under
 * the bar, so that nothing it was last over is shown as hovered.
 */
async function settle(page: Page): Promise<void> {
  await page.mouse.move(page.viewportSize()!.width - 1, 70);
  await page.evaluate(() => document.fonts.ready);
  await page.waitForTimeout(1_000);
}

/** Takes the page, the whole of it unless told otherwise, and closes it. */
async function save(page: Page, file: string, fullPage = true): Promise<void> {
  await settle(page);
  await page.screenshot({ path: file, fullPage, animations: 'disabled' });
  await page.context().close();
}

/** Takes a part of the page with a margin of the page around it, and closes the page. */
async function saveAround(part: Locator, file: string, margin = 16): Promise<void> {
  const page = part.page();
  await part.scrollIntoViewIfNeeded();
  await settle(page);
  const box = (await part.boundingBox())!;
  // the box is where the part is on the screen, the clip where it is on the whole page
  const scroll = await page.evaluate(() => ({ x: scrollX, y: scrollY }));
  await page.screenshot({
    path: file, fullPage: true, animations: 'disabled',
    clip: { x: box.x + scroll.x - margin, y: box.y + scroll.y - margin, width: box.width + 2 * margin, height: box.height + 2 * margin }
  });
  await page.context().close();
}

type Order = { id: string; trader: string };

async function place(api: APIRequestContext, trader: string, order: object): Promise<Order> {
  const response = await api.post('/api/orders', { headers: await bearer(api, trader), data: order });
  expect(response.status()).toBe(201);
  return { id: (await response.json()).id, trader };
}

/** The approval request that waits for the order. */
async function requestOf(api: APIRequestContext, order: Order): Promise<string> {
  return (await waiting(api)).find(candidate => candidate.subject.id === order.id)!.id;
}

/**
 * The approval request of a demo system's sample that waits under this title. A fresh stack sends the first sample of each
 * system at its start, and a level-5 one waits ten minutes.
 */
async function waitingSample(api: APIRequestContext, title: string): Promise<string> {
  const sample = (await waiting(api)).find(candidate => candidate.title === title);
  expect(sample, `"${title}" waits for approval: take the images on a fresh stack, within ten minutes of its start`).toBeDefined();
  return sample!.id;
}

async function waiting(api: APIRequestContext): Promise<{ id: string; title: string; subject: { id: string } }[]> {
  const answer = await api.get('/api/approvals', { headers: await bearer(api, 'admin'), params: { status: 'PENDING_APPROVAL' } });
  expect(answer.status()).toBe(200);
  return answer.json();
}

async function decide(api: APIRequestContext, approver: string, order: Order): Promise<void> {
  const id = await requestOf(api, order);
  expect((await api.post(`/api/approvals/${id}/approve`, { headers: await bearer(api, approver), data: {} })).ok()).toBe(true);
}

async function status(api: APIRequestContext, order: Order): Promise<string> {
  return (await (await api.get(`/api/orders/${order.id}`, { headers: await bearer(api, order.trader) })).json()).status;
}

/**
 * The GIF: the trader's phone and the approvers' side by side, as an order that needs two approvals goes from one to the
 * other. The right one is the first approver's phone until they have approved, then the second's, and a caption under it
 * names who is deciding. It is drawn at twice the pixel density and shown at half that size, so it stays sharp on
 * high-density screens.
 *
 * Both GIFs are filmed on one stack, the Turkish one after the English one, so the Turkish one has people of its own: a
 * trader whose history has no 60,000 lira order of THYAO, and two approvers whose decisions of the day are empty. The
 * English one's would show the order it has just filmed.
 */
const GIF = { phone: { width: 390, height: 760 }, side: 28, top: 62, caption: 44, bottom: 20, gap: 40, fps: 15, scale: 2 };
const FRAME = { width: GIF.phone.width + 2, height: GIF.phone.height + 2 };
const CANVAS = { width: 2 * GIF.side + 2 * FRAME.width + GIF.gap, height: GIF.top + FRAME.height + GIF.caption + GIF.bottom };
/** The left edge of each phone's frame. */
const FRAMES = [GIF.side, GIF.side + FRAME.width + GIF.gap];
/** Where the caption under the right phone is painted: the width of the frame, under it. */
const CAPTION = { x: FRAMES[1], y: GIF.top + FRAME.height, width: FRAME.width, height: GIF.caption };
/** The longest and the largest a GIF may be in the README. */
const LIMIT = { ms: 15_000, bytes: 2_000_000 };

/** The order of the story: 60,000 lira, which is level 3, where two approvals are needed. */
const ORDER = { symbol: 'THYAO', quantity: 1000, price: 60 };

const DEMO = {
  en: {
    // the trader, and the two who decide one after the other, with their levels: the order needs two of level 3 or above
    trader: 'trader', approvers: [{ who: 'approver3', level: 3 }, { who: 'approver4', level: 4 }],
    money: 'en-GB', labels: ['Trader', 'Approvers'], deciding: 'Deciding', role: 'Approver, level',
    form: 'New order', symbol: 'Symbol', quantity: 'Quantity', price: /^Price/, send: 'Send order',
    pending: 'Orders awaiting approval', history: 'Order history', executed: 'Executed'
  },
  tr: {
    trader: 'trader2', approvers: [{ who: 'approver5b', level: 5 }, { who: 'approver5c', level: 5 }],
    money: 'tr-TR', labels: ['Yatırımcı', 'Onaycılar'], deciding: 'Karar veren', role: 'Onaycı, seviye',
    form: 'Yeni emir', symbol: 'Sembol', quantity: 'Adet', price: /^Fiyat/, send: 'Emri gönder',
    pending: 'Onay bekleyen emirler', history: 'Emir geçmişi', executed: 'Gerçekleşti'
  }
} as const;

test('README demo GIF', async ({ browser, baseURL }) => {
  test.skip(!hasFfmpeg(), 'the GIF is made with ffmpeg');
  test.setTimeout(240_000);
  for (const [lang, folder] of LANGUAGES) {
    await recordDemo(browser, baseURL!, lang, path.join(folder, 'demo.gif'));
  }
});

/**
 * Films the phones at once, from just before the trader sends the order to a moment after it is executed: each approver
 * opens it from the toast that tells them of it and approves it, the first while the second waits with the phone in hand.
 */
async function recordDemo(browser: Browser, baseURL: string, lang: Lang, file: string): Promise<void> {
  const text = DEMO[lang];
  const amount = new Intl.NumberFormat(text.money, { style: 'currency', currency: 'TRY', currencyDisplay: 'narrowSymbol' })
    .format(ORDER.quantity * ORDER.price);
  const trader = await phone(browser, baseURL, text.trader, lang);
  const [first, second] = [await phone(browser, baseURL, text.approvers[0].who, lang), await phone(browser, baseURL, text.approvers[1].who, lang)];
  // a sample that a login had a demo system send is told with a toast; the film starts with none
  for (const approver of [first, second]) await closeToasts(approver);

  const form = trader.getByRole('region', { name: text.form });
  await form.getByLabel(text.symbol).fill(ORDER.symbol);
  await typeNumber(form.getByLabel(text.quantity), ORDER.quantity);
  // with the decimal separator of the interface's language
  await typeNumber(form.getByLabel(text.price), ORDER.price.toLocaleString(text.money));
  await expect(form.locator('g-amount-block .amt')).toHaveText(amount);
  await trader.evaluate(() => scrollTo(0, 0));
  // the pointer of the logins and the typing goes to the corner of the bar, so that what comes under it later is not filmed
  // as hovered
  for (const page of [trader, first, second]) await page.mouse.move(0, 0);
  // fonts and the first reload after the live stream opens settle
  await pause(1_500);

  // the history is a list on a phone; an earlier run may have left the same order in it
  const executed = trader.getByRole('region', { name: text.history }).locator('tbody tr, .rows li')
    .filter({ hasText: ORDER.symbol }).filter({ hasText: amount }).filter({ hasText: text.executed });
  const executedBefore = await executed.count();

  const traderFilm = film(trader);
  const firstFilm = film(first);
  const start = Date.now();
  await pause(1_000);
  await form.getByRole('button', { name: text.send }).tap();
  // the order reaches both approvers as a toast, while the trader looks at it waiting
  await expect(toastOf(first)).toBeVisible();
  await pause(500);
  await trader.getByRole('region', { name: text.pending })
    .evaluate(region => scrollTo({ top: region.getBoundingClientRect().top + scrollY - 12, behavior: 'smooth' }));
  await pause(900);
  await openFromToast(first, lang);
  // time to see who is asking, and for how much
  await pause(1_600);
  await approve(first, lang);
  // the second approver's film starts before the phone is handed over, so that it has a frame of that moment
  const secondFilm = film(second);
  await pause(1_000);
  const handover = Date.now();
  firstFilm.stop();
  // the second approver's phone has the toast still, and the order is one approval along
  await pause(800);
  await openFromToast(second, lang);
  await pause(1_200);
  await approve(second, lang);
  await expect(executed).toHaveCount(executedBefore + 1);
  await pause(1_800);
  const end = Date.now();
  for (const page of [trader, first, second]) await page.context().close();
  expect(end - start, 'the GIF lasts as long as the film').toBeLessThanOrEqual(LIMIT.ms);

  const work = test.info().outputPath(`demo-${lang}`);
  mkdirSync(work, { recursive: true });
  const background = path.join(work, 'background.png');
  await paintBackground(browser, baseURL, text.labels, background);
  const captions = await Promise.all(text.approvers.map(async (deciding, i) => {
    const png = path.join(work, `caption-${i}.png`);
    await paintCaption(browser, baseURL, text.deciding, PERSON[deciding.who].name, `${text.role} ${deciding.level}`, png);
    return png;
  }));
  const left = cut([{ frames: traderFilm.frames, from: start, until: end }], path.join(work, 'left'));
  const right = cut([{ frames: firstFilm.frames, from: start, until: handover }, { frames: secondFilm.frames, from: handover, until: end }],
    path.join(work, 'right'));
  const caption = path.join(work, 'captions.txt');
  writeFileSync(caption, [
    `file '${captions[0]}'`, `duration ${((handover - start) / 1000).toFixed(3)}`,
    `file '${captions[1]}'`, `duration ${((end - handover) / 1000).toFixed(3)}`,
    // ffmpeg holds the last image for its duration only when it is listed once more
    `file '${captions[1]}'`
  ].join('\n'));
  const at = (x: number, y: number) => `${x * GIF.scale}:${y * GIF.scale}`;
  execFileSync('ffmpeg', [
    '-y', '-loglevel', 'error',
    // the background repeats only as long as the films last; the palette is made once the whole GIF is in
    '-loop', '1', '-framerate', String(GIF.fps), '-t', ((end - start) / 1000).toFixed(2), '-i', background,
    '-f', 'concat', '-safe', '0', '-i', left,
    '-f', 'concat', '-safe', '0', '-i', right,
    '-f', 'concat', '-safe', '0', '-i', caption,
    '-filter_complex', [
      `[0:v][1:v]overlay=${at(FRAMES[0] + 1, GIF.top + 1)}[left]`,
      `[left][2:v]overlay=${at(FRAMES[1] + 1, GIF.top + 1)}[phones]`,
      `[phones][3:v]overlay=${at(CAPTION.x, CAPTION.y)},split[a][b]`,
      '[a]palettegen[palette]',
      '[b][palette]paletteuse=dither=none:diff_mode=rectangle'
    ].join(';'),
    '-loop', '0', file
  ]);
  expect(statSync(file).size, `${file} is small enough for the README`).toBeLessThanOrEqual(LIMIT.bytes);
}

/** A phone logged in as the person, in the language, with each touch shown: the GIF's, unless another size is given. */
async function phone(browser: Browser, baseURL: string, who: Person, lang: Lang, viewport = GIF.phone): Promise<Page> {
  const context = await browser.newContext({ baseURL, viewport, deviceScaleFactor: GIF.scale, isMobile: true, hasTouch: true });
  await context.addInitScript(language => localStorage.setItem('mlas.lang', language), lang);
  await context.addInitScript(showTouches);
  const page = await context.newPage();
  // the order and the decisions reach the other phones over the live stream, so it has to be open
  const live = page.waitForResponse(response => response.url().endsWith('/api/live'));
  await logIn(page, who, lang);
  await live;
  return page;
}

async function closeToasts(page: Page): Promise<void> {
  for (const close of await page.locator('g-toasts .toast .close').all()) await close.click();
  await expect(page.locator('g-toasts .toast')).toHaveCount(0);
}

/** The toast that tells an approver of the order. */
function toastOf(page: Page): Locator {
  return page.locator('g-toasts .toast').filter({ hasText: ORDER.symbol });
}

/** Opens the order from its toast, which stays nine seconds, and waits for the request to be on screen. */
async function openFromToast(page: Page, lang: Lang): Promise<void> {
  await toastOf(page).getByRole('button', { name: TEXT[lang].open, exact: true }).tap({ timeout: 1_000 });
  await expect(page.locator('g-decision-panel').getByRole('button', { name: TEXT[lang].approve, exact: true })).toBeVisible();
}

/** Approves the open request, with the moment between the two taps that a person takes. */
async function approve(page: Page, lang: Lang): Promise<void> {
  const panel = page.locator('g-decision-panel');
  await panel.getByRole('button', { name: TEXT[lang].approve, exact: true }).tap();
  await pause(800);
  await panel.getByRole('button', { name: TEXT[lang].confirm }).tap();
  await expect(panel.locator('.r-status')).toBeVisible();
}

type Frame = { at: number; png: Buffer };

/**
 * Takes the page's screen over and over until it is stopped or the page closes, with the moment each was taken. Chrome's
 * screencast would send more frames, but at one pixel per CSS pixel whatever the density.
 */
function film(page: Page): { frames: Frame[]; stop: () => void } {
  const frames: Frame[] = [];
  let rolling = true;
  void (async () => {
    while (rolling && !page.isClosed()) {
      const asked = Date.now();
      const png = await page.screenshot().catch(() => null);
      // the screen is caught somewhere between the asking and the answer
      if (png) frames.push({ at: (asked + Date.now()) / 2, png });
    }
  })();
  return { frames, stop: () => { rolling = false; } };
}

/** A part of a film: its frames, and the moments the part starts and ends. */
type Take = { frames: Frame[]; from: number; until: number };

/**
 * Writes the frames on screen in each take, the takes one after the other, and a list that gives ffmpeg the time each frame
 * stays. A take starts with the frame that was on screen at its start.
 */
function cut(takes: Take[], dir: string): string {
  mkdirSync(dir, { recursive: true });
  const list: string[] = [];
  for (const { frames, from, until } of takes) {
    const shown = frames.slice(Math.max(0, frames.filter(frame => frame.at <= from).length - 1)).filter(frame => frame.at < until);
    shown.forEach((frame, i) => {
      const png = path.join(dir, `${list.length / 2}.png`);
      writeFileSync(png, frame.png);
      const since = i === 0 ? from : frame.at;
      const next = i + 1 < shown.length ? shown[i + 1].at : until;
      list.push(`file '${png}'`, `duration ${((next - since) / 1000).toFixed(3)}`);
    });
  }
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
async function paintBackground(browser: Browser, baseURL: string, labels: readonly string[], file: string): Promise<void> {
  await paint(browser, baseURL, CANVAS, (canvas, { labels, frames, gif, frame }) => {
    labels.forEach((label, i) => {
      const name = document.createElement('div');
      name.textContent = label;
      name.style.cssText = `position: absolute; left: ${frames[i]}px; top: ${gif.top - 34}px; font-size: 17px; font-weight: 600`;
      const border = document.createElement('div');
      border.style.cssText = `position: absolute; left: ${frames[i]}px; top: ${gif.top}px; width: ${frame.width}px;
        height: ${frame.height}px; box-sizing: border-box; border: 1px solid var(--g-rule)`;
      canvas.append(name, border);
    });
  }, { labels, frames: FRAMES, gif: GIF, frame: FRAME }, file);
}

/** The caption under the right phone, which names who is deciding: a label, their name and what they are. */
async function paintCaption(browser: Browser, baseURL: string, label: string, name: string, what: string, file: string): Promise<void> {
  await paint(browser, baseURL, CAPTION, (canvas, { label, name, what }) => {
    const line = document.createElement('div');
    line.style.cssText = 'position: absolute; left: 0; top: 12px; font-size: 16px; white-space: nowrap';
    const field = document.createElement('span');
    field.textContent = `${label}: `;
    field.style.cssText = 'color: var(--g-muted)';
    const person = document.createElement('b');
    person.textContent = name;
    person.style.cssText = 'font-weight: 600';
    line.append(field, person, `, ${what}`);
    canvas.append(line);
  }, { label, name, what }, file);
}

/** Has draw paint on the paper of the app, in its fonts and colours, and takes what it painted at the GIF's density. */
async function paint<T>(browser: Browser, baseURL: string, size: { width: number; height: number },
  draw: (canvas: HTMLElement, arg: T) => void, arg: T, file: string): Promise<void> {
  const page = await browser.newPage({ baseURL, viewport: { width: size.width, height: size.height }, deviceScaleFactor: GIF.scale });
  await page.goto('/login');
  const canvas = await page.evaluateHandle(() => {
    const paper = document.createElement('div');
    paper.style.cssText = 'position: fixed; inset: 0; z-index: 2147483647; background: var(--g-paper); color: var(--g-ink); font-family: var(--g-font)';
    document.body.append(paper);
    return paper;
  });
  // arg is plain data, which reaches the page as it is; the compiler cannot tell that of any T
  await canvas.evaluate(draw as (paper: HTMLElement, arg: unknown) => void, arg);
  await page.evaluate(() => document.fonts.ready);
  await canvas.evaluate(paper => Promise.all([...paper.querySelectorAll('img')].map(image => image.decode())));
  await page.screenshot({ path: file });
  await page.close();
}

/**
 * The card GitHub shows where a link to the repository is shared: the name, the README's first line, the stack, and an
 * order on the trader's phone beside the phone of the approver who decides it. GitHub takes it from its settings page
 * only (Settings → General → Social preview), so it is uploaded there by hand.
 */
const SOCIAL = {
  file: path.join(IMAGES, 'social-preview.png'),
  size: { width: 1280, height: 640 },
  // a level 1 order, which one approval decides
  order: { symbol: 'AKBNK', side: 'BUY', quantity: 150, price: 58.4 },
  title: 'Multi-Level\nApproval System',
  pitch: 'An approval gate for risky actions: a request runs only once enough of the right people have approved it in time. '
    + 'A stock trading platform is its demo.',
  stack: ['Java 25', 'Spring Boot', 'Spring Modulith', 'Kafka', 'PostgreSQL', 'Angular'],
  labels: ['Trader', 'Approver'],
  // a phone a little shorter than the GIF's, so that shown this wide, it fits the card with its decision buttons
  phone: { width: 390, height: 700 },
  shown: 300
};

test('Social preview', async ({ browser, baseURL, request }) => {
  const order = await place(request, 'trader', SOCIAL.order);
  const trader = await phone(browser, baseURL!, 'trader', 'en', SOCIAL.phone);
  await trader.getByRole('region', { name: DEMO.en.pending })
    .evaluate(region => scrollTo(0, region.getBoundingClientRect().top + scrollY - 12));
  const approver = await phone(browser, baseURL!, 'approver5', 'en', SOCIAL.phone);
  await approver.goto(`/approvals/${await requestOf(request, order)}`);
  await expect(approver.locator('g-decision-panel').getByRole('button', { name: TEXT.en.approve, exact: true })).toBeVisible();

  const shots: string[] = [];
  for (const page of [trader, approver]) {
    await settle(page);
    await closeToasts(page);
    shots.push(`data:image/png;base64,${(await page.screenshot({ animations: 'disabled' })).toString('base64')}`);
    await page.context().close();
  }
  // the order does not stay waiting
  await decide(request, 'approver5', order);
  await expect.poll(() => status(request, order), { timeout: 20_000 }).toBe('EXECUTED');

  await paint(browser, baseURL!, SOCIAL.size, (card, { title, pitch, stack, labels, shots, width }) => {
    card.style.cssText += '; display: grid; grid-template-columns: 1fr auto; gap: 40px; padding: 0 56px 0 76px; box-sizing: border-box';
    const text = document.createElement('div');
    text.style.cssText = 'display: grid; gap: 26px; align-content: center; padding-bottom: 8px';
    const name = document.createElement('div');
    name.textContent = title;
    name.style.cssText = 'font-size: 60px; line-height: 1.04; font-weight: 700; letter-spacing: -0.02em; white-space: pre-line';
    const line = document.createElement('div');
    line.textContent = pitch;
    line.style.cssText = 'font-size: 22px; line-height: 1.45; color: var(--g-muted); text-wrap: pretty';
    const tags = document.createElement('div');
    tags.style.cssText = 'display: flex; flex-wrap: wrap; gap: 8px';
    for (const item of stack) {
      const tag = document.createElement('span');
      tag.textContent = item;
      tag.style.cssText = `font-size: 16px; font-weight: 600; padding: 6px 12px; border: 1px solid var(--g-rule); border-radius: 6px;
        background: var(--g-leaf)`;
      tags.append(tag);
    }
    text.append(name, line, tags);
    const phones = document.createElement('div');
    phones.style.cssText = 'display: flex; gap: 22px; align-self: center';
    labels.forEach((label, i) => {
      const phone = document.createElement('div');
      phone.style.cssText = 'display: grid; gap: 10px; align-content: start';
      const caption = document.createElement('div');
      caption.textContent = label;
      caption.style.cssText = 'font-size: 17px; font-weight: 600';
      const screen = document.createElement('img');
      screen.src = shots[i];
      screen.style.cssText = `display: block; width: ${width}px; border: 1px solid var(--g-rule)`;
      phone.append(caption, screen);
      phones.append(phone);
    });
    card.append(text, phones);
  }, { title: SOCIAL.title, pitch: SOCIAL.pitch, stack: SOCIAL.stack, labels: SOCIAL.labels, shots, width: SOCIAL.shown }, SOCIAL.file);
  expect(statSync(SOCIAL.file).size, 'GitHub takes a social preview of less than 1 MB').toBeLessThan(1_000_000);
});

function hasFfmpeg(): boolean {
  try {
    execFileSync('ffmpeg', ['-version'], { stdio: 'ignore' });
    return true;
  } catch {
    return false;
  }
}

const pause = (ms: number) => new Promise(resolve => setTimeout(resolve, ms));
