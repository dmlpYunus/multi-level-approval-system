import { OrderView } from '../api/models';
import { I18n } from './i18n/i18n.service';

/** The subject type of a stock order. Every other type of request comes from a connected system. */
export const ORDER_TYPE = 'trade-order';

/** Whether a request is about a stock order: only then is there an order, and a requester context, to load for it. */
export function isOrder(subject: { type: string }): boolean {
  return subject.type === ORDER_TYPE;
}

/**
 * What a request is called in a table: an order, once its data has loaded, by its symbol, side and amount in the
 * interface language; any other kind, and an order that could not be loaded, by the title it was sent with.
 */
export function requestText(i18n: I18n, request: { subject: { type: string }; title: string | null }, order: OrderView | null): string {
  if (!order || !isOrder(request.subject)) return request.title ?? '';
  return i18n.t('queue.order', {
    symbol: order.symbol,
    side: i18n.t(order.side === 'BUY' ? 'side.BUY' : 'side.SELL'),
    amount: i18n.money(order.amount)
  });
}
