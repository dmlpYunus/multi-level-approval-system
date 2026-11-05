import qrcode from 'qrcode-generator';

/** The light all around a QR code that a scanner needs, in modules; the standard asks for four. */
export const QUIET_ZONE = 4;

/**
 * A QR code of {@code text} as one SVG path, drawn in units of one module, x across and y down: a rectangle for each run of
 * dark modules in a row. Nothing of the text is in the path, only the shape of the code, as numbers and path commands, so
 * that the text cannot reach the markup that the path is put in. {@code side} is the side of the square in modules.
 */
export function qrOf(text: string): { path: string; side: number } {
  const qr = qrcode(0, 'M');
  qr.addData(text);
  qr.make();
  const side = qr.getModuleCount();
  let path = '';
  for (let row = 0; row < side; row++) {
    for (let col = 0; col < side; col++) {
      if (!qr.isDark(row, col)) continue;
      let end = col;
      while (end + 1 < side && qr.isDark(row, end + 1)) end++;
      const run = end - col + 1;
      path += `M${col} ${row}h${run}v1h-${run}z`;
      col = end;
    }
  }
  return { path, side };
}
