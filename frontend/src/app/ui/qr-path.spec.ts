import qrcode from 'qrcode-generator';
import { describe, expect, it } from 'vitest';

import { QUIET_ZONE, qrOf } from './qr-path';

/** The link of a phone's setup, as the server gives it, and another, for a person who is not the same. */
const LINK = 'otpauth://totp/Multi-Level%20Approval%20System:ayse.sahin?secret=KRSXG5CTMVRXEZLUKN2XAZLSO5QXGZLM&issuer=Multi-Level%20Approval%20System&algorithm=SHA1&digits=6&period=30';
const OTHER = 'otpauth://totp/Multi-Level%20Approval%20System:burak?secret=GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ&issuer=Multi-Level%20Approval%20System&algorithm=SHA1&digits=6&period=30';

/** The modules a path draws, as `row,column`, once for each time it draws one: a run is `M x y h n v1 h-n z`, x across and y down. */
function drawn(path: string): string[] {
  const cells: string[] = [];
  for (const [, x, y, run] of path.matchAll(/M(-?\d+)[ ,](-?\d+)h(\d+)/g)) {
    for (let i = 0; i < Number(run); i++) cells.push(`${y},${Number(x) + i}`);
  }
  return cells;
}

/** What the library makes of a text at a level of error correction: its side in modules and the dark ones, as `row,column`. */
function made(text: string, level: 'L' | 'M' = 'M'): { side: number; dark: Set<string> } {
  const qr = qrcode(0, level);
  qr.addData(text);
  qr.make();
  const dark = new Set<string>();
  for (let row = 0; row < qr.getModuleCount(); row++) {
    for (let col = 0; col < qr.getModuleCount(); col++) if (qr.isDark(row, col)) dark.add(`${row},${col}`);
  }
  return { side: qr.getModuleCount(), dark };
}

const FINDER = ['1111111', '1000001', '1011101', '1011101', '1011101', '1000001', '1111111'];
/** Whether the 7 by 7 square that every QR code has in three of its corners is at {@code row}, {@code col}. */
const hasFinder = (dark: Set<string>, row: number, col: number) =>
  FINDER.every((line, r) => [...line].every((bit, c) => dark.has(`${row + r},${col + c}`) === (bit === '1')));

/** The QR code of a text as one SVG path: what the library makes, drawn in units of one module, with nothing of the text in it. */
describe('qrOf', () => {
  it('draws the modules that the library makes of a text, the rows down and the columns across', () => {
    const { path } = qrOf(LINK);

    expect(new Set(drawn(path))).toEqual(made(LINK).dark);
  });

  it('draws each module once: a run for each stretch of dark modules in a row, and not a rectangle for each of them', () => {
    const cells = drawn(qrOf(LINK).path);

    expect(cells.length).toBe(made(LINK).dark.size);
    expect(new Set(cells).size).toBe(cells.length);
  });

  it('says the side of the square in modules, which the quiet zone and the viewBox are counted from', () => {
    expect(qrOf(LINK).side).toBe(made(LINK).side);
    expect(qrOf('a').side).toBe(21);
  });

  it('has the square of three corners that scanners look for, and only there', () => {
    const { path, side } = qrOf(LINK);
    const dark = new Set(drawn(path));

    expect(hasFinder(dark, 0, 0)).toBe(true);
    expect(hasFinder(dark, 0, side - 7)).toBe(true);
    expect(hasFinder(dark, side - 7, 0)).toBe(true);
    expect(hasFinder(dark, side - 7, side - 7)).toBe(false);
  });

  it('has them in the smallest code too, where the squares nearly meet', () => {
    const { path, side } = qrOf('a');
    const dark = new Set(drawn(path));

    expect(side).toBe(21);
    expect(hasFinder(dark, 0, 0) && hasFinder(dark, 0, 14) && hasFinder(dark, 14, 0)).toBe(true);
    expect(new Set(drawn(path))).toEqual(made('a').dark);
  });

  it('draws another text as another picture, and the same text as the same one', () => {
    expect(qrOf(OTHER).path).not.toBe(qrOf(LINK).path);
    expect(new Set(drawn(qrOf(OTHER).path))).toEqual(made(OTHER).dark);
    expect(qrOf(LINK)).toEqual(qrOf(LINK));
  });

  it('is of level M, which a clean screen has no need to better and a phone reads easily: not the picture of level L', () => {
    expect(new Set(drawn(qrOf(LINK).path))).not.toEqual(made(LINK, 'L').dark);
  });

  it('is made of numbers and path commands alone, so that no character of the text can reach the markup it is put in', () => {
    const { path } = qrOf(`<script>alert("x")</script> ${LINK}`);

    expect(path).toMatch(/^(M\d+ \d+h\d+v1h-\d+z)+$/);
  });

  it('keeps the quiet zone of four modules that the standard asks for', () => {
    expect(QUIET_ZONE).toBe(4);
  });
});
