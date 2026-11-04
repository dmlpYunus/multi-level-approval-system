/** The subject type of a stock order. Every other type of request comes from a connected system. */
export const ORDER_TYPE = 'trade-order';

/** Whether a request is about a stock order: only then is there an order, and a requester context, to load for it. */
export function isOrder(subject: { type: string }): boolean {
  return subject.type === ORDER_TYPE;
}
