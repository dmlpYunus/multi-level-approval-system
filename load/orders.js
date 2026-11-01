// Load test: many traders sending orders at once, against the stack of `docker compose up`.
//
//   k6 run load/orders.js                      BASE_URL defaults to http://localhost:4200
//
// Each virtual trader sends small orders that need no approval and follows each one until the exchange has
// executed it, so order_to_execution measures the whole path: API, approval engine, Kafka, exchange and back.
// The run leaves thousands of orders behind; `docker compose down -v` starts the demo afresh.
import http from 'k6/http';
import { check, sleep } from 'k6';
import { Rate, Trend } from 'k6/metrics';

const BASE = __ENV.BASE_URL || 'http://localhost:4200';
const SYMBOLS = ['AKBNK', 'ASELS', 'BIMAS', 'EREGL', 'GARAN', 'KCHOL', 'SISE', 'THYAO', 'TUPRS', 'YKBNK'];
const JSON_BODY = { 'Content-Type': 'application/json' };

const toExecution = new Trend('order_to_execution', true);
const executed = new Rate('orders_executed');

export const options = {
  scenarios: {
    traders: {
      executor: 'ramping-vus',
      stages: [
        { duration: '30s', target: 50 },
        { duration: '1m', target: 50 },
        { duration: '15s', target: 0 }
      ]
    }
  },
  thresholds: {
    http_req_failed: ['rate<0.01'],
    'http_req_duration{name:place order}': ['p(95)<500'],
    'http_req_duration{name:list orders}': ['p(95)<500'],
    order_to_execution: ['p(95)<2000'],
    orders_executed: ['rate>0.99']
  }
};

// One token per demo trader: logging in hashes the password on purpose, and would be all this test measured.
export function setup() {
  return ['trader', 'trader2'].map(username =>
    http.post(`${BASE}/api/auth/login`, JSON.stringify({ username, password: 'demo' }), { headers: JSON_BODY }).json('accessToken'));
}

export default function (tokens) {
  const headers = { ...JSON_BODY, Authorization: `Bearer ${tokens[__VU % tokens.length]}` };
  // below 1,000: approved automatically
  const order = { symbol: SYMBOLS[__ITER % SYMBOLS.length], side: 'BUY', quantity: 1 + (__ITER % 20), price: 40.5 };

  const placed = http.post(`${BASE}/api/orders`, JSON.stringify(order), { headers, tags: { name: 'place order' } });
  if (!check(placed, { 'order accepted': r => r.status === 201 })) return;

  const started = Date.now();
  let status = placed.json('status');
  while (status !== 'EXECUTED' && status !== 'FAILED' && Date.now() - started < 10000) {
    sleep(0.1);
    status = http.get(`${BASE}/api/orders/${placed.json('id')}`, { headers, tags: { name: 'follow order' } }).json('status');
  }
  executed.add(status === 'EXECUTED');
  if (status === 'EXECUTED') toExecution.add(Date.now() - started);

  // what the trader's screen loads after each change
  http.get(`${BASE}/api/orders`, { headers, tags: { name: 'list orders' } });
  sleep(1);
}
