import { Lang } from './money';

// Turkish lira written out, as on a cheque: "Yalnız … Türk lirası", "… Turkish lira only".

const TR_ONES = ['', 'bir', 'iki', 'üç', 'dört', 'beş', 'altı', 'yedi', 'sekiz', 'dokuz'];
const TR_TENS = ['', 'on', 'yirmi', 'otuz', 'kırk', 'elli', 'altmış', 'yetmiş', 'seksen', 'doksan'];
const TR_SCALES = ['', 'bin', 'milyon', 'milyar', 'trilyon'];

function trThree(x: number): string {
  const h = Math.floor(x / 100), t = Math.floor((x % 100) / 10), o = x % 10;
  return [h ? (h === 1 ? 'yüz' : `${TR_ONES[h]} yüz`) : '', TR_TENS[t], TR_ONES[o]].filter(Boolean).join(' ');
}

function trWords(n: number): string {
  if (n === 0) return 'sıfır';
  const parts: string[] = [];
  for (let i = 0; n > 0; i++, n = Math.floor(n / 1000)) {
    const g = n % 1000;
    if (g) parts.unshift(i === 1 && g === 1 ? 'bin' : `${trThree(g)} ${TR_SCALES[i]}`.trim());
  }
  return parts.join(' ');
}

const EN_ONES = ['', 'one', 'two', 'three', 'four', 'five', 'six', 'seven', 'eight', 'nine', 'ten', 'eleven', 'twelve',
  'thirteen', 'fourteen', 'fifteen', 'sixteen', 'seventeen', 'eighteen', 'nineteen'];
const EN_TENS = ['', '', 'twenty', 'thirty', 'forty', 'fifty', 'sixty', 'seventy', 'eighty', 'ninety'];
const EN_SCALES = ['', 'thousand', 'million', 'billion', 'trillion'];

function enThree(x: number): string {
  const h = Math.floor(x / 100), r = x % 100;
  const rest = r < 20 ? EN_ONES[r] : EN_TENS[Math.floor(r / 10)] + (r % 10 ? `-${EN_ONES[r % 10]}` : '');
  return [h ? `${EN_ONES[h]} hundred` : '', rest].filter(Boolean).join(' ');
}

function enWords(n: number): string {
  if (n === 0) return 'zero';
  const parts: string[] = [];
  for (let i = 0; n > 0; i++, n = Math.floor(n / 1000)) {
    const g = n % 1000;
    if (g) parts.unshift(`${enThree(g)} ${EN_SCALES[i]}`.trim());
  }
  return parts.join(' ');
}

export function amountInWords(amount: number, lang: Lang): string {
  const cents = Math.round(amount * 100);
  const lira = Math.floor(cents / 100), kurus = cents % 100;
  if (lang === 'tr') {
    return `Yalnız ${trWords(lira)} Türk lirası${kurus ? ` ${trWords(kurus)} kuruş` : ''}`;
  }
  const text = `${enWords(lira)} Turkish lira${kurus ? ` and ${enWords(kurus)} kuruş` : ''} only`;
  return text.charAt(0).toUpperCase() + text.slice(1);
}
