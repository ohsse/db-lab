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

const KINDS = ['success', 'reject', 'error', 'network'];
const counts = {};
const times = {};
for (const kind of KINDS) {
  counts[kind] = new Counter(`n_${kind}`);
  times[kind] = new Trend(`t_${kind}`, true);
}

// status 0은 서버의 응답이 아니라 연결 실패다(k6 컨테이너 ↔ 호스트 구간). 서버 오류와 섞지 않는다
const KIND_OF = { 200: 'success', 409: 'reject', 0: 'network' };

export default function () {
  const n = exec.scenario.iterationInTest;       // 시나리오 전체에서 겹치지 않는 번호 → 서로 다른 사용자
  const res = http.post(`${BASE}/coupons/${(n % COUPONS) + 1}/issue/${STRATEGY}?userId=${n + 1}&holdMs=${HOLD_MS}`);
  const kind = KIND_OF[res.status] || 'error';
  counts[kind].add(1);
  times[kind].add(res.timings.duration);
}

// 결과를 종류별 한 줄로 줄인다. 성공과 거절의 지연을 섞으면 p95가 좋아 보인다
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
