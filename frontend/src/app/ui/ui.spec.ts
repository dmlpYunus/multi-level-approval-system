import { TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';

import { OrderView } from '../api/models';
import { Clock } from '../core/clock.service';
import { I18n } from '../core/i18n/i18n.service';
import { CounterfoilStrip, barHeights } from './counterfoil-strip';
import { Countdown, mmss, remaining } from './countdown';
import { signalText } from './signals';
import { StatusChip, chipStatusOf } from './status-chip';

const order = (id: string, amount: number, status: OrderView['status'] = 'APPROVED', level?: number): OrderView => ({
  id, traderId: 't', symbol: 'GARAN', side: 'BUY', quantity: 1, price: amount, amount, status, level,
  createdAt: '2026-10-30T07:14:00Z'
});

describe('shared components', () => {
  beforeEach(() => {
    localStorage.setItem('mlas.lang', 'tr');
    TestBed.configureTestingModule({});
  });

  it('puts every bar on one scale, the largest at full height', () => {
    const scale = barHeights([40500, 245000], 1427500, 104);
    expect(scale.leaf).toBe(104);
    expect(scale.bars).toEqual([3, 18]);
    expect(barHeights([10], 1, 100).bars).toEqual([100]);
  });

  it('shows an approval without approval as automatic, to staff only', () => {
    expect(chipStatusOf(order('a', 640, 'APPROVED', 0))).toBe('AUTO');
    expect(chipStatusOf(order('a', 640, 'APPROVED'))).toBe('APPROVED');
  });

  it('gives a rejection its own class', () => {
    const fixture = TestBed.createComponent(StatusChip);
    fixture.componentRef.setInput('status', 'REJECTED');
    fixture.detectChanges();
    const chip: HTMLElement = fixture.nativeElement.querySelector('.chip');
    expect(chip.className).toContain('st-REJECTED');
    expect(chip.textContent).toContain('Reddedildi');
  });

  it('counts down and turns urgent under two minutes', () => {
    const clock = TestBed.inject(Clock);
    clock.now.set(Date.parse('2026-10-31T11:00:00Z'));
    const fixture = TestBed.createComponent(Countdown);
    fixture.componentRef.setInput('deadline', '2026-10-31T11:01:59Z');
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('01:59');
    expect(fixture.nativeElement.querySelector('.urgent')).not.toBeNull();
    expect(mmss(372)).toBe('06:12');
  });

  it('counts an hour or more as hours and minutes, in each language', () => {
    const clock = TestBed.inject(Clock);
    const i18n = TestBed.inject(I18n);
    clock.now.set(Date.parse('2026-10-31T11:00:00Z'));
    const fixture = TestBed.createComponent(Countdown);
    fixture.componentRef.setInput('deadline', '2026-11-01T07:05:00Z');
    i18n.setLang('en');
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('.t').textContent).toBe('20 h 05 min');
    i18n.setLang('tr');
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('.t').textContent).toBe('20 sa 05 dk');
    expect(remaining(i18n, 3599)).toBe('59:59');
    expect(remaining(i18n, 3600)).toBe('1 sa 00 dk');
  });

  it('lets an approver open a past order from the strip', () => {
    const fixture = TestBed.createComponent(CounterfoilStrip);
    const picked: OrderView[] = [];
    fixture.componentRef.setInput('orders', [order('new', 72000), order('old', 40500, 'CANCELLED')]);
    fixture.componentRef.setInput('leaf', { amount: 1427500, date: 'Bugün', symbol: 'THYAO', side: 'SELL', label: 'Onay bekliyor' });
    fixture.componentRef.setInput('controls', 'slot');
    fixture.componentRef.setInput('selectedId', 'old');
    fixture.componentInstance.picked.subscribe(o => picked.push(o));
    fixture.detectChanges();

    const buttons: HTMLButtonElement[] = Array.from(fixture.nativeElement.querySelectorAll('button.in'));
    expect(buttons.map(b => b.getAttribute('aria-expanded'))).toEqual(['true', 'false']);
    buttons[1].click();
    expect(picked.map(o => o.id)).toEqual(['new']);
    expect(fixture.nativeElement.querySelector('.st-CANCELLED').textContent).toContain('İptal edildi');
  });

  it('turns signal codes into words', () => {
    const i18n = TestBed.inject(I18n);
    i18n.setLang('tr');
    expect(signalText(i18n, { code: 'RATIO_HIGH', tone: 'warn', values: { ratio: 21.91, average: 65163.96 } }))
      .toBe('Ortalama emir tutarının 21,9 katı (ortalama ₺65.163,96)');
    expect(signalText(i18n, { code: 'SPLIT_SUSPECT', tone: 'warn', values: { count: 2, total: 1712100, levelOfTotal: null } }))
      .toBe('Son 1 saatte 2 emir, toplam ₺1.712.100,00');
    expect(signalText(i18n, { code: 'FIRST_ON_SYMBOL_SIDE', tone: 'warn', values: { symbol: 'THYAO', side: 'SELL' } }))
      .toBe('THYAO için ilk satış emri');
  });
});
