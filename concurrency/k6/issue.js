// concurrency/k6/issue.js — 쿠폰 발급 부하. MODE=fixed(요청 수 고정) 또는 MODE=rate(도착률 고정)
import http from 'k6/http';
import exec from 'k6/execution';
import { Counter, Trend } from 'k6/metrics';

const env = (name, fallback) => __ENV[name] || fallback;
const BASE = env('BASE', 'http://host.docker.internal:18080');
const STRATEGY = env('STRATEGY', 'conditional');
const COUPONS = Number(env('COUPONS', '1'));
const HOLD_MS = env('HOLD_MS', '0');
const VUS = Number(env('VUS', '200'));
const DURATION = Number(env('DURATION', '10'));

const scenarios = {
  // 정확성: 요청 수가 정해져 있어 결과 건수를 단언할 수 있다
  fixed: {
    executor: 'shared-iterations', vus: VUS,
    iterations: Number(env('REQUESTS', '2000')), maxDuration: '2m',
  },
  // 지연: 서버가 느려져도 요청은 정해진 속도로 계속 출발한다
  rate: {
    executor: 'constant-arrival-rate', rate: Number(env('RATE', '100')), timeUnit: '1s',
    duration: `${DURATION}s`, preAllocatedVUs: VUS,
  },
};

const SCENARIO = scenarios[env('MODE', 'fixed')];

export const options = {
  scenarios: { issue: SCENARIO },
  summaryTrendStats: ['med', 'p(95)', 'p(99)', 'max'],
};

// 409(품절·중복)는 정상 거절이다. 실패율에 넣지 않는다
http.setResponseCallback(http.expectedStatuses(200, 409));

const KINDS = ['success', 'reject', 'error', 'timeout', 'network'];
const counts = {};
const times = {};
for (const kind of KINDS) {
  counts[kind] = new Counter(`n_${kind}`);
  times[kind] = new Trend(`t_${kind}`, true);
}

// status 0은 응답을 받지 못한 것이다. 60초 안에 응답이 없으면 timeout(서버가 느리다),
// 나머지는 network(k6 컨테이너 ↔ 호스트 구간의 연결 실패)로 나눈다
const REQUEST_TIMEOUT = 1050;
function kindOf(res) {
  if (res.status === 200) return 'success';
  if (res.status === 409) return 'reject';
  if (res.status === 0) return res.error_code === REQUEST_TIMEOUT ? 'timeout' : 'network';
  return 'error';
}

export default function () {
  const n = exec.scenario.iterationInTest;       // 시나리오 전체에서 겹치지 않는 번호 → 서로 다른 사용자
  const res = http.post(`${BASE}/coupons/${(n % COUPONS) + 1}/issue/${STRATEGY}?userId=${n + 1}&holdMs=${HOLD_MS}`);
  if (res.status === 400) exec.test.abort(`잘못된 요청이다. STRATEGY=${STRATEGY} 를 확인한다`);
  const kind = kindOf(res);
  counts[kind].add(1);
  times[kind].add(res.timings.duration);
}

// 결과를 종류별 한 줄로 줄인다. 발급과 거절은 지연이 크게 달라서 섞으면 p95가 무엇의 값인지 알 수 없다
export function handleSummary(data) {
  const value = (name, key) => (data.metrics[name] ? data.metrics[name].values[key] : 0);
  const lines = [`[k6] ${STRATEGY} ${JSON.stringify(SCENARIO)}`];
  for (const kind of KINDS) {
    if (value(`n_${kind}`, 'count') === 0) continue;
    const ms = ['med', 'p(95)', 'p(99)'].map((s) => `${s}=${value(`t_${kind}`, s).toFixed(1)}ms`).join(' ');
    lines.push(`[k6]   ${kind.padEnd(7)} n=${value(`n_${kind}`, 'count')} ${ms}`);
  }
  lines.push(`[k6]   전체 ${value('iterations', 'rate').toFixed(1)} req/s · dropped=${value('dropped_iterations', 'count')}`);
  return { stdout: lines.join('\n') + '\n' };
}
