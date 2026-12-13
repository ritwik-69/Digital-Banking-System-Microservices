import http from 'k6/http';
import { check, fail } from 'k6';
import { Rate } from 'k6/metrics';

const base = __ENV.BASE_URL || 'http://127.0.0.1:8081';
if (!/^http:\/\/(127\.0\.0\.1|localhost):\d+$/.test(base)) {
  throw Error('Use a disposable local account service');
}
const failures = new Rate('invalid_balance');
export const options = {
  vus: 10, iterations: 1000,
  thresholds: {
    invalid_balance: ['rate==0'],
    http_req_failed: ['rate==0'],
    'http_req_duration{operation:balance}': ['p(95)<500']
  }
};

export function setup() {
  const id = Date.now();
  const res = http.post(base + '/api/v1/accounts', JSON.stringify({
    accountHolderName: 'Load test', email: 'load-' + id + '@example.test',
    phone: String(id).slice(-10), accountType: 'SAVINGS', initialDeposit: 100
  }), {headers: {'Content-Type':'application/json'}, tags:{operation:'setup'}});
  if (res.status !== 201 || !res.json('accountNumber')) fail('Account setup failed: ' + res.status);
  return res.json('accountNumber');
}

export default function(account) {
  const res = http.get(base + '/api/v1/accounts/' + account + '/balance',
    {tags:{operation:'balance'}, timeout:'3s'});
  failures.add(!check(res, {'balance is 100': r => r.status === 200 && Number(r.body) === 100}));
}
