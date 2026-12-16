// concurrency/k6/cache.js — 쿠폰 상세 조회 부하. MODE=burst(만료 순간에 몰림) 또는 MODE=steady(계속 조회하며 주기적으로 만료)
import http from 'k6/http';
import { Counter } from 'k6/metrics';

const env = (name, fallback) => __ENV[name] || fallback;
const BASE = env('BASE', 'http://host.docker.internal:18080');
const READER = env('READER', 'plain');
const STEADY = env('MODE', 'burst') === 'steady';
const TTL_MS = env('TTL_MS', STEADY ? '2000' : '60000');
const COST_MS = env('COST_MS', '200');

export const options = {
  scenarios: {
    read: STEADY
      ? { executor: 'constant-arrival-rate', rate: Number(env('RATE', '400')), timeUnit: '1s', duration: '20s', preAllocatedVUs: 500 }
      : { executor: 'shared-iterations', vus: 200, iterations: 2000, maxDuration: '1m' },
  },
  summaryTrendStats: ['med', 'p(95)', 'p(99)', 'max'],
};

const failed = new Counter('n_failed');

export default function () {
  const res = http.get(`${BASE}/cache/${READER}?ttlMs=${TTL_MS}&costMs=${COST_MS}`);
  if (res.status !== 200) failed.add(1);
}

export function handleSummary(data) {
  const t = data.metrics.http_req_duration.values;
  const count = (name) => (data.metrics[name] ? data.metrics[name].values.count : 0);
  const ms = (v) => `${v.toFixed(1)}ms`;
  return {
    stdout: `[k6] ${READER} ${STEADY ? 'steady' : 'burst'} n=${count('http_reqs')} failed=${count('n_failed')} dropped=${count('dropped_iterations')}`
      + ` · med=${ms(t.med)} p(95)=${ms(t['p(95)'])} p(99)=${ms(t['p(99)'])} max=${ms(t.max)}\n`,
  };
}
